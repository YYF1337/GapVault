package org.gapvault.core.chain

/** Bech32 / Bech32m 编解码。 */
object Bech32 {

    enum class Variant { BECH32, BECH32M }

    data class Decoded(val hrp: String, val data: ByteArray, val variant: Variant)

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32_CONST = 1
    private const val BECH32M_CONST = 0x2bc830a3
    private val INDEX = IntArray(128) { -1 }.also { table ->
        CHARSET.forEachIndexed { index, char -> table[char.code] = index }
    }

    fun encode(hrp: String, data: ByteArray, bech32m: Boolean = false): String =
        encodeWords(hrp, toWords(data), bech32m)

    /** 8 位字节转 5 位 Bech32 数据字。 */
    fun toWords(data: ByteArray): List<Int> = convertBits(data, 8, 5, true)

    fun encodeWords(hrp: String, words: List<Int>, bech32m: Boolean = false): String {
        require(hrp.isNotBlank() && hrp.all { it.code in 33..126 }) { "Bech32 HRP 非法" }
        val checksum = createChecksum(hrp.lowercase(), words, bech32m)
        return buildString {
            append(hrp.lowercase())
            append('1')
            (words + checksum).forEach { append(CHARSET[it]) }
        }
    }

    fun decode(text: String): Decoded {
        val (hrp, words) = decodeWords(text)
        val bytes = wordsToBytes(words)
        return Decoded(hrp, bytes, variantOf(words, hrp))
    }

    /** 5 位数据字转字节；用于 SegWit 见证程序等已剥离版本字的数据。 */
    fun wordsToBytes(words: List<Int>): ByteArray =
        convertBits(words, 5, 8, false).map { it.toByte() }.toByteArray()

    fun decodeWords(text: String): Pair<String, List<Int>> {
        val value = text.trim()
        require(value.length in 8..90) { "Bech32 长度非法" }
        require(value.lowercase() == value || value.uppercase() == value) {
            "Bech32 大小写混用"
        }
        val normalized = value.lowercase()
        val separator = normalized.lastIndexOf('1')
        require(separator in 1 until normalized.length - 6) { "Bech32 分隔符位置非法" }
        val hrp = normalized.substring(0, separator)
        val words = normalized.substring(separator + 1).map { char ->
            val digit = if (char.code < INDEX.size) INDEX[char.code] else -1
            require(digit >= 0) { "Bech32 字符非法" }
            digit
        }
        require(verifyChecksum(hrp, words)) { "Bech32 校验和错误" }
        return hrp to words.dropLast(6)
    }

    private fun variantOf(words: List<Int>, hrp: String): Variant {
        val checksum = polymod(hrpExpand(hrp) + words + listOf(0, 0, 0, 0, 0, 0))
        return if (checksum == BECH32M_CONST) Variant.BECH32M else Variant.BECH32
    }

    private fun createChecksum(hrp: String, words: List<Int>, bech32m: Boolean): List<Int> {
        val constant = if (bech32m) BECH32M_CONST else BECH32_CONST
        val values = hrpExpand(hrp) + words + listOf(0, 0, 0, 0, 0, 0)
        val polymod = polymod(values) xor constant
        return (0 until 6).map { (polymod ushr (5 * (5 - it))) and 31 }
    }

    private fun verifyChecksum(hrp: String, words: List<Int>): Boolean {
        val checksum = polymod(hrpExpand(hrp) + words)
        return checksum == BECH32_CONST || checksum == BECH32M_CONST
    }

    private fun hrpExpand(hrp: String): List<Int> =
        hrp.map { it.code ushr 5 } + listOf(0) + hrp.map { it.code and 31 }

    private fun polymod(values: List<Int>): Int {
        val generator = intArrayOf(
            0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3
        )
        var checksum = 1
        values.forEach { value ->
            val top = checksum ushr 25
            checksum = ((checksum and 0x1ffffff) shl 5) xor value
            for (index in 0..4) {
                if ((top ushr index) and 1 == 1) checksum = checksum xor generator[index]
            }
        }
        return checksum
    }

    private fun convertBits(data: ByteArray, from: Int, to: Int, pad: Boolean): List<Int> {
        var accumulator = 0
        var bits = 0
        val result = mutableListOf<Int>()
        val maxValue = (1 shl to) - 1
        data.forEach { byte ->
            val value = byte.toInt() and 0xff
            require((value ushr from) == 0) { "Bech32 数据超出位宽" }
            accumulator = (accumulator shl from) or value
            bits += from
            while (bits >= to) {
                bits -= to
                result += (accumulator ushr bits) and maxValue
            }
        }
        if (pad) {
            if (bits > 0) result += (accumulator shl (to - bits)) and maxValue
        } else {
            require(bits < from) { "Bech32 填充非法" }
            require((accumulator shl (to - bits)) and maxValue == 0) { "Bech32 填充非零" }
        }
        return result
    }

    private fun convertBits(data: List<Int>, from: Int, to: Int, pad: Boolean): List<Int> {
        var accumulator = 0
        var bits = 0
        val result = mutableListOf<Int>()
        val maxValue = (1 shl to) - 1
        data.forEach { value ->
            require(value >= 0 && (value ushr from) == 0) { "Bech32 数据超出位宽" }
            accumulator = (accumulator shl from) or value
            bits += from
            while (bits >= to) {
                bits -= to
                result += (accumulator ushr bits) and maxValue
            }
        }
        if (pad) {
            if (bits > 0) result += (accumulator shl (to - bits)) and maxValue
        } else {
            require(bits < from) { "Bech32 填充非法" }
            require((accumulator shl (to - bits)) and maxValue == 0) { "Bech32 填充非零" }
        }
        return result
    }
}
