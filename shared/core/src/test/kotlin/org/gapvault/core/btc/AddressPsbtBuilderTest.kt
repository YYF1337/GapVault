package org.gapvault.core.btc

import org.bitcoindevkit.Address
import org.bitcoindevkit.Psbt
import org.gapvault.core.chain.Hashes
import org.gapvault.core.util.Base64Codec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddressPsbtBuilderTest {

    private val watched = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"
    private val recipient = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"

    @Test
    fun `address watch builds decodable psbt`() {
        val script = Address(watched, BtcNetwork.MAINNET.bdk).scriptPubkey()
            .toBytes().map { it.toByte() }.toByteArray()
        val funding = fundingTx(script, 100_000)
        val txid = Hashes.sha256(Hashes.sha256(funding)).reversedArray().toHex()
        val psbt = AddressPsbtBuilder.build(
            watchedAddress = watched,
            utxos = listOf(AddressPsbtBuilder.Utxo(txid, 0, 100_000)),
            previousTransactions = mapOf(txid to funding),
            recipient = recipient,
            amountSat = 50_000,
            feeRateSatPerVb = 2
        )
        Psbt(psbt).close()
        val raw = PsbtDecoder.decode(Base64Codec.decode(psbt))
        assertEquals(1, raw.inputs.size)
        assertEquals(2, raw.outputCount)
        assertEquals(funding.size, raw.inputs.first().nonWitnessUtxo?.size)
        assertTrue(Base64Codec.decode(psbt).size > 100)
    }

    @Test
    fun `insufficient balance is rejected`() {
        val script = Address(watched, BtcNetwork.MAINNET.bdk).scriptPubkey()
            .toBytes().map { it.toByte() }.toByteArray()
        val funding = fundingTx(script, 10_000)
        val txid = Hashes.sha256(Hashes.sha256(funding)).reversedArray().toHex()
        val error = runCatching {
            AddressPsbtBuilder.build(
                watchedAddress = watched,
                utxos = listOf(AddressPsbtBuilder.Utxo(txid, 0, 10_000)),
                previousTransactions = mapOf(txid to funding),
                recipient = recipient,
                amountSat = 9_000,
                feeRateSatPerVb = 50
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    private fun fundingTx(script: ByteArray, value: Long): ByteArray {
        val out = ByteArray(32) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0xffffffff.toInt()).array()
        val buffer = java.io.ByteArrayOutputStream()
        buffer.write(byteArrayOf(0x02, 0x00, 0x00, 0x00))
        buffer.write(1)
        buffer.write(out)
        buffer.write(0)
        buffer.write(byteArrayOf(0xfd.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()))
        buffer.write(1)
        buffer.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array())
        buffer.write(script.size)
        buffer.write(script)
        buffer.write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
        return buffer.toByteArray()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
