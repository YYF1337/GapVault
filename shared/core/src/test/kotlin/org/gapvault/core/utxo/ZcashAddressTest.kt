package org.gapvault.core.utxo

import org.gapvault.core.chain.Base58
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Zcash 地址分类：只放行透明 t1，屏蔽与 P2SH 必须被识别并拒绝。 */
class ZcashAddressTest {

    /** 由 t1 派生测试得到的合法透明地址。 */
    private val t1 = "t1e6yxYN6uiQ5AviRvjYswaHASjHL89BxQX"

    @Test
    fun `accepts transparent p2pkh`() {
        assertEquals(ZcashAddressKind.TRANSPARENT_P2PKH, ZcashAddress.classify(t1))
        assertTrue(ZcashAddress.isSpendableTransparent(t1))
    }

    @Test
    fun `classifies p2sh as unsupported transparent`() {
        val t3 = Base58.encodeCheck(byteArrayOf(0x1C, 0xBD.toByte()) + ByteArray(20) { (it + 1).toByte() })
        assertTrue(t3.startsWith("t3"), t3)
        assertEquals(ZcashAddressKind.TRANSPARENT_P2SH, ZcashAddress.classify(t3))
        assertFalse(ZcashAddress.isSpendableTransparent(t3))
    }

    @Test
    fun `classifies shielded and unified prefixes`() {
        assertEquals(ZcashAddressKind.SHIELDED_SAPLING, ZcashAddress.classify("zs1qqqqqqqqqqqq"))
        assertEquals(ZcashAddressKind.SHIELDED_SAPLING, ZcashAddress.classify("ztest1qqqqqqqq"))
        assertEquals(ZcashAddressKind.UNIFIED, ZcashAddress.classify("u1qqqqqqqqqqqq"))
        assertEquals(ZcashAddressKind.UNIFIED, ZcashAddress.classify("utest1qqqqqqqq"))
        assertFalse(ZcashAddress.isSpendableTransparent("zs1qqqqqqqqqqqq"))
        assertFalse(ZcashAddress.isSpendableTransparent("u1qqqqqqqqqqqq"))
    }

    @Test
    fun `rejects corrupted transparent address`() {
        val corrupted = t1.dropLast(1) + if (t1.last() == 'a') "b" else "a"
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify(corrupted))
        // 前缀正确但校验和不合法
        val badChecksum = Base58.encodeCheck(
            byteArrayOf(0x1C, 0xB8.toByte()) + ByteArray(20)
        ).dropLast(1) + "1"
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify(badChecksum))
    }

    @Test
    fun `rejects empty and garbage input`() {
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify(""))
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify("t1"))
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify("bc1qxyz"))
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify(" t1abc "))
    }
}
