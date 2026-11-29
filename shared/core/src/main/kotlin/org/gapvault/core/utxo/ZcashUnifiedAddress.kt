package org.gapvault.core.utxo

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Bech32

/**
 * Zcash 统一地址（ZIP-316）与 Sapling 地址解析。
 *
 * 只做地址结构与接收者提取：F4Jumble 双射、Bech32m 校验、TLV 接收者表。
 * 屏蔽交易（Sapling / Orchard 证明）不在本模块范围，需要 librustzcash 级别的证明库。
 */
object ZcashUnifiedAddress {

    enum class Network(val uaHrp: String, val saplingHrp: String) {
        MAIN("u", "zs"),
        TEST("utest", "ztestsapling"),
        REGTEST("uregtest", "zregtestsapling");

        companion object {
            fun ofHrp(hrp: String): Network? = entries.firstOrNull {
                it.uaHrp == hrp || it.saplingHrp == hrp
            }
        }
    }

    sealed interface Receiver {
        /** 透明 P2PKH 接收者（20 字节 hash160）。 */
        data class P2pkh(val hash160: ByteArray) : Receiver

        /** 透明 P2SH 接收者（20 字节 hash160）。 */
        data class P2sh(val hash160: ByteArray) : Receiver

        /** Sapling 接收者：11 字节 diversifier + 32 字节 pk_d。 */
        data class Sapling(val raw: ByteArray) : Receiver

        /** Orchard 接收者：11 字节 diversifier + 32 字节 pk_d。 */
        data class Orchard(val raw: ByteArray) : Receiver
    }

    data class Unified(
        val network: Network,
        val receivers: List<Receiver>
    ) {
        val transparentP2pkh: ByteArray?
            get() = receivers.filterIsInstance<Receiver.P2pkh>().firstOrNull()?.hash160

        val hasShieldedReceiver: Boolean
            get() = receivers.any { it is Receiver.Sapling || it is Receiver.Orchard }
    }

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32M_CONST = 0x2bc830a3
    private val INDEX = IntArray(128) { -1 }.also { table ->
        CHARSET.forEachIndexed { index, char -> table[char.code] = index }
    }

    /** 解析统一地址；结构与校验失败返回 null。 */
    fun decode(text: String): Unified? {
        val address = text.trim()
        if (address.isEmpty() || address.lowercase() != address) return null
        val separator = address.lastIndexOf('1')
        if (separator <= 0) return null
        val hrp = address.substring(0, separator)
        val network = Network.ofHrp(hrp)?.takeIf { it.uaHrp == hrp } ?: return null
        val payload = decodeBech32m(address, hrp) ?: return null
        if (payload.size < 38) return null

        val unjumbled = f4JumbleInverse(payload)
        // 末尾 16 字节是 HRP 填充，必须与地址 HRP 一致。
        val padding = paddedHrp(hrp)
        if (unjumbled.size < padding.size) return null
        val body = unjumbled.copyOfRange(0, unjumbled.size - padding.size)
        if (!unjumbled.copyOfRange(unjumbled.size - padding.size, unjumbled.size)
                .contentEquals(padding)
        ) {
            return null
        }

        val receivers = parseReceivers(body) ?: return null
        val kinds = receivers.map { it::class }
        if (kinds.size != kinds.toSet().size) return null
        if (receivers.any { it is Receiver.P2pkh } && receivers.any { it is Receiver.P2sh }) return null
        if (!receivers.any { it is Receiver.Sapling || it is Receiver.Orchard }) return null
        return Unified(network, receivers)
    }

    /** 是否为合法 Sapling 屏蔽地址（43 字节载荷）。 */
    fun isSaplingAddress(text: String): Boolean = runCatching {
        val decoded = Bech32.decode(text.trim())
        Network.ofHrp(decoded.hrp)?.saplingHrp == decoded.hrp &&
            decoded.variant == Bech32.Variant.BECH32 &&
            decoded.data.size == 43
    }.getOrDefault(false)

    /** 由接收者编码统一地址；主要用于测试与地址自检。 */
    fun encode(network: Network, receivers: List<Receiver>): String {
        require(receivers.isNotEmpty()) { "统一地址至少需要一个接收者" }
        val body = receivers.fold(ByteArray(0)) { acc, receiver -> acc + encodeReceiver(receiver) } +
            paddedHrp(network.uaHrp)
        return encodeBech32m(network.uaHrp, f4Jumble(body))
    }

    /** 透明接收者对应的 t1 地址；无透明接收者返回 null。 */
    fun transparentAddress(unified: Unified): String? =
        unified.transparentP2pkh?.let { t1Address(it) }

    fun t1Address(hash160: ByteArray): String {
        require(hash160.size == 20) { "P2PKH hash160 必须为 20 字节" }
        return Base58.encodeCheck(byteArrayOf(0x1C, 0xB8.toByte()) + hash160)
    }

    private fun parseReceivers(body: ByteArray): List<Receiver>? {
        val result = mutableListOf<Receiver>()
        var offset = 0
        while (offset < body.size) {
            val (typecode, nextType) = readCompactSize(body, offset) ?: return null
            offset = nextType
            val (length, nextLength) = readCompactSize(body, offset) ?: return null
            offset = nextLength
            if (length < 0 || offset + length > body.size) return null
            val size = length.toInt()
            val content = body.copyOfRange(offset, offset + size)
            offset += size
            when (typecode) {
                0x00L -> {
                    if (size != 20) return null
                    result += Receiver.P2pkh(content)
                }
                0x01L -> {
                    if (size != 20) return null
                    result += Receiver.P2sh(content)
                }
                0x02L -> {
                    if (size != 43) return null
                    result += Receiver.Sapling(content)
                }
                0x03L -> {
                    if (size != 43) return null
                    result += Receiver.Orchard(content)
                }
                in 0xC0L..0xDFL -> Unit // 非 MUST-understand 元数据，忽略
                // 到期元数据与未知 MUST-understand 类型：无法安全解释，整址拒绝。
                else -> return null
            }
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private fun encodeReceiver(receiver: Receiver): ByteArray = when (receiver) {
        is Receiver.P2pkh -> {
            require(receiver.hash160.size == 20)
            compactSize(0x00) + compactSize(20) + receiver.hash160
        }
        is Receiver.P2sh -> {
            require(receiver.hash160.size == 20)
            compactSize(0x01) + compactSize(20) + receiver.hash160
        }
        is Receiver.Sapling -> {
            require(receiver.raw.size == 43)
            compactSize(0x02) + compactSize(43) + receiver.raw
        }
        is Receiver.Orchard -> {
            require(receiver.raw.size == 43)
            compactSize(0x03) + compactSize(43) + receiver.raw
        }
    }

    private fun compactSize(value: Int): ByteArray = when {
        value < 0xfd -> byteArrayOf(value.toByte())
        value <= 0xffff -> byteArrayOf(0xfd.toByte(), (value and 0xff).toByte(), ((value shr 8) and 0xff).toByte())
        else -> byteArrayOf(
            0xfe.toByte(), (value and 0xff).toByte(), ((value shr 8) and 0xff).toByte(),
            ((value shr 16) and 0xff).toByte(), ((value shr 24) and 0xff).toByte()
        )
    }

    private fun readCompactSize(data: ByteArray, offset: Int): Pair<Long, Int>? {
        if (offset >= data.size) return null
        val first = data[offset].toInt() and 0xff
        return when {
            first < 0xfd -> first.toLong() to offset + 1
            first == 0xfd -> {
                if (offset + 3 > data.size) return null
                val value = (data[offset + 1].toLong() and 0xff) or
                    ((data[offset + 2].toLong() and 0xff) shl 8)
                value to offset + 3
            }
            first == 0xfe -> {
                if (offset + 5 > data.size) return null
                var value = 0L
                for (index in 0 until 4) {
                    value = value or ((data[offset + 1 + index].toLong() and 0xff) shl (8 * index))
                }
                value to offset + 5
            }
            else -> {
                if (offset + 9 > data.size) return null
                var value = 0L
                for (index in 0 until 8) {
                    value = value or ((data[offset + 1 + index].toLong() and 0xff) shl (8 * index))
                }
                value to offset + 9
            }
        }
    }

    private fun paddedHrp(hrp: String): ByteArray {
        val raw = hrp.toByteArray(Charsets.US_ASCII)
        require(raw.size <= 16) { "HRP 超过 16 字节" }
        return raw + ByteArray(16 - raw.size)
    }

    /** F4Jumble（ZIP-316）：4 轮 Feistel，BLAKE2b 双射。 */
    internal fun f4Jumble(message: ByteArray): ByteArray {
        val length = message.size
        require(length in 38..4_194_368) { "F4Jumble 输入长度非法" }
        val leftLen = minOf(64, length / 2)
        val rightLen = length - leftLen
        var a = message.copyOfRange(0, leftLen)
        var b = message.copyOfRange(leftLen, length)
        var x = xor(b, g(0, a, rightLen))
        var y = xor(a, h(0, x, leftLen))
        val d = xor(x, g(1, y, rightLen))
        val c = xor(y, h(1, d, leftLen))
        return c + d
    }

    internal fun f4JumbleInverse(jumbled: ByteArray): ByteArray {
        val length = jumbled.size
        require(length in 38..4_194_368) { "F4Jumble 输入长度非法" }
        val leftLen = minOf(64, length / 2)
        val rightLen = length - leftLen
        val c = jumbled.copyOfRange(0, leftLen)
        val d = jumbled.copyOfRange(leftLen, length)
        val y = xor(c, h(1, d, leftLen))
        val x = xor(d, g(1, y, rightLen))
        val a = xor(y, h(0, x, leftLen))
        val b = xor(x, g(0, a, rightLen))
        return a + b
    }

    private fun h(index: Int, input: ByteArray, outLen: Int): ByteArray {
        val personalization = "UA_F4Jumble_H".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(index.toByte(), 0, 0)
        val digest = Blake2bDigest(null, outLen, null, personalization)
        digest.update(input, 0, input.size)
        return ByteArray(outLen).also { digest.doFinal(it, 0) }
    }

    private fun g(index: Int, input: ByteArray, outLen: Int): ByteArray {
        val out = ByteArray(outLen)
        var offset = 0
        var block = 0
        while (offset < outLen) {
            val personalization = "UA_F4Jumble_G".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(
                    index.toByte(),
                    (block and 0xff).toByte(),
                    ((block shr 8) and 0xff).toByte()
                )
            val digest = Blake2bDigest(null, 64, null, personalization)
            digest.update(input, 0, input.size)
            val chunk = ByteArray(64).also { digest.doFinal(it, 0) }
            val take = minOf(64, outLen - offset)
            chunk.copyInto(out, offset, 0, take)
            offset += take
            block += 1
        }
        return out
    }

    private fun xor(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size == b.size) { "异或长度不一致" }
        return ByteArray(a.size) { (a[it].toInt() xor b[it].toInt()).toByte() }
    }

    private fun decodeBech32m(text: String, expectedHrp: String): ByteArray? {
        val separator = text.lastIndexOf('1')
        if (separator <= 0 || separator + 7 > text.length) return null
        val hrp = text.substring(0, separator)
        if (hrp != expectedHrp) return null
        val words = ArrayList<Int>(text.length - separator - 1)
        for (index in separator + 1 until text.length) {
            val char = text[index]
            val digit = if (char.code < INDEX.size) INDEX[char.code] else -1
            if (digit < 0) return null
            words += digit
        }
        if (words.size < 6) return null
        if (polymod(hrp, words) != BECH32M_CONST.toLong()) return null
        return wordsToBytes(words.dropLast(6))
    }

    private fun encodeBech32m(hrp: String, data: ByteArray): String {
        val words = bytesToWords(data)
        val checksum = createChecksum(hrp, words)
        return buildString {
            append(hrp)
            append('1')
            (words + checksum).forEach { append(CHARSET[it]) }
        }
    }

    private fun polymod(hrp: String, words: List<Int>): Long {
        val generators = longArrayOf(
            0x3b6a57b2L, 0x26508e6dL, 0x1ea119faL, 0x3d4233ddL, 0x2a1462b3L
        )
        var chk = 1L
        fun step(value: Int) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor value.toLong()
            for (index in 0 until 5) {
                if ((top ushr index) and 1 == 1L) chk = chk xor generators[index]
            }
        }
        hrp.forEach { step(it.code ushr 5) }
        step(0)
        hrp.forEach { step(it.code and 31) }
        words.forEach { step(it) }
        return chk
    }

    private fun createChecksum(hrp: String, words: List<Int>): List<Int> {
        val values = ArrayList<Int>(words.size + 6)
        values += words
        values += List(6) { 0 }
        val mod = polymod(hrp, values) xor BECH32M_CONST.toLong()
        return List(6) { index -> ((mod ushr (5 * (5 - index))) and 31L).toInt() }
    }

    private fun bytesToWords(data: ByteArray): List<Int> {
        val out = ArrayList<Int>(data.size * 8 / 5 + 1)
        var accumulator = 0
        var bits = 0
        data.forEach { byte ->
            accumulator = (accumulator shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out += (accumulator ushr (bits - 5)) and 31
                bits -= 5
            }
        }
        if (bits > 0) out += (accumulator shl (5 - bits)) and 31
        return out
    }

    private fun wordsToBytes(words: List<Int>): ByteArray? {
        val out = ArrayList<Byte>(words.size * 5 / 8)
        var accumulator = 0
        var bits = 0
        words.forEach { word ->
            accumulator = (accumulator shl 5) or word
            bits += 5
            if (bits >= 8) {
                out += ((accumulator ushr (bits - 8)) and 0xff).toByte()
                bits -= 8
            }
        }
        // Bech32m 要求按 5 位对齐无填充；剩余位必须全 0 且不足一个字节。
        if (bits >= 5 || (accumulator and ((1 shl bits) - 1)) != 0) return null
        return out.toByteArray()
    }
}
