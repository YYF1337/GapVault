package org.gapsigner.core.btc

import org.bitcoindevkit.DerivationPath
import org.bitcoindevkit.DescriptorSecretKey
import org.bitcoindevkit.Mnemonic
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BtcMultisigWalletTest {

    private val phrases = listOf(
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
        "legal winner thank year wave sausage worth useful legal winner thank yellow",
        "letter advice cage absurd amount doctor acoustic avoid letter advice cage above"
    )

    private fun cosigner(phrase: String, network: BtcNetwork, withSecret: Boolean): CosignerKey {
        val master = DescriptorSecretKey(network.bdk, Mnemonic.fromString(phrase), "")
        val account = master.derive(DerivationPath("m/84'/0'/0'"))
        val publicKey = account.asPublic()
        return CosignerKey(
            publicKey = publicKey.asString(),
            secretKey = if (withSecret) account.asString() else null
        )
    }

    private fun wallet(network: BtcNetwork, secretIndex: Int?): BtcMultisigWallet {
        val keys = phrases.mapIndexed { index, phrase ->
            cosigner(phrase, network, index == secretIndex)
        }
        return BtcMultisigWallet.create(MultisigDescriptor(2, keys), network)
    }

    @Test
    fun `2-of-3 P2WSH 地址确定且互不相同`() {
        BtcMultisigWallet.create(
            MultisigDescriptor(2, phrases.map { cosigner(it, BtcNetwork.REGTEST, false) }),
            BtcNetwork.REGTEST
        ).use { wallet ->
            val first = wallet.receiveAddress(0)
            val second = wallet.receiveAddress(1)
            assertTrue(first.startsWith("bcrt1q"), "地址应为 P2WSH: $first")
            assertNotEquals(first, second)
            assertEquals(first, wallet.receiveAddress(0))
        }
    }

    @Test
    fun `含私钥与仅公钥派生出相同地址`() {
        wallet(BtcNetwork.REGTEST, 0).use { signer ->
            wallet(BtcNetwork.REGTEST, null).use { watch ->
                assertEquals(watch.receiveAddress(0), signer.receiveAddress(0))
                assertEquals(watch.changeAddress(0), signer.changeAddress(0))
            }
        }
    }

    @Test
    fun `两把私钥签名后可合并 finalize 并提取交易`() {
        val network = BtcNetwork.REGTEST
        wallet(network, 0).use { signerA ->
            wallet(network, 1).use { signerB ->
                val address = signerA.receiveAddress(0)
                val script = org.bitcoindevkit.Address(address, network.bdk)
                    .scriptPubkey().toBytes().map { it.toByte() }.toByteArray()
                val funding = fundingTxHex(script, 100_000_000)

                signerA.applyUnconfirmed(funding)
                signerB.applyUnconfirmed(funding)

                val psbt = signerA.buildPsbt(signerA.changeAddress(0), 50_000_000, 2)
                val partialA = signerA.sign(psbt)
                val partialB = signerB.sign(psbt)

                val combined = signerA.combine(partialA, partialB)
                val finalized = signerA.finalize(combined)
                val rawTx = signerA.extractTransaction(finalized)

                assertTrue(rawTx.isNotEmpty())
                assertTrue(rawTx.startsWith("02000000") || rawTx.startsWith("01000000"))
            }
        }
    }

    private fun fundingTxHex(scriptPubKey: ByteArray, valueSat: Long): String {
        val out = ByteArrayOutputStream()
        fun write(bytes: ByteArray) = out.write(bytes)
        fun writeHex(hex: String) = write(
            hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        )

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
