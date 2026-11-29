/*
 * BIP-0039: Mnemonic code for generating deterministic keys，英文词表部分。
 *
 * 单词表与算法参照 trezor/python-mnemonic（MIT 许可）：
 * https://github.com/trezor/python-mnemonic
 * Copyright (c) 2013-2016 Pavol Rusnak
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.gapvault.core.backup.bip39

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * BIP-0039 英文助记词与熵互转。
 *
 * 只处理英文词表，不做 passphrase 派生。中间熵与摘要缓冲区用后清零，
 * 调用方持有的返回值由调用方负责清零。
 */
object Bip39 {

    private val random = SecureRandom()

    private val supportedEntropySizes = setOf(16, 20, 24, 28, 32)
    private val supportedWordCounts = setOf(12, 15, 18, 21, 24)

    /** 生成指定词数助记词所需的随机熵：12/15/18/21/24 词对应 16/20/24/28/32 字节。 */
    /**
     * 骰子熵：把 1-6 的骰子序列转成 base-6 大数，再与等长系统随机数 XOR。
     *
     * XOR 混合保证即使骰子序列有偏差，最终熵仍均匀分布；用户输入只是"贡献"而非唯一来源。
     * [rolls] 每个字符必须是 '1'..'6'。
     */
    fun diceEntropy(wordCount: Int, rolls: String, random: java.security.SecureRandom): ByteArray {
        require(wordCount == 12 || wordCount == 24) { "仅支持 12 或 24 个单词" }
        val needBits = if (wordCount == 12) 128 else 256
        val needRolls = kotlin.math.ceil(needBits / (kotlin.math.log2(6.0))).toInt()
        val cleaned = rolls.filter { it in '1'..'6' }
        require(cleaned.length >= needRolls) { "骰子次数不足：至少 $needRolls 次" }
        // base-6 转大数
        val six = java.math.BigInteger.valueOf(6)
        var acc = java.math.BigInteger.ZERO
        cleaned.take(needRolls).forEach { acc = acc.multiply(six).add(java.math.BigInteger.valueOf((it - '1').toLong())) }
        val entropy = ByteArray(needBits / 8)
        val mixed = ByteArray(entropy.size)
        random.nextBytes(mixed)
        val raw = acc.toByteArray()
        // 把大数右对齐拷贝到 entropy
        val src = if (raw.size > entropy.size) raw.copyOfRange(raw.size - entropy.size, raw.size) else raw
        System.arraycopy(src, 0, entropy, entropy.size - src.size, src.size)
        for (i in entropy.indices) entropy[i] = (entropy[i].toInt() xor mixed[i].toInt()).toByte()
        mixed.fill(0)
        return entropy
    }

    fun generateEntropy(wordCount: Int): ByteArray {
        val byteCount = when (wordCount) {
            12 -> 16
            15 -> 20
            18 -> 24
            21 -> 28
            24 -> 32
            else -> throw IllegalArgumentException("仅支持 12、15、18、21、24 个单词")
        }
        return ByteArray(byteCount).also { random.nextBytes(it) }
    }

    /** 将 16/20/24/28/32 字节熵转换为英文助记词。 */
    fun entropyToMnemonic(entropy: ByteArray): List<String> {
        if (entropy.size !in supportedEntropySizes) {
            throw IllegalArgumentException("BIP39 熵必须为 16、20、24、28 或 32 字节")
        }
        val entropyBits = entropy.size * 8
        val checksumBits = entropyBits / 32
        val totalBits = entropyBits + checksumBits
        val wordCount = totalBits / 11
        val hash = sha256(entropy)
        val words = ArrayList<String>(wordCount)
        var bitPosition = 0
        try {
            repeat(wordCount) {
                var index = 0
                repeat(11) {
                    val bit = if (bitPosition < entropyBits) {
                        (entropy[bitPosition / 8].toInt() ushr (7 - bitPosition % 8)) and 1
                    } else {
                        (hash[0].toInt() ushr (7 - (bitPosition - entropyBits))) and 1
                    }
                    index = (index shl 1) or bit
                    bitPosition++
                }
                words += Bip39Wordlist.wordAt(index)
            }
        } finally {
            hash.fill(0)
        }
        return words
    }

    /** 校验长度、单词与校验和后还原熵。 */
    fun mnemonicToEntropy(words: List<String>): ByteArray {
        if (words.size !in supportedWordCounts) {
            throw IllegalArgumentException("BIP39 助记词数量必须为 12、15、18、21 或 24")
        }
        val indices = IntArray(words.size)
        for (i in words.indices) {
            indices[i] = Bip39Wordlist.indexOf(words[i])
                ?: throw IllegalArgumentException("BIP39 助记词包含非法单词")
        }

        val totalBits = words.size * 11
        val checksumBits = totalBits / 33
        val entropyBits = totalBits - checksumBits
        val entropy = ByteArray(entropyBits / 8)
        var providedChecksum = 0
        var bitPosition = 0
        for (index in indices) {
            for (shift in 10 downTo 0) {
                val bit = (index ushr shift) and 1
                if (bitPosition < entropyBits) {
                    if (bit == 1) {
                        val byteIndex = bitPosition / 8
                        entropy[byteIndex] =
                            (entropy[byteIndex].toInt() or (1 shl (7 - bitPosition % 8))).toByte()
                    }
                } else {
                    providedChecksum = (providedChecksum shl 1) or bit
                }
                bitPosition++
            }
        }

        val hash = sha256(entropy)
        val expectedChecksum = (hash[0].toInt() and 0xFF) ushr (8 - checksumBits)
        hash.fill(0)
        if (providedChecksum != expectedChecksum) {
            entropy.fill(0)
            throw IllegalArgumentException("BIP39 校验和非法")
        }
        return entropy
    }

    /** 校验英文助记词；不抛异常。 */
    fun validate(words: List<String>): Boolean = try {
        mnemonicToEntropy(words).fill(0)
        true
    } catch (_: IllegalArgumentException) {
        false
    }

    private fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)
}
