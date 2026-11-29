package org.gapvault.core.btc

import org.gapvault.core.chain.Hashes
import java.io.ByteArrayOutputStream

/** PSBT 二进制结构非法。 */
internal class PsbtFormatException(message: String) : IllegalArgumentException(message)

/** 顺序读取字节缓冲区。 */
internal class ByteCursor(private val data: ByteArray) {

    private var offset = 0

    val remaining: Int
        get() = data.size - offset

    val position: Int
        get() = offset

    fun peekU8(): Int {
        require(remaining >= 1) { "PSBT 数据截断" }
        return data[offset].toInt() and 0xff
    }

    fun readU8(): Int {
        val value = peekU8()
        offset += 1
        return value
    }

    fun readBytes(count: Int): ByteArray {
        require(count >= 0 && count <= remaining) { "PSBT 数据截断" }
        val slice = data.copyOfRange(offset, offset + count)
        offset += count
        return slice
    }

    fun readU32(): Long {
        var value = 0L
        for (shift in 0 until 4) value = value or (readU8().toLong() shl (8 * shift))
        return value
    }

    fun readU64(): Long {
        var value = 0L
        for (shift in 0 until 8) value = value or (readU8().toLong() shl (8 * shift))
        return value
    }

    fun readCompactSize(): Long {
        val first = readU8()
        return when {
            first < 0xfd -> first.toLong()
            first == 0xfd -> readU16()
            first == 0xfe -> readU32()
            else -> readU64()
        }
    }

    private fun readU16(): Long = readU8().toLong() or (readU8().toLong() shl 8)
}

/** PSBT 输入中的前序输出信息。 */
internal data class RawTxOut(val valueSat: Long, val scriptPubKey: ByteArray)

/** PSBT 输入映射中与核对相关的字段。 */
internal class RawPsbtInput(
    val witnessUtxo: RawTxOut?,
    val nonWitnessUtxo: ByteArray?,
    val sighashType: Long?,
    val partialSignatureCount: Int,
    val bip32Fingerprints: List<String>
)

/** PSBT 解析结果，仅保留核对所需字段。 */
internal class RawPsbt(
    val unsignedTx: ByteArray,
    val inputs: List<RawPsbtInput>,
    val outputCount: Int
)

/**
 * BIP-174 PSBT v0 解析器。
 *
 * 提取未签名交易与输入前序输出；`non_witness_utxo` 必须与输入引用的
 * 前序交易 ID 一致，不一致立即拒绝，防止展示内容与签名字节分离。
 */
internal object PsbtDecoder {

    private val MAGIC = byteArrayOf(0x70, 0x73, 0x62, 0x74, 0xff.toByte())

    private const val GLOBAL_UNSIGNED_TX = 0x00L
    private const val GLOBAL_VERSION = 0xfbL

    private const val INPUT_NON_WITNESS_UTXO = 0x00L
    private const val INPUT_WITNESS_UTXO = 0x01L
    private const val INPUT_PARTIAL_SIG = 0x02L
    private const val INPUT_SIGHASH_TYPE = 0x03L
    private const val INPUT_BIP32_DERIVATION = 0x06L

    fun decode(data: ByteArray): RawPsbt {
        val cursor = ByteCursor(data)
        val magic = cursor.readBytes(MAGIC.size)
        if (!magic.contentEquals(MAGIC)) throw PsbtFormatException("PSBT 魔数不匹配")

        val global = readMap(cursor)
        var unsignedTx: ByteArray? = null
        var version = 0L
        global.forEach { entry ->
            when (entry.type) {
                GLOBAL_UNSIGNED_TX -> unsignedTx = entry.value
                GLOBAL_VERSION -> version = littleEndianToLong(entry.value)
            }
        }
        if (version != 0L) throw PsbtFormatException("暂不支持 PSBT v$version")
        val txBytes = unsignedTx ?: throw PsbtFormatException("PSBT 缺少未签名交易")

        val prevoutTxids = parsePrevoutTxids(txBytes)
        val inputs = List(prevoutTxids.prevouts.size) {
            readInput(cursor, prevoutTxids.prevouts[it])
        }
        repeat(prevoutTxids.outputCount) { readMap(cursor) }
        if (cursor.remaining != 0) throw PsbtFormatException("PSBT 尾部存在多余数据")

        return RawPsbt(txBytes, inputs, prevoutTxids.outputCount)
    }

    /** 计算序列化交易的 txid：去除 SegWit 见证后双重 SHA-256 并反序。 */
    internal fun transactionTxid(serialized: ByteArray): String = parsePrevoutTx(serialized).txid

    private class PrevoutTx(val txid: String, val outputs: List<RawTxOut>)

    /** 解析前序交易；witness 不参与 txid，同时返回全部输出供 UTXO 交叉校验。 */
    private fun parsePrevoutTx(serialized: ByteArray): PrevoutTx {
        val cursor = ByteCursor(serialized)
        val version = cursor.readBytes(4)
        var hasWitness = false
        if (cursor.remaining >= 2 && cursor.peekU8() == 0x00) {
            cursor.readU8()
            val flag = cursor.readU8()
            if (flag != 0x01) throw PsbtFormatException("前序交易见证标记非法")
            hasWitness = true
        }
        val inputStart = cursor.position
        val inputCount = cursor.readCompactSize()
        if (inputCount <= 0 || inputCount > Int.MAX_VALUE) {
            throw PsbtFormatException("前序交易输入数量非法")
        }
        repeat(inputCount.toInt()) {
            cursor.readBytes(36)
            val scriptLength = cursor.readCompactSize()
            if (scriptLength > Int.MAX_VALUE) throw PsbtFormatException("前序交易输入脚本过长")
            cursor.readBytes(scriptLength.toInt())
            cursor.readU32()
        }
        val inputEnd = cursor.position
        val outputStart = cursor.position
        val outputCount = cursor.readCompactSize()
        if (outputCount <= 0 || outputCount > Int.MAX_VALUE) {
            throw PsbtFormatException("前序交易输出数量非法")
        }
        val outputs = ArrayList<RawTxOut>(outputCount.toInt())
        repeat(outputCount.toInt()) {
            val amount = cursor.readU64()
            val scriptLength = cursor.readCompactSize()
            if (scriptLength > Int.MAX_VALUE) throw PsbtFormatException("前序交易输出脚本过长")
            outputs += RawTxOut(amount, cursor.readBytes(scriptLength.toInt()))
        }
        val outputEnd = cursor.position
        if (hasWitness) {
            repeat(inputCount.toInt()) {
                val items = cursor.readCompactSize()
                if (items > Int.MAX_VALUE) throw PsbtFormatException("前序交易见证数量非法")
                repeat(items.toInt()) {
                    val itemLength = cursor.readCompactSize()
                    if (itemLength > Int.MAX_VALUE) throw PsbtFormatException("前序交易见证长度非法")
                    cursor.readBytes(itemLength.toInt())
                }
            }
        }
        val lockTime = cursor.readBytes(4)
        if (cursor.remaining != 0) throw PsbtFormatException("前序交易尾部存在多余数据")

        val legacy = ByteArrayOutputStream()
        legacy.write(version)
        legacy.write(serialized, inputStart, inputEnd - inputStart)
        legacy.write(serialized, outputStart, outputEnd - outputStart)
        legacy.write(lockTime)
        val txid = Hashes.bytesToHex(Hashes.doubleSha256(legacy.toByteArray()).reversedArray())
        return PrevoutTx(txid, outputs)
    }

    private class PrevoutRef(val txid: String, val vout: Int)
    private class UnsignedTxInfo(val prevouts: List<PrevoutRef>, val outputCount: Int)

    /** 解析未签名交易，提取每个输入引用的前序交易 ID、输出索引与输出数量。 */
    private fun parsePrevoutTxids(tx: ByteArray): UnsignedTxInfo {
        val cursor = ByteCursor(tx)
        cursor.readU32()
        if (cursor.remaining >= 2 && cursor.peekU8() == 0x00) {
            cursor.readU8()
            val flag = cursor.readU8()
            if (flag != 0x01) throw PsbtFormatException("未签名交易标记非法")
        }
        val inputCount = cursor.readCompactSize()
        if (inputCount <= 0 || inputCount > Int.MAX_VALUE) throw PsbtFormatException("交易输入数量非法")
        val prevouts = mutableListOf<PrevoutRef>()
        repeat(inputCount.toInt()) {
            val prevout = cursor.readBytes(36)
            val txid = Hashes.bytesToHex(prevout.copyOfRange(0, 32).reversedArray())
            var vout = 0L
            for (index in 0 until 4) {
                vout = vout or ((prevout[32 + index].toLong() and 0xff) shl (8 * index))
            }
            if (vout > Int.MAX_VALUE) throw PsbtFormatException("前序输出索引非法")
            prevouts += PrevoutRef(txid, vout.toInt())
            val scriptLength = cursor.readCompactSize()
            if (scriptLength > Int.MAX_VALUE) throw PsbtFormatException("输入脚本过长")
            cursor.readBytes(scriptLength.toInt())
            cursor.readU32()
        }
        val outputCount = cursor.readCompactSize()
        if (outputCount <= 0 || outputCount > Int.MAX_VALUE) throw PsbtFormatException("交易输出数量非法")
        return UnsignedTxInfo(prevouts, outputCount.toInt())
    }

    private class Entry(val type: Long, val value: ByteArray)

    private fun readMap(cursor: ByteCursor): List<Entry> {
        val entries = mutableListOf<Entry>()
        val seenKeys = HashSet<String>()
        while (true) {
            val keyLength = cursor.readCompactSize()
            if (keyLength == 0L) break
            if (keyLength > Int.MAX_VALUE) throw PsbtFormatException("PSBT 键过长")
            val key = ByteCursor(cursor.readBytes(keyLength.toInt()))
            val type = key.readCompactSize()
            val keyBody = key.readBytes(key.remaining)
            val valueLength = cursor.readCompactSize()
            if (valueLength > Int.MAX_VALUE) throw PsbtFormatException("PSBT 值过长")
            val identity = type.toString() + ":" + Hashes.bytesToHex(keyBody)
            if (!seenKeys.add(identity)) throw PsbtFormatException("PSBT 键重复")
            entries += Entry(type, cursor.readBytes(valueLength.toInt()))
        }
        return entries
    }

    private fun readInput(cursor: ByteCursor, prevout: PrevoutRef): RawPsbtInput {
        val entries = readMap(cursor)
        var witnessUtxo: RawTxOut? = null
        var nonWitnessUtxo: ByteArray? = null
        var parsedNonWitness: PrevoutTx? = null
        var sighashType: Long? = null
        var partialSignatures = 0
        val fingerprints = mutableSetOf<String>()

        entries.forEach { entry ->
            when (entry.type) {
                INPUT_NON_WITNESS_UTXO -> {
                    val parsed = parsePrevoutTx(entry.value)
                    if (parsed.txid != prevout.txid) {
                        throw PsbtFormatException(
                            "non_witness_utxo 与前序交易 ID 不一致：${parsed.txid} != ${prevout.txid}"
                        )
                    }
                    parsedNonWitness = parsed
                    nonWitnessUtxo = entry.value
                }
                INPUT_WITNESS_UTXO -> witnessUtxo = parseTxOut(entry.value)
                INPUT_PARTIAL_SIG -> partialSignatures += 1
                INPUT_SIGHASH_TYPE -> if (entry.value.size == 4) {
                    sighashType = littleEndianToLong(entry.value)
                }
                // BIP32 派生信息的前 4 字节为主密钥指纹，用于钱包匹配。
                INPUT_BIP32_DERIVATION -> if (entry.value.size >= 4) {
                    fingerprints += entry.value.copyOfRange(0, 4).toHex()
                }
            }
        }
        val witness = witnessUtxo
        val nonWitness = parsedNonWitness
        if (nonWitness != null) {
            val output = nonWitness.outputs.getOrNull(prevout.vout)
                ?: throw PsbtFormatException("non_witness_utxo 缺少前序输出 ${prevout.vout}")
            if (witness != null &&
                (output.valueSat != witness.valueSat ||
                    !output.scriptPubKey.contentEquals(witness.scriptPubKey))
            ) {
                throw PsbtFormatException("witness_utxo 与 non_witness_utxo 不一致")
            }
        }
        return RawPsbtInput(
            witnessUtxo = witnessUtxo,
            nonWitnessUtxo = nonWitnessUtxo,
            sighashType = sighashType,
            partialSignatureCount = partialSignatures,
            bip32Fingerprints = fingerprints.toList()
        )
    }

    private fun parseTxOut(value: ByteArray): RawTxOut {
        val cursor = ByteCursor(value)
        val amount = cursor.readU64()
        val scriptLength = cursor.readCompactSize()
        if (scriptLength > Int.MAX_VALUE) throw PsbtFormatException("前序输出脚本过长")
        val script = cursor.readBytes(scriptLength.toInt())
        if (cursor.remaining != 0) throw PsbtFormatException("前序输出长度不一致")
        return RawTxOut(amount, script)
    }

    private fun littleEndianToLong(bytes: ByteArray): Long {
        if (bytes.size > 8) throw PsbtFormatException("整数字段过长")
        var value = 0L
        for (index in bytes.indices) value = value or ((bytes[index].toLong() and 0xff) shl (8 * index))
        return value
    }
}

private const val HEX_DIGITS = "0123456789abcdef"

internal fun ByteArray.toHex(): String = buildString(size * 2) {
    for (byte in this@toHex) {
        val value = byte.toInt() and 0xff
        append(HEX_DIGITS[value ushr 4])
        append(HEX_DIGITS[value and 0x0f])
    }
}
