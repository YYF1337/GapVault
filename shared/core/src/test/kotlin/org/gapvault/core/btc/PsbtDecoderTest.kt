package org.gapvault.core.btc

import org.gapvault.core.chain.Hashes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

/** PSBT 解析器测试：重点验证 non_witness_utxo 与前序交易 ID 的一致性校验。 */
class PsbtDecoderTest {

    /** Bitcoin 创世交易原始字节，txid 已知。 */
    private val genesisRaw = Hashes.hexToBytes(
        "01000000010000000000000000000000000000000000000000000000000000000000000000" +
            "ffffffff4d04ffff001d0104455468652054696d65732030332f4a616e2f323030392043" +
            "68616e63656c6c6f72206f6e206272696e6b206f66207365636f6e64206261696c6f7574" +
            "20666f722062616e6b73ffffffff0100f2052a01000000434104678afdb0fe5548271967" +
            "f1a67130b7105cd6a828e03909a67962e0ea1f61deb649f6bc3f4cef38c4f35504e51ec1" +
            "12de5c384df7ba0b8d578a4c702b6bf11d5fac00000000"
    )

    @Test
    fun `transaction txid matches genesis block`() {
        assertEquals(
            "4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b",
            PsbtDecoder.transactionTxid(genesisRaw)
        )
    }

    @Test
    fun `decode accepts matching non-witness utxo`() {
        val prevoutTx = singleInputSingleOutputTx(txidBytes = randomBytes(32))
        val unsigned = unsignedTx(prevoutTxid = PsbtDecoder.transactionTxid(prevoutTx))
        val psbt = buildPsbt(unsigned, mapOf(0x00L to prevoutTx))
        val raw = PsbtDecoder.decode(psbt)
        assertEquals(1, raw.inputs.size)
        assertNotNull(raw.inputs[0].nonWitnessUtxo)
        assertEquals(1, raw.outputCount)
    }

    @Test
    fun `decode rejects forged non-witness utxo`() {
        val prevoutTx = singleInputSingleOutputTx(txidBytes = randomBytes(32))
        val forged = singleInputSingleOutputTx(txidBytes = randomBytes(32, seed = 2))
        assertTrue(PsbtDecoder.transactionTxid(prevoutTx) != PsbtDecoder.transactionTxid(forged))
        val unsigned = unsignedTx(prevoutTxid = PsbtDecoder.transactionTxid(prevoutTx))
        val psbt = buildPsbt(unsigned, mapOf(0x00L to forged))
        val error = assertThrows(PsbtFormatException::class.java) { PsbtDecoder.decode(psbt) }
        assertTrue(error.message!!.contains("不一致"))
    }

    @Test
    fun `transaction txid ignores witness data`() {
        val legacy = singleInputSingleOutputTx(txidBytes = randomBytes(32))
        val segwit = addWitness(legacy)
        assertTrue(segwit.size > legacy.size)
        assertEquals(PsbtDecoder.transactionTxid(legacy), PsbtDecoder.transactionTxid(segwit))
    }

    @Test
    fun `accepts matching witness and non-witness utxo`() {
        val prevoutTx = singleInputSingleOutputTx(txidBytes = randomBytes(32))
        val unsigned = unsignedTx(prevoutTxid = PsbtDecoder.transactionTxid(prevoutTx))
        val witness = txOut(1000, byteArrayOf(0x51, 0x20, 0, 0))
        val psbt = buildPsbt(
            unsigned,
            mapOf(0x00L to prevoutTx),
            extraInputEntries = listOf(0x01L to witness)
        )
        val raw = PsbtDecoder.decode(psbt)
        assertNotNull(raw.inputs[0].witnessUtxo)
        assertNotNull(raw.inputs[0].nonWitnessUtxo)
    }

    @Test
    fun `rejects mismatched witness and non-witness utxo`() {
        val prevoutTx = singleInputSingleOutputTx(txidBytes = randomBytes(32))
        val unsigned = unsignedTx(prevoutTxid = PsbtDecoder.transactionTxid(prevoutTx))
        val forged = txOut(900, byteArrayOf(0x51, 0x20, 1, 0))
        val psbt = buildPsbt(
            unsigned,
            mapOf(0x00L to prevoutTx),
            extraInputEntries = listOf(0x01L to forged)
        )
        val error = assertThrows(PsbtFormatException::class.java) { PsbtDecoder.decode(psbt) }
        assertTrue(error.message!!.contains("witness_utxo"))
    }

    @Test
    fun `decode rejects duplicate keys`() {
        val unsigned = unsignedTx(prevoutTxid = Hashes.bytesToHex(randomBytes(32)))
        val psbt = buildPsbt(
            unsigned,
            mapOf(0x03L to byteArrayOf(1, 0, 0, 0)),
            extraInputEntries = listOf(0x03L to byteArrayOf(1, 0, 0, 0))
        )
        val error = assertThrows(PsbtFormatException::class.java) { PsbtDecoder.decode(psbt) }
        assertTrue(error.message!!.contains("重复"))
    }

    // ---- 最小 PSBT 构造 ----

    private fun randomBytes(size: Int, seed: Int = 1): ByteArray =
        ByteArray(size) { ((it + seed) * 37 + 11).toByte() }

    /** 一输入一输出的最小交易；prevout 指定 txid，输出为确定脚本。 */
    private fun singleInputSingleOutputTx(txidBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(uint32(1))
        out.write(1) // input count
        out.write(txidBytes.reversedArray()) // prevout txid，交易内按小端展示序
        out.write(uint32(0)) // vout
        out.write(0) // empty script
        out.write(uint32(0xFFFF_FFFF.toInt()))
        out.write(1) // output count
        out.write(uint64(1000))
        out.write(4)
        out.write(byteArrayOf(0x51, 0x20, 0, 0)) // OP_1 + push32 占位
        out.write(uint32(0))
        return out.toByteArray()
    }

    /** 引用给定 txid 的未签名交易；prevout 按交易内部字节序（展示序反转）存储。 */
    private fun unsignedTx(prevoutTxid: String): ByteArray {
        val txid = Hashes.hexToBytes(prevoutTxid)
        val out = ByteArrayOutputStream()
        out.write(uint32(1))
        out.write(1)
        out.write(txid.reversedArray())
        out.write(uint32(0))
        out.write(0)
        out.write(uint32(0xFFFF_FFFF.toInt()))
        out.write(1)
        out.write(uint64(900))
        out.write(4)
        out.write(byteArrayOf(0x51, 0x20, 0, 0))
        out.write(uint32(0))
        return out.toByteArray()
    }

    /** 为单输入交易插入 SegWit marker/flag 与一个见证项。 */
    private fun addWitness(legacy: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(legacy.copyOfRange(0, 4))
        out.write(0x00)
        out.write(0x01)
        out.write(legacy.copyOfRange(4, legacy.size - 4))
        out.write(1)
        out.write(1)
        out.write(0x51)
        out.write(legacy.copyOfRange(legacy.size - 4, legacy.size))
        return out.toByteArray()
    }

    private fun txOut(amount: Long, script: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(uint64(amount))
        out.write(compactSize(script.size))
        out.write(script)
        return out.toByteArray()
    }

    private fun buildPsbt(
        unsignedTx: ByteArray,
        inputEntries: Map<Long, ByteArray>,
        extraInputEntries: List<Pair<Long, ByteArray>> = emptyList()
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x70, 0x73, 0x62, 0x74, 0xFF.toByte()))
        out.write(blob(0x00L, unsignedTx))
        out.write(0) // global map 终止
        out.write(blob(inputEntries.keys.first(), inputEntries.values.first()))
        extraInputEntries.forEach { (type, value) -> out.write(blob(type, value)) }
        out.write(0) // input map 终止
        out.write(0) // output map 终止
        return out.toByteArray()
    }

    private fun blob(type: Long, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val key = byteArrayOf(type.toByte())
        out.write(compactSize(key.size))
        out.write(key)
        out.write(compactSize(value.size))
        out.write(value)
        return out.toByteArray()
    }

    private fun compactSize(value: Int): ByteArray = when {
        value < 0xfd -> byteArrayOf(value.toByte())
        value <= 0xffff -> byteArrayOf(0xFD.toByte(), (value and 0xff).toByte(), (value ushr 8).toByte())
        else -> throw IllegalArgumentException("测试不使用超长字段")
    }

    private fun uint32(value: Int): ByteArray = byteArrayOf(
        (value and 0xff).toByte(),
        ((value ushr 8) and 0xff).toByte(),
        ((value ushr 16) and 0xff).toByte(),
        ((value ushr 24) and 0xff).toByte()
    )

    private fun uint64(value: Long): ByteArray {
        val out = ByteArray(8)
        for (index in 0 until 8) {
            out[index] = ((value ushr (8 * index)) and 0xff).toByte()
        }
        return out
    }
}
