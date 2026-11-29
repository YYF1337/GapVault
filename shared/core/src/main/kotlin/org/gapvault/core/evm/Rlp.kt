package org.gapvault.core.evm

import java.io.ByteArrayOutputStream
import java.math.BigInteger

/** RLP 编码项。 */
sealed interface RlpItem

/** RLP 字节串。 */
class RlpBytes(val value: ByteArray) : RlpItem

/** RLP 列表。 */
class RlpList(val items: List<RlpItem>) : RlpItem

/**
 * 最小 RLP 编码器。
 *
 * 仅提供字节串、列表与无符号整数三种编码；整数按最小大端表示，零编码为空字节串。
 */
object Rlp {

    fun bytes(value: ByteArray): RlpItem = RlpBytes(value)

    fun uint(value: BigInteger): RlpItem {
        require(value.signum() >= 0) { "RLP 整数必须为非负数" }
        return RlpBytes(minimal(value))
    }

    fun uint(value: Long): RlpItem = uint(BigInteger.valueOf(value))

    fun list(vararg items: RlpItem): RlpItem = RlpList(items.toList())

    fun list(items: List<RlpItem>): RlpItem = RlpList(items)

    fun encode(item: RlpItem): ByteArray = when (item) {
        is RlpBytes -> encodeBytes(item.value)
        is RlpList -> encodeList(item.items)
    }

    private fun encodeBytes(value: ByteArray): ByteArray {
        if (value.size == 1 && (value[0].toInt() and 0xff) < 0x80) return value.copyOf()
        return prefix(0x80, value.size) + value
    }

    private fun encodeList(items: List<RlpItem>): ByteArray {
        val payload = ByteArrayOutputStream()
        items.forEach { payload.write(encode(it)) }
        return prefix(0xc0, payload.size()) + payload.toByteArray()
    }

    private fun prefix(base: Int, length: Int): ByteArray = when {
        length <= 55 -> byteArrayOf((base + length).toByte())
        else -> {
            val lengthBytes = minimal(BigInteger.valueOf(length.toLong()))
            byteArrayOf((base + 55 + lengthBytes.size).toByte()) + lengthBytes
        }
    }

    private fun minimal(value: BigInteger): ByteArray {
        if (value.signum() == 0) return ByteArray(0)
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
            bytes.copyOfRange(1, bytes.size)
        } else {
            bytes
        }
    }
}
