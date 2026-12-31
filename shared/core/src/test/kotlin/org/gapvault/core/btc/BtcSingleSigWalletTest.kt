package org.gapvault.core.btc

import org.gapvault.core.vault.SeedMaterial
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BtcSingleSigWalletTest {

    private val mnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    @Test
    fun bip84FirstReceiveAddress() {
        assertAddress(BtcAddressType.NATIVE_SEGWIT, "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu")
    }

    @Test
    fun bip49FirstReceiveAddress() {
        assertAddress(BtcAddressType.NESTED_SEGWIT, "37VucYSaXLCAsxYyAPfbSi9eh4iEcbShgf")
    }

    @Test
    fun bip44FirstReceiveAddress() {
        assertAddress(BtcAddressType.LEGACY, "1LqBGSKuX5yYUonjxT5qGfpUsXKYYWeabA")
    }

    @Test
    fun bip86FirstReceiveAddress() {
        assertAddress(
            BtcAddressType.TAPROOT,
            "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
        )
    }

    @Test
    fun bip84FirstChangeAddress() {
        SeedMaterial.fromWords(mnemonic.split(' ')).use { material ->
            BtcSingleSigWallet.create(
                material,
                BtcNetwork.MAINNET,
                BtcAddressType.NATIVE_SEGWIT
            ).use { wallet ->
                assertEquals(
                    "bc1q8c6fshw2dlwun7ekn9qwf37cu2rn755upcp6el",
                    wallet.changeAddress(0)
                )
            }
        }
    }

    @Test
    fun bip84SignAndFinalizePsbt() {
        val network = BtcNetwork.REGTEST
        SeedMaterial.fromWords(mnemonic.split(' ')).use { material ->
            BtcSingleSigWallet.create(
                material,
                network,
                BtcAddressType.NATIVE_SEGWIT,
                withSecret = true
            ).use { wallet ->
                val script = org.bitcoindevkit.Address(wallet.receiveAddress(0), network.bdk)
                    .scriptPubkey().toBytes()
                wallet.applyUnconfirmed(fundingTxHex(script, 100_000_000))
                val psbt = wallet.buildPsbt(wallet.changeAddress(0), 50_000_000, 2)
                val review = wallet.review(psbt)
                assertTrue(review.inputs.single().owned)
                assertEquals(100_000_000L, review.totalInputSat)
                val signed = wallet.sign(psbt, acknowledgeRisks = true)
                val raw = wallet.finalizeAndExtract(signed)
                assertEquals(review.txid, PsbtOps.txidOfTransactionHex(raw))
                assertTrue(raw.startsWith("02000000") || raw.startsWith("01000000"))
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

    private fun assertAddress(type: BtcAddressType, expected: String) {
        SeedMaterial.fromWords(mnemonic.split(' ')).use { material ->
            BtcSingleSigWallet.create(material, BtcNetwork.MAINNET, type).use { wallet ->
                assertEquals(expected, wallet.receiveAddress(0))
            }
        }
    }
}
