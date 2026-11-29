package org.gapvault.core.ton

import org.gapvault.core.chain.Hashes
import java.io.ByteArrayOutputStream
import java.util.IdentityHashMap

/**
 * TON Cell：最多 1023 位与 4 个引用。
 *
 * 实现表示哈希、深度与标准 BOC 序列化/反序列化，用于钱包状态与外部消息。
 */
class TonCell internal constructor(
    private val bits: BooleanArray,
    val refs: List<TonCell>
) {

    init {
        require(bits.size <= 1023) { "TON Cell 位数超出上限" }
        require(refs.size <= 4) { "TON Cell 引用数超出上限" }
    }

    val bitLength: Int
        get() = bits.size

    val depth: Int by lazy {
        refs.maxOfOrNull { it.depth + 1 } ?: 0
    }

    private val cachedHash: ByteArray by lazy {
        val data = dataBytes()
        val out = ByteArrayOutputStream()
        out.write(refs.size)
        out.write((bits.size / 8) * 2 + if (bits.size % 8 == 0) 0 else 1)
        out.write(data)
        refs.forEach { child ->
            out.write((child.depth ushr 8) and 0xFF)
            out.write(child.depth and 0xFF)
        }
        refs.forEach { child ->
            out.write(child.hash())
        }
        Hashes.sha256(out.toByteArray())
    }

    fun hash(): ByteArray = cachedHash.copyOf()

    fun bits(): BooleanArray = bits.copyOf()

    internal fun dataBytes(): ByteArray {
        val bytes = ByteArray((bits.size + 7) / 8)
        bits.forEachIndexed { index, value ->
            if (value) bytes[index / 8] = (bytes[index / 8].toInt() or (1 shl (7 - index % 8))).toByte()
        }
        if (bits.size % 8 != 0) {
            val index = bits.size
            bytes[index / 8] = (bytes[index / 8].toInt() or (1 shl (7 - index % 8))).toByte()
        }
        return bytes
    }

    /** 标准 BOC 序列化；默认附带 CRC32C。 */
    fun toBoc(hasCrc32c: Boolean = true): ByteArray {
        val order = ArrayList<TonCell>()
        val indexes = IdentityHashMap<TonCell, Int>()
        fun visit(cell: TonCell) {
            if (indexes.containsKey(cell)) return
            cell.refs.forEach(::visit)
            indexes[cell] = order.size
            order.add(cell)
        }
        visit(this)

        val refBytes = bytesFor(order.size)
        val serialized = order.map { cell ->
            val data = cell.dataBytes()
            val out = ByteArrayOutputStream()
            out.write(cell.refs.size)
            out.write((cell.bits.size / 8) * 2 + if (cell.bits.size % 8 == 0) 0 else 1)
            out.write(data)
            cell.refs.forEach { child ->
                val index = indexes[child] ?: error("TON Cell 引用未排序")
                writeUint(out, index, refBytes)
            }
            out.toByteArray()
        }
        val totalSize = serialized.sumOf { it.size }
        val sizeBytes = bytesFor(maxOf(order.size, 1))
        val offsetBytes = bytesFor(maxOf(totalSize, 1))

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xB5.toByte(), 0xEE.toByte(), 0x9C.toByte(), 0x72))
        out.write((if (hasCrc32c) 0x40 else 0) or sizeBytes)
        out.write(offsetBytes)
        writeUint(out, order.size, sizeBytes)
        writeUint(out, 1, sizeBytes)
        writeUint(out, 0, sizeBytes)
        writeUint(out, totalSize, offsetBytes)
        writeUint(out, order.size - 1, sizeBytes)
        serialized.forEach { out.write(it) }
        val body = out.toByteArray()
        if (!hasCrc32c) return body
        val crc = crc32c(body, 0, body.size)
        return body + byteArrayOf(
            crc.toByte(),
            (crc ushr 8).toByte(),
            (crc ushr 16).toByte(),
            (crc ushr 24).toByte()
        )
    }

    companion object {

        /** 空 Cell。 */
        val EMPTY: TonCell = TonCellBuilder().endCell()

        /** 解析 BOC，返回根 Cell。 */
        fun fromBoc(bytes: ByteArray): TonCell {
            require(bytes.size >= 20) { "TON BOC 长度不足" }
            require(
                bytes[0] == 0xB5.toByte() && bytes[1] == 0xEE.toByte() &&
                    bytes[2] == 0x9C.toByte() && bytes[3] == 0x72.toByte()
            ) { "TON BOC magic 非法" }
            val flags = bytes[4].toInt() and 0xFF
            val hasIndex = flags and 0x80 != 0
            val hasCrc = flags and 0x40 != 0
            val sizeBytes = flags and 0x07
            require(sizeBytes in 1..4) { "TON BOC 尺寸字段非法" }
            val offsetBytes = bytes[5].toInt() and 0xFF
            require(offsetBytes in 1..8) { "TON BOC 偏移尺寸非法" }

            val end = if (hasCrc) bytes.size - 4 else bytes.size
            if (hasCrc) {
                val expected = crc32c(bytes, 0, end)
                val actual = (bytes[end].toInt() and 0xFF) or
                    ((bytes[end + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[end + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[end + 3].toInt() and 0xFF) shl 24)
                require(expected == actual) { "TON BOC CRC32C 校验失败" }
            }

            var position = 6
            fun readSize(width: Int): Int {
                require(position + width <= end) { "TON BOC 头部截断" }
                var value = 0
                repeat(width) {
                    value = (value shl 8) or (bytes[position++].toInt() and 0xFF)
                }
                return value
            }

            val cellsNum = readSize(sizeBytes)
            val rootsNum = readSize(sizeBytes)
            val absent = readSize(sizeBytes)
            val totalSize = readSize(offsetBytes)
            require(cellsNum > 0 && rootsNum > 0) { "TON BOC 单元数量非法" }
            require(absent <= cellsNum) { "TON BOC 缺失单元数量非法" }
            val roots = List(rootsNum) { readSize(sizeBytes) }
            if (hasIndex) {
                position += cellsNum * offsetBytes
                require(position <= end) { "TON BOC 索引截断" }
            }
            val cellsStart = position
            val rawCells = ArrayList<RawCell>(cellsNum)
            repeat(cellsNum) {
                require(position + 2 <= end) { "TON BOC 单元头部截断" }
                val d1 = bytes[position++].toInt() and 0xFF
                val d2 = bytes[position++].toInt() and 0xFF
                val refCount = d1 and 0x07
                val dataLength = (d2 + 1) / 2
                require(position + dataLength <= end) { "TON BOC 单元数据截断" }
                val data = bytes.copyOfRange(position, position + dataLength)
                position += dataLength
                val refs = IntArray(refCount)
                require(position + refCount * sizeBytes <= end) { "TON BOC 单元引用截断" }
                repeat(refCount) { index ->
                    var value = 0
                    repeat(sizeBytes) {
                        value = (value shl 8) or (bytes[position++].toInt() and 0xFF)
                    }
                    refs[index] = value
                }
                rawCells.add(RawCell(d2 and 0x01 != 0, data, refs))
            }
            require(position == cellsStart + totalSize) { "TON BOC 单元总长度不一致" }
            require(position == end) { "TON BOC 尾部存在多余数据" }

            val built = arrayOfNulls<TonCell>(cellsNum)
            val visiting = BooleanArray(cellsNum)
            fun build(index: Int): TonCell {
                require(index in 0 until cellsNum) { "TON BOC 引用索引越界" }
                built[index]?.let { return it }
                require(!visiting[index]) { "TON BOC 存在循环引用" }
                visiting[index] = true
                val raw = rawCells[index]
                val bitCount = if (!raw.completion) {
                    raw.data.size * 8
                } else {
                    require(raw.data.isNotEmpty()) { "TON BOC 完成标志非法" }
                    var last = 0
                    for (bit in 0..7) {
                        if (raw.data.last().toInt() and (1 shl bit) != 0) {
                            last = 7 - bit
                            break
                        }
                    }
                    (raw.data.size - 1) * 8 + last
                }
                val bits = BooleanArray(bitCount)
                for (indexBit in 0 until bitCount) {
                    bits[indexBit] =
                        raw.data[indexBit / 8].toInt() and (1 shl (7 - indexBit % 8)) != 0
                }
                val children = raw.refs.map(::build)
                return TonCell(bits, children).also { built[index] = it }
            }

            return build(roots.first())
        }

        private fun bytesFor(value: Int): Int = when {
            value <= 0xFF -> 1
            value <= 0xFFFF -> 2
            value <= 0xFFFFFF -> 3
            else -> 4
        }

        private fun writeUint(out: ByteArrayOutputStream, value: Int, bytes: Int) {
            for (index in bytes - 1 downTo 0) {
                out.write((value ushr (index * 8)) and 0xFF)
            }
        }

        private class RawCell(
            val completion: Boolean,
            val data: ByteArray,
            val refs: IntArray
        )
    }
}

/** TON Cell 构建器；按大端顺序写入位与整数。 */
class TonCellBuilder {

    private val bits = ArrayList<Boolean>(256)
    private val refs = ArrayList<TonCell>()

    fun storeBit(value: Boolean): TonCellBuilder {
        require(bits.size < 1023) { "TON Cell 位数超出上限" }
        bits.add(value)
        return this
    }

    fun storeUint(value: Long, bitCount: Int): TonCellBuilder {
        require(bitCount in 0..64) { "TON 无符号整数位数非法" }
        require(bitCount == 64 || value ushr bitCount == 0L) { "TON 无符号整数溢出" }
        for (index in bitCount - 1 downTo 0) {
            bits.add((value ushr index) and 1L == 1L)
        }
        require(bits.size <= 1023) { "TON Cell 位数超出上限" }
        return this
    }

    fun storeInt(value: Int, bitCount: Int): TonCellBuilder {
        require(bitCount in 1..32) { "TON 有符号整数位数非法" }
        val min = -(1L shl (bitCount - 1))
        val max = (1L shl (bitCount - 1)) - 1
        require(value.toLong() in min..max) { "TON 有符号整数溢出" }
        val masked = value.toLong() and ((1L shl bitCount) - 1)
        return storeUint(masked, bitCount)
    }

    fun storeBytes(bytes: ByteArray): TonCellBuilder {
        bytes.forEach { byte ->
            storeUint(byte.toLong() and 0xFF, 8)
        }
        return this
    }

    fun storeRef(cell: TonCell): TonCellBuilder {
        require(refs.size < 4) { "TON Cell 引用数超出上限" }
        refs.add(cell)
        return this
    }

    /** Gram99 与 CurrencyCollection 使用：4 位字节长度 + 大端金额。 */
    fun storeCoins(value: Long): TonCellBuilder {
        require(value >= 0) { "TON 金额不能为负" }
        if (value == 0L) return storeUint(0, 4)
        val bytes = ByteArray(8)
        var remaining = value
        for (index in 7 downTo 0) {
            bytes[index] = (remaining and 0xFF).toByte()
            remaining = remaining ushr 8
        }
        var start = 0
        while (start < 7 && bytes[start] == 0.toByte()) start++
        val length = 8 - start
        storeUint(length.toLong(), 4)
        for (index in start until 8) {
            storeUint(bytes[index].toLong() and 0xFF, 8)
        }
        return this
    }

    /** VarUInteger 16 大数值版本；Jetton 金额可能超出 Long。 */
    fun storeVarUint16(value: java.math.BigInteger): TonCellBuilder {
        require(value.signum() >= 0) { "TON 金额不能为负" }
        require(value.bitLength() <= 120) { "TON 金额超出范围" }
        if (value.signum() == 0) return storeUint(0, 4)
        val bytes = value.toByteArray()
        var start = 0
        while (start < bytes.size - 1 && bytes[start] == 0.toByte()) start++
        val payload = bytes.copyOfRange(start, bytes.size)
        require(payload.size <= 15) { "TON 金额超出范围" }
        storeUint(payload.size.toLong(), 4)
        payload.forEach { storeUint(it.toLong() and 0xFF, 8) }
        return this
    }

    fun endCell(): TonCell = TonCell(bits.toBooleanArray(), refs.toList())
}

/** Castagnoli CRC32C，BOC 校验使用。 */
internal object Crc32c {

    private val TABLE = IntArray(256) { value ->
        var crc = value
        repeat(8) {
            crc = if (crc and 1 != 0) (crc ushr 1) xor 0x82F63B78.toInt() else crc ushr 1
        }
        crc
    }

    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        var crc = 0xFFFFFFFF.toInt()
        for (index in offset until offset + length) {
            crc = TABLE[(crc xor data[index].toInt()) and 0xFF] xor (crc ushr 8)
        }
        return crc.inv()
    }
}

private fun crc32c(data: ByteArray, offset: Int, length: Int): Int =
    Crc32c.compute(data, offset, length)
