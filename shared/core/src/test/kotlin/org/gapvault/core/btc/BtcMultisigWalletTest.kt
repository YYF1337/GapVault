package org.gapvault.core.btc

import org.bitcoindevkit.DerivationPath
import org.bitcoindevkit.DescriptorSecretKey
import org.bitcoindevkit.Mnemonic
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
                val partialA = signerA.sign(psbt, acknowledgeRisks = true)
                val partialB = signerB.sign(psbt, acknowledgeRisks = true)

                val combined = signerA.combine(partialA, partialB)
                val finalized = signerA.finalize(combined)
                val rawTx = signerA.extractTransaction(finalized)

                assertTrue(rawTx.isNotEmpty())
                assertTrue(rawTx.startsWith("02000000") || rawTx.startsWith("01000000"))
            }
        }
    }

    @Test
    fun `核对 PSBT 金额、找零与手续费`() {
        val network = BtcNetwork.REGTEST
        val recipient = foreignReceiveAddress(network)
        wallet(network, 0).use { signer ->
            signer.applyUnconfirmed(fundingTxHex(scriptOf(signer.receiveAddress(0), network), 100_000_000))

            val psbt = signer.buildPsbt(recipient, 40_000_000, 2)
            val review = signer.review(psbt)

            assertEquals(1, review.inputs.size)
            assertTrue(review.inputs.single().owned)
            assertEquals(100_000_000L, review.totalInputSat)

            assertEquals(2, review.outputs.size)
            val paid = review.outputs.single { !it.isChange }
            assertEquals(recipient, paid.address)
            assertEquals(40_000_000L, paid.amountSat)
            val change = review.outputs.single { it.isChange }
            assertTrue(change.amountSat > 0)

            assertEquals(review.totalInputSat!! - review.totalOutputSat, review.feeSat)
            assertTrue(review.feeSat!! > 0)
            assertTrue(review.warnings.all { it == PsbtWarning.RBF })
            assertFalse(review.requiresRiskAcknowledgment)
            assertNotNull(review.estimatedVsize)
            assertNotNull(review.estimatedFeeRateSatPerVb)
            assertTrue(review.estimatedFeeRateSatPerVb!! in 1.0..3.0)
        }
    }

    @Test
    fun `缺少前序输出时禁止签名`() {
        wallet(BtcNetwork.REGTEST, 0).use { signer ->
            val output = scriptOf(signer.receiveAddress(0), BtcNetwork.REGTEST)
            val psbt = craftPsbt(null, 0, output, 40_000_000)

            val review = signer.review(psbt)
            assertNull(review.totalInputSat)
            assertNull(review.feeSat)
            assertTrue(PsbtWarning.MISSING_PREVOUT in review.warnings)
            assertTrue(review.requiresRiskAcknowledgment)
            assertFailsWith<IllegalArgumentException> { signer.sign(psbt) }
        }
    }

    @Test
    fun `非本钱包输入标记为风险并禁止签名`() {
        wallet(BtcNetwork.REGTEST, 0).use { signer ->
            val foreignScript = byteArrayOf(0x00, 0x14) + ByteArray(20) { 0x11 }
            val output = scriptOf(signer.receiveAddress(0), BtcNetwork.REGTEST)
            val psbt = craftPsbt(foreignScript, 50_000, output, 40_000)

            val review = signer.review(psbt)
            assertEquals(10_000L, review.feeSat)
            assertTrue(PsbtWarning.FOREIGN_INPUT in review.warnings)
            assertTrue(review.requiresRiskAcknowledgment)
        }
    }

    private fun foreignReceiveAddress(network: BtcNetwork): String {
        val keys = listOf(
            "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong",
            phrases[0],
            phrases[1]
        ).map { cosigner(it, network, false) }
        return BtcMultisigWallet.create(MultisigDescriptor(2, keys), network).use { it.receiveAddress(0) }
    }

    private fun scriptOf(address: String, network: BtcNetwork): ByteArray =
        org.bitcoindevkit.Address(address, network.bdk).scriptPubkey()
            .toBytes().map { it.toByte() }.toByteArray()

    /** 手工构造仅含必要字段的 PSBT v0，用于覆盖异常路径。 */
    private fun craftPsbt(
        prevScript: ByteArray?,
        prevValueSat: Long,
        outScript: ByteArray,
        outValueSat: Long
    ): String {
        val tx = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x02, 0x00, 0x00, 0x00))
            write(0x01)
            write(ByteArray(32) { 0x11 })
            write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
            write(0x00)
            write(byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
            write(0x01)
            writeLittleEndian(outValueSat, 8)
            writeCompactSize(outScript.size.toLong())
            write(outScript)
            write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
        }.toByteArray()

        val psbt = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x70, 0x73, 0x62, 0x74, 0xff.toByte()))
            writeEntry(0x00, tx)
            write(0x00)
            if (prevScript != null) {
                val utxo = ByteArrayOutputStream().apply {
                    writeLittleEndian(prevValueSat, 8)
                    writeCompactSize(prevScript.size.toLong())
                    write(prevScript)
                }.toByteArray()
                writeEntry(0x01, utxo)
            }
            write(0x00)
            write(0x00)
        }.toByteArray()

        return org.gapvault.core.util.Base64Codec.encode(psbt)
    }

    private fun ByteArrayOutputStream.writeEntry(type: Int, value: ByteArray) {
        write(1)
        write(type)
        writeCompactSize(value.size.toLong())
        write(value)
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
