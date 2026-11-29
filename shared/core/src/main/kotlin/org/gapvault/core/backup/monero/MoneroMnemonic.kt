package org.gapvault.core.backup.monero

import java.util.zip.CRC32

/**
 * Monero 官方 25 词助记词与 spend key 的双向转换。
 *
 * 算法对齐 monero-project/monero `src/mnemonics/electrum-words.cpp`：
 * 每 4 字节（小端）→ 3 词（模 1626 组合），第 25 词为校验词，
 * 取前 24 词的 3 字符前缀拼接 CRC-32 对 24 取模后对应的前缀词。
 * 校验词可能重复出现，属正常现象。
 */
object MoneroMnemonic {

    private const val WORD_LIST_LENGTH = 1626
    private const val PREFIX_LENGTH = 3
    private const val WORDS_PER_CHUNK = 3
    private const val FULL_SEED_WORDS = 24

    private val wordIndex: Map<String, Int> =
        MONERO_ENGLISH_WORDLIST.withIndex().associate { it.value to it.index }

    private val prefixIndex: Map<String, Int> =
        MONERO_ENGLISH_WORDLIST.withIndex().associate { it.value.take(PREFIX_LENGTH) to it.index }

    /** spend key（32 字节）→ 25 词官方助记词。 */
    fun encode(spendKey: ByteArray): List<String> {
        require(spendKey.size == 32) { "Monero spend key 必须为 32 字节" }
        val words = ArrayList<String>(FULL_SEED_WORDS)
        var offset = 0
        while (offset < spendKey.size) {
            // Long 算术：最高字节 shl 24 会溢出 Int 符号位
            var value = 0L
            for (index in 0 until 4) {
                value = value or ((spendKey[offset + index].toLong() and 0xff) shl (8 * index))
            }
            val w1 = value % WORD_LIST_LENGTH
            val w2 = ((value / WORD_LIST_LENGTH) + w1) % WORD_LIST_LENGTH
            val w3 = ((value / WORD_LIST_LENGTH / WORD_LIST_LENGTH) + w2) % WORD_LIST_LENGTH
            words += MONERO_ENGLISH_WORDLIST[w1.toInt()]
            words += MONERO_ENGLISH_WORDLIST[w2.toInt()]
            words += MONERO_ENGLISH_WORDLIST[w3.toInt()]
            offset += 4
        }
        words += checksumWord(words)
        return words
    }

    /**
     * 官方 25 词助记词 → spend key（32 字节）。
     *
     * 词匹配先取精确词，未命中时按官方 trim 语义接受 3 字符前缀；
     * 第 25 词为校验词，不匹配拒绝；其他词数一律拒绝。
     */
    fun decode(words: List<String>): ByteArray {
        val normalized = words.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        require(normalized.size == FULL_SEED_WORDS + 1) {
            "Monero 官方助记词必须为 25 词"
        }
        val body = normalized.take(FULL_SEED_WORDS)
        val expected = checksumWord(body)
        require(normalized[FULL_SEED_WORDS] == expected) {
            "Monero 校验词不匹配"
        }
        val out = ByteArray(32)
        body.chunked(WORDS_PER_CHUNK).forEachIndexed { chunkIndex, chunk ->
            require(chunk.size == WORDS_PER_CHUNK) { "Monero 助记词分组非法" }
            val w1 = indexOf(chunk[0])
            val w2 = indexOf(chunk[1])
            val w3 = indexOf(chunk[2])
            // Long 算术：1626^3 组合值超出 Int 范围，乘法须在 Long 域进行
            val value = w1.toLong() +
                WORD_LIST_LENGTH.toLong() * ((WORD_LIST_LENGTH - w1 + w2) % WORD_LIST_LENGTH) +
                WORD_LIST_LENGTH.toLong() * WORD_LIST_LENGTH * ((WORD_LIST_LENGTH - w2 + w3) % WORD_LIST_LENGTH)
            require(value % WORD_LIST_LENGTH == w1.toLong()) { "Monero 助记词组合非法" }
            val chunk32 = (value and 0xffffffffL).toInt()
            for (index in 0 until 4) {
                out[chunkIndex * 4 + index] = ((chunk32 shr (8 * index)) and 0xff).toByte()
            }
        }
        return out
    }

    /** 宽容解析输入：接受完整词或官方 3 字符前缀。 */
    private fun indexOf(word: String): Int =
        wordIndex[word] ?: prefixIndex[word.take(PREFIX_LENGTH)]
        ?: throw IllegalArgumentException("Monero 词不在词表: $word")

    /** 校验词：前 24 词的 3 字符前缀拼接 CRC-32 对 24 取模，从这 24 个词中选取（允许重复）。 */
    private fun checksumWord(body: List<String>): String {
        val crc = CRC32()
        body.forEach { word ->
            val prefix = word.take(PREFIX_LENGTH).toByteArray(Charsets.UTF_8)
            crc.update(prefix)
        }
        // CRC32.getValue() 已是无符号语义的 Long，直接取模避免 Int 溢出变负
        return body[(crc.value % FULL_SEED_WORDS).toInt()]
    }
}
