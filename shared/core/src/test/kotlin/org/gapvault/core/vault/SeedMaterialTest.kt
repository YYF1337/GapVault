package org.gapvault.core.vault

import org.gapvault.core.btc.BtcMultisigWallet
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.CosignerKey
import org.gapvault.core.btc.MultisigDescriptor
import org.gapvault.core.btc.ScriptType
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SeedMaterialTest {

    private val first = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val second = "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val third = "letter advice cage absurd amount doctor acoustic avoid letter advice cage above"

    @Test
    fun `主网 P2WSH 派生路径与主指纹`() {
        SeedMaterial.fromText(first).use { seed ->
            val path = BtcDerivation.accountPath(BtcNetwork.MAINNET, ScriptType.P2WSH)
            assertEquals("m/48'/0'/0'/2'", path)
            assertEquals(
                "m/48'/0'/0'/1'",
                BtcDerivation.accountPath(BtcNetwork.MAINNET, ScriptType.P2SH_P2WSH)
            )
            assertEquals(
                "m/48'/0'/0'/0'",
                BtcDerivation.accountPath(BtcNetwork.MAINNET, ScriptType.P2SH)
            )
            assertEquals("73c5da0a", seed.fingerprint(BtcNetwork.MAINNET))

            val public = seed.publicExpression(BtcNetwork.MAINNET, path)
            assertTrue(public.startsWith("[73c5da0a/48'/0'/0'/2']"), public)
            assertTrue(public.contains("xpub"), public)

            val secret = seed.secretExpression(BtcNetwork.MAINNET, path)
            assertTrue(secret.contains("xprv"), secret)
        }
    }

    @Test
    fun `测试网使用币种 1 与 tpub`() {
        SeedMaterial.fromText(first).use { seed ->
            val path = BtcDerivation.accountPath(BtcNetwork.TESTNET, ScriptType.P2SH_P2WSH)
            assertEquals("m/48'/1'/0'/1'", path)
            val public = seed.publicExpression(BtcNetwork.TESTNET, path)
            assertTrue(public.contains("tpub"), public)
        }
    }

    @Test
    fun `校验和非法的助记词被拒绝`() {
        assertFailsWith<Exception> {
            SeedMaterial.fromText(
                "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon"
            )
        }
    }

    @Test
    fun `钱包配置生成公钥描述符`() {
        val profile = WalletProfile(
            id = "w1",
            label = "测试钱包",
            network = BtcNetwork.REGTEST,
            scriptType = ScriptType.P2WSH,
            threshold = 2,
            cosignerPublicKeys = listOf(first, second, third),
            localCosignerIndex = 0,
            localSeedId = "s1",
            derivationPath = "m/48'/1'/0'/2'",
            localFingerprint = "73c5da0a"
        )
        val descriptor = profile.descriptor()
        assertEquals(2, descriptor.threshold)
        assertEquals(3, descriptor.cosigners.size)
        assertTrue(descriptor.receive().startsWith("wsh(sortedmulti(2,"))
        assertEquals("73c5da0a", profile.normalizedFingerprint())
    }

    @Test
    fun `按 PSBT 指纹匹配本地钱包`() {
        val network = BtcNetwork.REGTEST
        val path = BtcDerivation.accountPath(network, ScriptType.P2WSH)
        val seeds = listOf(first, second, third).map { SeedMaterial.fromText(it) }
        try {
            val publics = seeds.map { it.publicExpression(network, path) }
            val profile = WalletProfile(
                id = "w1",
                label = "2-of-3",
                network = network,
                scriptType = ScriptType.P2WSH,
                threshold = 2,
                cosignerPublicKeys = publics,
                localCosignerIndex = 0,
                localSeedId = "s1",
                derivationPath = path,
                localFingerprint = seeds[0].fingerprint(network)
            )
            val descriptor = MultisigDescriptor(
                threshold = 2,
                cosigners = listOf(
                    CosignerKey(publics[0], seeds[0].secretExpression(network, path)),
                    CosignerKey(publics[1]),
                    CosignerKey(publics[2])
                ),
                scriptType = ScriptType.P2WSH
            )
            BtcMultisigWallet.create(descriptor, network).use { wallet ->
                wallet.applyUnconfirmed(fundingTxHex(scriptOf(wallet.receiveAddress(0), network), 100_000_000))
                val psbt = wallet.buildPsbt(wallet.changeAddress(0), 40_000_000, 2)

                val fingerprints = WalletMatcher.fingerprints(psbt)
                assertTrue("73c5da0a" in fingerprints, fingerprints.toString())
                assertEquals(listOf(profile), WalletMatcher.match(listOf(profile), psbt))
            }

            val unrelated = profile.copy(id = "w2", localFingerprint = "ffffffff")
            BtcMultisigWallet.create(descriptor, network).use { wallet ->
                wallet.applyUnconfirmed(fundingTxHex(scriptOf(wallet.receiveAddress(0), network), 100_000_000))
                val psbt = wallet.buildPsbt(wallet.changeAddress(0), 40_000_000, 2)
                assertTrue(WalletMatcher.match(listOf(unrelated), psbt).isEmpty())
            }
        } finally {
            seeds.forEach { it.close() }
        }
    }

    private fun scriptOf(address: String, network: BtcNetwork): ByteArray =
        org.bitcoindevkit.Address(address, network.bdk).scriptPubkey()
            .toBytes().map { it.toByte() }.toByteArray()

    @Test
    fun `缺少派生指纹时按输入脚本匹配`() {
        val network = BtcNetwork.REGTEST
        val path = BtcDerivation.accountPath(network, ScriptType.P2WSH)
        val seeds = listOf(first, second, third).map { SeedMaterial.fromText(it) }
        try {
            val publics = seeds.map { it.publicExpression(network, path) }
            val profile = WalletProfile(
                id = "w1",
                label = "2-of-3",
                network = network,
                scriptType = ScriptType.P2WSH,
                threshold = 2,
                cosignerPublicKeys = publics,
                localCosignerIndex = 0,
                localSeedId = "s1",
                derivationPath = path,
                localFingerprint = seeds[0].fingerprint(network)
            )
            val address = BtcMultisigWallet.create(profile.descriptor(), network).use {
                it.receiveAddress(0)
            }
            val psbt = craftPsbt(scriptOf(address, network), 100_000_000)
            assertTrue(WalletMatcher.fingerprints(psbt).isEmpty())
            assertEquals(listOf(profile), WalletMatcher.match(listOf(profile), psbt))
        } finally {
            seeds.forEach { it.close() }
        }
    }

    /** 构造仅含 witnessUtxo 的 PSBT，不含 BIP32 派生信息。 */
    private fun craftPsbt(prevScript: ByteArray, prevValueSat: Long): String {
        val tx = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x02, 0x00, 0x00, 0x00))
            write(0x01)
            write(ByteArray(32) { 0x11 })
            write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
            write(0x00)
            write(byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
            write(0x01)
            writeLittleEndian(prevValueSat, 8)
            writeCompactSize(prevScript.size.toLong())
            write(prevScript)
            write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
        }.toByteArray()

        val psbt = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x70, 0x73, 0x62, 0x74, 0xff.toByte()))
            write(0x01)
            write(0x00)
            writeCompactSize(tx.size.toLong())
            write(tx)
            write(0x00)
            write(0x01)
            write(0x01)
            writeCompactSize((8 + 1 + prevScript.size).toLong())
            writeLittleEndian(prevValueSat, 8)
            writeCompactSize(prevScript.size.toLong())
            write(prevScript)
            write(0x00)
            write(0x00)
        }.toByteArray()

        return org.gapvault.core.util.Base64Codec.encode(psbt)
    }

    private fun ByteArrayOutputStream.writeCompactSize(value: Long) {
        when {
            value < 0xfd -> write(value.toInt())
            value <= 0xffff -> {
                write(0xfd)
                writeLittleEndian(value, 2)
            }
            value <= 0xffff_ffffL -> {
                write(0xfe)
                writeLittleEndian(value, 4)
            }
            else -> {
                write(0xff)
                writeLittleEndian(value, 8)
            }
        }
    }

    private fun ByteArrayOutputStream.writeLittleEndian(value: Long, bytes: Int) {
        for (index in 0 until bytes) write(((value shr (8 * index)) and 0xff).toInt())
    }

    private fun fundingTxHex(scriptPubKey: ByteArray, valueSat: Long): String {
        val out = ByteArrayOutputStream()
        fun write(bytes: ByteArray) = out.write(bytes)
        fun writeHex(hex: String) = write(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())

        writeHex("02000000")
        writeHex("01")
        writeHex("11".repeat(32))
        writeHex("00000000")
        writeHex("00")
        writeHex("ffffffff")
        writeHex("01")
        for (i in 0 until 8) out.write(((valueSat shr (8 * i)) and 0xff).toInt())
        out.write(scriptPubKey.size)
        write(scriptPubKey)
        writeHex("00000000")

        return out.toByteArray().joinToString("") { "%02x".format(it) }
    }
}
