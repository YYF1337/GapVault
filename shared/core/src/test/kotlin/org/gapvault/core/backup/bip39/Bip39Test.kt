package org.gapvault.core.backup.bip39

import org.bitcoindevkit.Mnemonic
import org.gapvault.core.backup.slip39.GroupSpec
import org.gapvault.core.backup.slip39.Slip39
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.vault.SeedMaterial
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Bip39Test {

    @Test
    fun `官方英文向量全部通过`() {
        assertEquals(24, Bip39OfficialVectors.all.size)
        for (vector in Bip39OfficialVectors.all) {
            val expectedEntropy = hexToBytes(vector.entropyHex)
            val words = Bip39.entropyToMnemonic(expectedEntropy)
            assertEquals(vector.mnemonic.split(' '), words, vector.mnemonic)
            assertTrue(Bip39.validate(words))

            val recovered = Bip39.mnemonicToEntropy(words)
            assertContentEquals(expectedEntropy, recovered, vector.mnemonic)
            expectedEntropy.fill(0)
            recovered.fill(0)
        }
    }

    @Test
    fun `全零熵与 12 18 24 词生成往返`() {
        val allZero16 = ByteArray(16)
        assertEquals(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            Bip39.entropyToMnemonic(allZero16).joinToString(" "),
        )

        val allZero32 = ByteArray(32)
        val words24 = Bip39.entropyToMnemonic(allZero32)
        assertEquals(24, words24.size)
        assertEquals("art", words24.last())
        assertContentEquals(allZero32, Bip39.mnemonicToEntropy(words24))

        for (wordCount in listOf(12, 15, 18, 21, 24)) {
            val entropy = Bip39.generateEntropy(wordCount)
            assertEquals(wordCount / 3 * 4, entropy.size)
            val words = Bip39.entropyToMnemonic(entropy)
            assertEquals(wordCount, words.size)
            assertTrue(Bip39.validate(words))
            val phrase = words.joinToString(" ")
            Mnemonic.fromString(phrase).use { assertEquals(phrase, it.toString()) }
            val recovered = Bip39.mnemonicToEntropy(words)
            assertContentEquals(entropy, recovered)
            entropy.fill(0)
            recovered.fill(0)
        }
        allZero16.fill(0)
        allZero32.fill(0)
    }

    @Test
    fun `校验和错误 非法单词与非法长度被拒绝`() {
        val words = listOf(
            "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "abandon", "abandon", "about",
        )
        assertTrue(Bip39.validate(words))

        val badChecksum = words.dropLast(1) + "abandon"
        assertFalse(Bip39.validate(badChecksum))
        assertFailsWith<IllegalArgumentException> { Bip39.mnemonicToEntropy(badChecksum) }

        val badWord = words.toMutableList().also { it[5] = "notaword" }
        assertFalse(Bip39.validate(badWord))
        assertFailsWith<IllegalArgumentException> { Bip39.mnemonicToEntropy(badWord) }

        assertFailsWith<IllegalArgumentException> { Bip39.mnemonicToEntropy(words.take(11)) }
        assertFailsWith<IllegalArgumentException> { Bip39.mnemonicToEntropy(words + "about") }
        assertFailsWith<IllegalArgumentException> { Bip39.entropyToMnemonic(ByteArray(15)) }
        assertFailsWith<IllegalArgumentException> { Bip39.entropyToMnemonic(ByteArray(17)) }
        assertFailsWith<IllegalArgumentException> { Bip39.generateEntropy(13) }
    }

    @Test
    fun `生成助记词可被 BDK 接受并派生相同账户公钥`() {
        val entropy = ByteArray(16)
        val words = Bip39.entropyToMnemonic(entropy)
        val phrase = words.joinToString(" ")
        assertEquals(
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
            phrase,
        )

        Mnemonic.fromString(phrase).use { mnemonic ->
            assertEquals(phrase, mnemonic.toString())
        }

        SeedMaterial.fromWords(words).use { generated ->
            SeedMaterial.fromText(phrase).use { canonical ->
                assertEquals("73c5da0a", generated.fingerprint(BtcNetwork.MAINNET))
                assertEquals(
                    canonical.fingerprint(BtcNetwork.MAINNET),
                    generated.fingerprint(BtcNetwork.MAINNET),
                )
                val path = "m/84'/0'/0'"
                assertEquals(
                    canonical.publicExpression(BtcNetwork.MAINNET, path),
                    generated.publicExpression(BtcNetwork.MAINNET, path),
                )
            }
        }
        entropy.fill(0)
    }

    @Test
    fun `24 词助记词经 SLIP-39 分片后可还原原词`() {
        val vector = Bip39OfficialVectors.all.first { it.entropyHex.length == 64 }
        val originalWords = vector.mnemonic.split(' ')
        val entropy = Bip39.mnemonicToEntropy(originalWords)
        assertEquals(32, entropy.size)

        val shares = Slip39.generate(1, listOf(GroupSpec(2, 3)), entropy)
        assertEquals(3, shares.size)
        shares.forEach { assertTrue(Slip39.validate(it)) }

        val recovered = Slip39.combine(shares.take(2))
        assertContentEquals(entropy, recovered)
        assertEquals(originalWords, Bip39.entropyToMnemonic(recovered))

        entropy.fill(0)
        recovered.fill(0)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}

    @Test
    fun `骰子熵与系统熵混合后生成合法助记词`() {
        val random = java.security.SecureRandom()
        val entropy = Bip39.diceEntropy(12, "123456".repeat(9), random)
        try {
            assertEquals(16, entropy.size)
            val words = Bip39.entropyToMnemonic(entropy)
            assertEquals(12, words.size)
            assertTrue(Bip39.validate(words))
        } finally {
            entropy.fill(0)
        }
    }

    @Test
    fun `骰子熵次数不足时拒绝`() {
        assertFailsWith<IllegalArgumentException> {
            Bip39.diceEntropy(24, "123", java.security.SecureRandom())
        }
    }

    @Test
    fun `骰子熵过滤非法数字`() {
        val random = java.security.SecureRandom()
        val entropy = Bip39.diceEntropy(12, "1x2y3z4a5b6c".repeat(8) + "7890", random)
        try {
            assertEquals(16, entropy.size)
        } finally {
            entropy.fill(0)
        }
    }
