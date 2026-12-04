package org.gapvault.core.backup.slip39

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Slip39Test {

    /** 官方测试向量统一使用口令 TREZOR。 */
    private val officialPassphrase = "TREZOR".toByteArray(Charsets.US_ASCII)

    @Test
    fun `官方测试向量全部通过`() {
        var validCount = 0
        var invalidCount = 0
        for (vector in Slip39OfficialVectors.all) {
            if (vector.masterSecretHex.isEmpty()) {
                assertFailsWith<IllegalArgumentException>(vector.name) {
                    Slip39.combine(vector.mnemonics, officialPassphrase)
                }
                invalidCount++
            } else {
                val expected = hexToBytes(vector.masterSecretHex)
                val recovered = Slip39.combine(vector.mnemonics, officialPassphrase)
                assertContentEquals(expected, recovered, vector.name)
                expected.fill(0)
                recovered.fill(0)
                validCount++
            }
        }
        assertEquals(15, validCount)
        assertEquals(30, invalidCount)
    }

    @Test
    fun `官方有效助记词均可通过校验`() {
        for (vector in Slip39OfficialVectors.all.filter { it.masterSecretHex.isNotEmpty() }) {
            for (mnemonic in vector.mnemonics) {
                assertTrue(Slip39.validate(mnemonic), vector.name)
            }
        }
    }

    @Test
    fun `官方助记词解析后可原样重编码`() {
        for (vector in Slip39OfficialVectors.all) {
            for (mnemonic in vector.mnemonics) {
                val share = try {
                    Share.fromMnemonic(mnemonic)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                assertEquals(mnemonic, share.mnemonic(), vector.name)
            }
        }
    }

    @Test
    fun `单组 2-of-3 任意两枚可恢复`() {
        val secret = ByteArray(16) { (it + 1).toByte() }
        val mnemonics = Slip39.generate(1, listOf(GroupSpec(2, 3)), secret)

        assertEquals(3, mnemonics.size)
        for (mnemonic in mnemonics) {
            assertEquals(20, mnemonic.split(' ').size)
            assertTrue(Slip39.validate(mnemonic))
        }

        for (pair in combinations(mnemonics, 2)) {
            val recovered = Slip39.combine(pair)
            assertContentEquals(secret, recovered)
            recovered.fill(0)
        }

        assertFailsWith<IllegalArgumentException> {
            Slip39.combine(listOf(mnemonics.first()))
        }
    }

    @Test
    fun `组阈值 2 每组 2-of-3 任意组合可恢复`() {
        val secret = ByteArray(32) { (it * 3).toByte() }
        val mnemonics = Slip39.generate(2, List(3) { GroupSpec(2, 3) }, secret)

        assertEquals(9, mnemonics.size)
        for (mnemonic in mnemonics) {
            assertEquals(33, mnemonic.split(' ').size)
            assertTrue(Slip39.validate(mnemonic))
        }

        val perGroup = mnemonics.chunked(3)
        var checked = 0
        for (groupPair in combinations(listOf(0, 1, 2), 2)) {
            for (firstMembers in combinations(perGroup[groupPair[0]], 2)) {
                for (secondMembers in combinations(perGroup[groupPair[1]], 2)) {
                    val recovered = Slip39.combine(firstMembers + secondMembers)
                    assertContentEquals(secret, recovered)
                    recovered.fill(0)
                    checked++
                }
            }
        }
        assertEquals(27, checked)

        val allGroupsExtra = perGroup.take(3).flatMap { it.take(2) }
        val recoveredAll = Slip39.combine(allGroupsExtra)
        assertContentEquals(secret, recoveredAll)
        recoveredAll.fill(0)
    }

    @Test
    fun `单组 2-of-3 提供全部分片可恢复`() {
        val secret = ByteArray(16) { (it + 7).toByte() }
        val mnemonics = Slip39.generate(1, listOf(GroupSpec(2, 3)), secret)

        val recovered = Slip39.combine(mnemonics)
        assertContentEquals(secret, recovered)
        recovered.fill(0)
    }

    @Test
    fun `inspect 返回阈值与已提供份数且不推断总数`() {
        val secret = ByteArray(16) { (it + 3).toByte() }
        val mnemonics = Slip39.generate(1, listOf(GroupSpec(2, 3)), secret)

        val partial = Slip39.inspect(mnemonics.take(2))
        assertEquals(1, partial.groupThreshold)
        assertEquals(1, partial.groupCount)
        assertTrue(partial.isSingleGroup)
        assertEquals(2, partial.memberThreshold)
        assertEquals(2, partial.providedShares)
        assertEquals(2, partial.groups.single().provided)
        assertEquals(1, partial.groups.single().maxMemberIndex)

        val complete = Slip39.inspect(mnemonics)
        assertEquals(3, complete.providedShares)
        assertEquals(2, complete.groups.single().maxMemberIndex)
    }

    @Test
    fun `口令不同则恢复结果不同`() {
        val secret = ByteArray(16) { (0x40 + it).toByte() }
        val passphrase = "TREZOR".toByteArray(Charsets.US_ASCII)
        val mnemonics = Slip39.generate(1, listOf(GroupSpec(1, 1)), secret, passphrase)

        val correct = Slip39.combine(mnemonics, passphrase)
        assertContentEquals(secret, correct)
        correct.fill(0)

        val wrongPassphrase = Slip39.combine(mnemonics, "WRONG".toByteArray(Charsets.US_ASCII))
        assertFalse(wrongPassphrase.contentEquals(secret))
        wrongPassphrase.fill(0)

        val noPassphrase = Slip39.combine(mnemonics)
        assertFalse(noPassphrase.contentEquals(secret))
        noPassphrase.fill(0)
    }

    @Test
    fun `扩展标志与迭代指数可往返`() {
        val secret = ByteArray(16) { (0xF0 - it).toByte() }
        val mnemonics = Slip39.generate(
            groupThreshold = 1,
            groups = listOf(GroupSpec(1, 1)),
            masterSecret = secret,
            iterationExponent = 4,
            extendable = true,
        )

        val mnemonic = mnemonics.single()
        assertEquals(20, mnemonic.split(' ').size)
        assertTrue(Slip39.validate(mnemonic))

        val recovered = Slip39.combine(mnemonics)
        assertContentEquals(secret, recovered)
        recovered.fill(0)
    }

    @Test
    fun `256 位随机主秘密生成 33 词并可恢复`() {
        val mnemonics = Slip39.generate(1, listOf(GroupSpec(2, 3)))
        assertEquals(3, mnemonics.size)
        for (mnemonic in mnemonics) {
            assertEquals(33, mnemonic.split(' ').size)
            assertTrue(Slip39.validate(mnemonic))
        }
        val recovered = Slip39.combine(mnemonics.take(2))
        assertEquals(32, recovered.size)
        recovered.fill(0)
    }

    @Test
    fun `无效单词与无效校验和被拒绝`() {
        val secret = ByteArray(16)
        val mnemonic = Slip39.generate(1, listOf(GroupSpec(1, 1)), secret).single()
        val words = mnemonic.split(' ')

        val badWord = words.toMutableList().also { it[5] = "notaword" }
        assertFalse(Slip39.validate(badWord.joinToString(" ")))
        assertFailsWith<IllegalArgumentException> { Slip39.combine(listOf(badWord.joinToString(" "))) }

        val badChecksum = words.toMutableList().also {
            it[it.size - 1] = if (it.last() == "academic") "acid" else "academic"
        }
        assertFalse(Slip39.validate(badChecksum.joinToString(" ")))
        assertFailsWith<IllegalArgumentException> { Slip39.combine(listOf(badChecksum.joinToString(" "))) }

        assertFalse(Slip39.validate(words.take(10).joinToString(" ")))
        assertFalse(Slip39.validate(""))
    }

    @Test
    fun `非法生成参数被拒绝`() {
        val secret = ByteArray(16)

        assertFailsWith<IllegalArgumentException> { Slip39.generate(0, listOf(GroupSpec(1, 1)), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(2, listOf(GroupSpec(1, 1)), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, emptyList(), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, listOf(GroupSpec(2, 1)), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, listOf(GroupSpec(1, 2)), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, listOf(GroupSpec(2, 17)), secret) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, listOf(GroupSpec(1, 1)), ByteArray(15)) }
        assertFailsWith<IllegalArgumentException> { Slip39.generate(1, listOf(GroupSpec(1, 1)), ByteArray(17)) }
        assertFailsWith<IllegalArgumentException> {
            Slip39.generate(1, listOf(GroupSpec(1, 1)), secret, "口令".toByteArray(Charsets.UTF_8))
        }
        assertFailsWith<IllegalArgumentException> {
            Slip39.generate(1, listOf(GroupSpec(1, 1)), secret, iterationExponent = 16)
        }
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }

    private fun <T> combinations(items: List<T>, count: Int): List<List<T>> {
        val result = ArrayList<List<T>>()
        fun walk(start: Int, current: MutableList<T>) {
            if (current.size == count) {
                result += current.toList()
                return
            }
            for (index in start..items.size - (count - current.size)) {
                current += items[index]
                walk(index + 1, current)
                current.removeAt(current.size - 1)
            }
        }
        walk(0, ArrayList())
        return result
    }
}
