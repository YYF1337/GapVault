package org.gapvault.core.util

import java.io.ByteArrayOutputStream

/**
 * 标准 Base64 编解码。
 *
 * 不依赖 `java.util.Base64`，保证 minSdk 24 可用。
 */
internal object Base64Codec {

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val REVERSE = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { index, char -> this[char.code] = index }
    }

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var index = 0
        while (index + 2 < bytes.size) {
            val chunk = ((bytes[index].toInt() and 0xff) shl 16) or
                ((bytes[index + 1].toInt() and 0xff) shl 8) or
                (bytes[index + 2].toInt() and 0xff)
            out.append(ALPHABET[chunk ushr 18 and 0x3f])
            out.append(ALPHABET[chunk ushr 12 and 0x3f])
            out.append(ALPHABET[chunk ushr 6 and 0x3f])
            out.append(ALPHABET[chunk and 0x3f])
            index += 3
        }
        when (bytes.size - index) {
            1 -> {
                val chunk = (bytes[index].toInt() and 0xff) shl 16
                out.append(ALPHABET[chunk ushr 18 and 0x3f])
                out.append(ALPHABET[chunk ushr 12 and 0x3f])
                out.append("==")
            }
            2 -> {
                val chunk = ((bytes[index].toInt() and 0xff) shl 16) or
                    ((bytes[index + 1].toInt() and 0xff) shl 8)
                out.append(ALPHABET[chunk ushr 18 and 0x3f])
                out.append(ALPHABET[chunk ushr 12 and 0x3f])
                out.append(ALPHABET[chunk ushr 6 and 0x3f])
                out.append('=')
            }
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray {
        val input = text.filterNot { it.isWhitespace() }
        require(input.length % 4 == 0) { "Base64 长度非法" }
        val out = ByteArrayOutputStream(input.length / 4 * 3)
        var index = 0
        while (index < input.length) {
            val first = charValue(input[index])
            val second = charValue(input[index + 1])
            val padSecond = input[index + 2] == '='
            val padThird = input[index + 3] == '='
            require(!padSecond || padThird) { "Base64 填充非法" }
            require(!padSecond || index + 4 == input.length) { "Base64 填充位置非法" }
            val third = if (padSecond) 0 else charValue(input[index + 2])
            val fourth = if (padThird) 0 else charValue(input[index + 3])
            val chunk = (first shl 18) or (second shl 12) or (third shl 6) or fourth
            out.write(chunk ushr 16 and 0xff)
            if (!padSecond) out.write(chunk ushr 8 and 0xff)
            if (!padThird) out.write(chunk and 0xff)
            index += 4
        }
        return out.toByteArray()
    }

    private fun charValue(char: Char): Int {
        val value = if (char.code < 128) REVERSE[char.code] else -1
        require(value >= 0) { "Base64 字符非法" }
        return value
    }
}
