package org.gapvault.core.evm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KeccakRlpTest {

    @Test
    fun `keccak256 空输入与 abc 向量`() {
        assertEquals(
            "c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470",
            hex(Keccak.keccak256(ByteArray(0)))
        )
        assertEquals(
            "4e03657aea45a94fc7d47ba826c8d667c0d1e6e33a64a036ec44f58fa12d6c45",
            hex(Keccak.keccak256("abc".toByteArray()))
        )
    }

    @Test
    fun `RLP 字节串与列表官方示例`() {
        assertEquals("80", hex(Rlp.encode(Rlp.bytes(ByteArray(0)))))
        assertEquals("83646f67", hex(Rlp.encode(Rlp.bytes("dog".toByteArray()))))
        assertEquals(
            "c88363617483646f67",
            hex(Rlp.encode(Rlp.list(Rlp.bytes("cat".toByteArray()), Rlp.bytes("dog".toByteArray()))))
        )
    }

    @Test
    fun `RLP 无符号整数最小大端`() {
        assertEquals("80", hex(Rlp.encode(Rlp.uint(0))))
        assertEquals("0f", hex(Rlp.encode(Rlp.uint(15))))
        assertEquals("820400", hex(Rlp.encode(Rlp.uint(1024))))
        assertEquals("83010203", hex(Rlp.encode(Rlp.uint(0x010203))))
    }

    @Test
    fun `RLP 长字节串使用长度前缀`() {
        val encoded = Rlp.encode(Rlp.bytes(ByteArray(56) { 0x61 }))
        assertEquals(58, encoded.size)
        assertEquals("b838", hex(encoded.copyOfRange(0, 2)))
    }

    @Test
    fun `RLP 拒绝负数`() {
        assertFailsWith<IllegalArgumentException> { Rlp.uint(-1) }
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }
}
