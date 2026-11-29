package org.gapvault.core.monero

import org.gapvault.core.evm.Keccak
import java.math.BigInteger

/** Monero 地址网络前缀与地址类型。 */
enum class MoneroNetwork(val standard: Int, val integrated: Int, val subaddress: Int) {
    MAINNET(18, 19, 42),
    TESTNET(53, 54, 63),
    STAGENET(24, 25, 36);

    companion object {
        fun ofPrefix(prefix: Int): Pair<MoneroNetwork, MoneroAddressType>? =
            entries.firstNotNullOfOrNull { network ->
                when (prefix) {
                    network.standard -> network to MoneroAddressType.STANDARD
                    network.integrated -> network to MoneroAddressType.INTEGRATED
                    network.subaddress -> network to MoneroAddressType.SUBADDRESS
                    else -> null
                }
            }
    }
}

enum class MoneroAddressType { STANDARD, INTEGRATED, SUBADDRESS }

/**
 * 解析后的 Monero 地址。
 *
 * [spend] 与 [view] 为压缩公钥（32 字节）；[paymentId] 仅集成地址有值。
 */
data class MoneroAddressInfo(
    val network: MoneroNetwork,
    val type: MoneroAddressType,
    val spend: ByteArray,
    val view: ByteArray,
    val paymentId: ByteArray?
) {
    override fun equals(other: Any?): Boolean = this === other ||
        (other is MoneroAddressInfo && network == other.network && type == other.type &&
            spend.contentEquals(other.spend) && view.contentEquals(other.view) &&
            (paymentId?.contentEquals(other.paymentId ?: ByteArray(0)) ?: (other.paymentId == null)))

    override fun hashCode(): Int = listOf(
        network, type, spend.contentHashCode(), view.contentHashCode(), paymentId?.contentHashCode()
    ).hashCode()
}

/**
 * Monero 地址编解码与校验。
 *
 * 与官方 wallet 一致：0x 前缀 + spend 公钥 + view 公钥（+ 8 字节 payment id）+ Keccak-256
 * 前 4 字节校验和，按 Monero Base58 分块编码。仅做格式与完整性校验，不涉及私钥。
 */
object MoneroAddress {

    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val DIGITS = ALPHABET.withIndex().associate { it.value to it.index }
    private val ENCODED_SIZES = intArrayOf(0, 2, 3, 5, 6, 7, 9, 10, 11)
    private val BLOCK_SIZES = mapOf(2 to 1, 3 to 2, 5 to 3, 6 to 4, 7 to 5, 9 to 6, 10 to 7, 11 to 8)
    private val BASE = BigInteger.valueOf(58)

    const val STANDARD_LENGTH = 95
    const val INTEGRATED_LENGTH = 106
    const val SUBADDRESS_LENGTH = 95

    /** 严格解析；任何长度、字符、前缀或校验和错误都返回 null。 */
    fun decode(text: String): MoneroAddressInfo? {
        val trimmed = text.trim()
        if (trimmed.length != STANDARD_LENGTH && trimmed.length != INTEGRATED_LENGTH) return null
        val bytes = decodeBase58(trimmed) ?: return null
        if (bytes.size != 69 && bytes.size != 77) return null

        val prefix = bytes[0].toInt() and 0xff
        val (network, type) = MoneroNetwork.ofPrefix(prefix) ?: return null
        val integrated = type == MoneroAddressType.INTEGRATED
        if (integrated != (bytes.size == 77)) return null

        val checksumOffset = if (integrated) 73 else 65
        val payload = bytes.copyOfRange(0, checksumOffset)
        val expected = Keccak.keccak256(payload)
        for (index in 0 until 4) {
            if (bytes[checksumOffset + index] != expected[index]) return null
        }

        return MoneroAddressInfo(
            network = network,
            type = type,
            spend = bytes.copyOfRange(1, 33),
            view = bytes.copyOfRange(33, 65),
            paymentId = if (integrated) bytes.copyOfRange(65, 73) else null
        )
    }

    /** 仅判断是否为指定网络（默认主网）的合法地址。 */
    fun isValid(text: String, network: MoneroNetwork = MoneroNetwork.MAINNET): Boolean =
        decode(text)?.network == network

    /** 由公钥与类型编码地址；供测试与后续子地址/集成地址生成使用。 */
    fun encode(
        network: MoneroNetwork,
        type: MoneroAddressType,
        spend: ByteArray,
        view: ByteArray,
        paymentId: ByteArray? = null
    ): String {
        require(spend.size == 32 && view.size == 32) { "Monero 公钥必须为 32 字节" }
        val prefix = when (type) {
            MoneroAddressType.STANDARD -> network.standard
            MoneroAddressType.INTEGRATED -> network.integrated
            MoneroAddressType.SUBADDRESS -> network.subaddress
        }
        val body = when (type) {
            MoneroAddressType.INTEGRATED -> {
                require(paymentId != null && paymentId.size == 8) { "集成地址必须包含 8 字节 payment id" }
                byteArrayOf(prefix.toByte()) + spend + view + paymentId
            }
            else -> {
                require(paymentId == null) { "非集成地址不得携带 payment id" }
                byteArrayOf(prefix.toByte()) + spend + view
            }
        }
        val checksum = Keccak.keccak256(body).copyOfRange(0, 4)
        return encodeBase58(body + checksum)
    }

    private fun encodeBase58(payload: ByteArray): String {
        val result = StringBuilder()
        var offset = 0
        while (offset < payload.size) {
            val blockSize = minOf(8, payload.size - offset)
            var value = BigInteger.ZERO
            for (index in 0 until blockSize) {
                value = value.shiftLeft(8)
                    .or(BigInteger.valueOf((payload[offset + index].toLong() and 0xff)))
            }
            val encoded = CharArray(ENCODED_SIZES[blockSize])
            for (index in encoded.indices) {
                val digit = value.mod(BASE).toInt()
                encoded[index] = ALPHABET[digit]
                value = value.divide(BASE)
            }
            result.append(String(encoded.reversedArray()))
            offset += blockSize
        }
        return result.toString()
    }

    private fun decodeBase58(text: String): ByteArray? {
        val out = ArrayList<Byte>(text.length)
        var offset = 0
        while (offset < text.length) {
            val remaining = text.length - offset
            val encodedSize = minOf(11, remaining)
            // 尾块只允许官方长度集合中的取值；11 代表完整 8 字节块。
            val blockSize = BLOCK_SIZES[encodedSize] ?: return null
            var value = BigInteger.ZERO
            for (index in 0 until encodedSize) {
                val digit = DIGITS[text[offset + index]] ?: return null
                value = value.multiply(BASE).add(BigInteger.valueOf(digit.toLong()))
            }
            if (value.bitLength() > blockSize * 8) return null
            val block = value.toByteArray()
            val padded = if (block.size > blockSize) {
                // BigInteger 可能带前导 0 字节；超出说明数值溢出。
                if (block.size == blockSize + 1 && block[0] == 0.toByte()) block.copyOfRange(1, block.size)
                else return null
            } else {
                ByteArray(blockSize - block.size) + block
            }
            padded.forEach { out.add(it) }
            offset += encodedSize
        }
        return out.toByteArray()
    }
}
