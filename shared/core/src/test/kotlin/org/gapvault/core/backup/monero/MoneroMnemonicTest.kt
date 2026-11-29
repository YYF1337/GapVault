package org.gapvault.core.backup.monero

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Monero 25 词助记词双向转换测试；向量取自官方 simplewallet 语义的公开实现。 */
class MoneroMnemonicTest {

    /** 向量 1：moneroexamples/spendkey（simplewallet 官方语义）。 */
    private val sk1 = "6ee02ef8647856f4080882a1ec4fabee19ec047ca24d3abb13c0ce589a46f702"
    private val mn1 = ("vinegar talent sorry hybrid ultimate template nimbly jukebox axes inactive veered "
        + "toenail pride plotting chrome victim agnostic science bailed paddles wounded peaches king laptop king")

    /** 向量 2：monero-python 当前实现（monero-ecosystem 官方互通库）。 */
    private val sk2 = "0b7a7bac8a5b6de2f483d703ef82b1bb3e37dd834006d02140a6a762b9142d00"
    private val mn2 = ("hover upon nouns echo assorted wagtail oxygen adapt agreed outbreak ponies ignore "
        + "almost sphere gadget jaws abducts buying alpine athlete junk yields bifocals biggest abducts")

    @Test
    fun `encode matches official vectors`() {
        assertEquals(mn1, MoneroMnemonic.encode(hex(sk1)).joinToString(" "))
        assertEquals(mn2, MoneroMnemonic.encode(hex(sk2)).joinToString(" "))
    }

    @Test
    fun `decode restores spend key`() {
        assertTrue(MoneroMnemonic.decode(mn1.split(' ')).contentEquals(hex(sk1)))
        assertTrue(MoneroMnemonic.decode(mn2.split(' ')).contentEquals(hex(sk2)))
    }

    @Test
    fun `roundtrip on arbitrary keys`() {
        for (seed in 1..8) {
            val key = ByteArray(32) { ((it * 31 + seed * 7 + 3) and 0xff).toByte() }
            val words = MoneroMnemonic.encode(key)
            assertEquals(25, words.size)
            assertTrue(MoneroMnemonic.decode(words).contentEquals(key), "roundtrip seed=$seed")
        }
    }

    @Test
    fun `decode accepts prefix tolerant words`() {
        // 官方 trim 语义：前 3 字符前缀唯一确定词
        val words = MoneroMnemonic.encode(hex(sk1)).toMutableList()
        words[0] = words[0].take(3) + "xx"
        assertTrue(MoneroMnemonic.decode(words).contentEquals(hex(sk1)))
    }

    @Test
    fun `decode rejects wrong checksum word`() {
        val words = MoneroMnemonic.encode(hex(sk1)).toMutableList()
        val original = words[24]
        words[24] = if (original == "vinegar") "abducts" else "vinegar"
        val error = assertThrows(IllegalArgumentException::class.java) {
            MoneroMnemonic.decode(words)
        }
        assertEquals("Monero 校验词不匹配", error.message)
    }

    @Test
    fun `decode rejects 24 words`() {
        val words = MoneroMnemonic.encode(hex(sk1)).dropLast(1)
        val error = assertThrows(IllegalArgumentException::class.java) {
            MoneroMnemonic.decode(words)
        }
        assertEquals("Monero 官方助记词必须为 25 词", error.message)
    }

    private fun hex(text: String): ByteArray =
        text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
