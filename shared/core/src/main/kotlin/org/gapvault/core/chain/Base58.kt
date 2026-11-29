package org.gapvault.core.chain

import java.math.BigInteger

/** Bitcoin 字母表 Base58 与 Base58Check。 */
object Base58 {

    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val INDEX = IntArray(128) { -1 }.also { table ->
        ALPHABET.forEachIndexed { index, char -> table[char.code] = index }
    }
    private val BASE = BigInteger.valueOf(58)

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        var value = BigInteger(1, data)
        val builder = StringBuilder()
        while (value.signum() > 0) {
            val division = value.divideAndRemainder(BASE)
            builder.append(ALPHABET[division[1].toInt()])
            value = division[0]
        }
        data.takeWhile { it == 0.toByte() }.forEach { _ -> builder.append('1') }
        return builder.reverse().toString()
    }

    fun decode(text: String): ByteArray {
        val value = text.trim()
        require(value.isNotEmpty()) { "Base58 内容为空" }
        var number = BigInteger.ZERO
        value.forEach { char ->
            val digit = if (char.code < INDEX.size) INDEX[char.code] else -1
            require(digit >= 0) { "Base58 字符非法" }
            number = number.multiply(BASE).add(BigInteger.valueOf(digit.toLong()))
        }
        val body = number.toByteArray().let { bytes ->
            if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
        }
        val leading = value.takeWhile { it == '1' }.length
        return ByteArray(leading) + body
    }

    fun encodeCheck(payload: ByteArray): String {
        val checksum = Hashes.doubleSha256(payload).copyOfRange(0, 4)
        return encode(payload + checksum)
    }

    /** Ripple Base58Check；使用 Ripple 字母表，地址以 r 开头。 */
    fun encodeRippleCheck(payload: ByteArray): String {
        val alphabet = "rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz"
        val checksum = Hashes.doubleSha256(payload).copyOfRange(0, 4)
        val bytes = payload + checksum
        var value = BigInteger(1, bytes)
        val builder = StringBuilder()
        while (value.signum() > 0) {
            val division = value.divideAndRemainder(BASE)
            builder.append(alphabet[division[1].toInt()])
            value = division[0]
        }
        bytes.takeWhile { it == 0.toByte() }.forEach { _ -> builder.append(alphabet[0]) }
        return builder.reverse().toString()
    }

    /** 解码 Ripple Base58Check 地址，返回不含校验和的载荷。 */
    fun decodeRippleCheck(text: String): ByteArray {
        val alphabet = "rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz"
        var value = BigInteger.ZERO
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "Base58 文本为空" }
        trimmed.forEach { char ->
            val index = alphabet.indexOf(char)
            require(index >= 0) { "Ripple Base58 字符非法" }
            value = value.multiply(BASE).add(BigInteger.valueOf(index.toLong()))
        }
        val bytes = value.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        val leading = trimmed.takeWhile { it == alphabet[0] }.length
        val decoded = ByteArray(leading) + bytes
        require(decoded.size > 4) { "Base58Check 长度不足" }
        val payload = decoded.copyOfRange(0, decoded.size - 4)
        val checksum = decoded.copyOfRange(decoded.size - 4, decoded.size)
        require(Hashes.doubleSha256(payload).copyOfRange(0, 4).contentEquals(checksum)) {
            "Base58Check 校验和错误"
        }
        return payload
    }

    fun decodeCheck(text: String): ByteArray {
        val bytes = decode(text)
        require(bytes.size > 4) { "Base58Check 长度不足" }
        val payload = bytes.copyOfRange(0, bytes.size - 4)
        val checksum = bytes.copyOfRange(bytes.size - 4, bytes.size)
        require(Hashes.doubleSha256(payload).copyOfRange(0, 4).contentEquals(checksum)) {
            "Base58Check 校验和错误"
        }
        return payload
    }
}
