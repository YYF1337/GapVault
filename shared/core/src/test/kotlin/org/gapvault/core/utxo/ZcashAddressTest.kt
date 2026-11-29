package org.gapvault.core.utxo

import org.gapvault.core.chain.Base58
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull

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
    fun `classifies shielded and unified forms`() {
        assertEquals(
            ZcashAddressKind.SHIELDED_SAPLING,
            ZcashAddress.classify("zs1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqpq6d8g")
        )
        assertFalse(
            ZcashAddress.isSpendableTransparent(
                "zs1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqpq6d8g"
            )
        )
        // 官方 Sapling-only 统一地址：合法但无透明接收者
        val saplingOnlyUa =
            "u1qpatys4zruk99pg59gcscrt7y6akvl9vrhcfyhm9yxvxz7h87q6n8cgrzzpe9zru68uq39uhmlpp5uefxu0su5uqyqfe5zp3tycn0ecl"
        assertEquals(ZcashAddressKind.UNIFIED_SHIELDED_ONLY, ZcashAddress.classify(saplingOnlyUa))
        assertNull(ZcashAddress.transparentRecipient(saplingOnlyUa))
        // 截断/伪造的 z/u 前缀不再被当作屏蔽地址
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify("zs1qqqqqqqqqqqq"))
        assertEquals(ZcashAddressKind.INVALID, ZcashAddress.classify("u1qqqqqqqqqqqq"))
    }

    @Test
    fun `unified address with transparent receiver resolves to t1`() {
        val hash = ByteArray(20) { (it + 5).toByte() }
        val unified = ZcashUnifiedAddress.encode(
            ZcashUnifiedAddress.Network.MAIN,
            listOf(
                ZcashUnifiedAddress.Receiver.P2pkh(hash),
                ZcashUnifiedAddress.Receiver.Orchard(ByteArray(43) { 9 })
            )
        )
        assertEquals(ZcashAddressKind.UNIFIED_WITH_TRANSPARENT, ZcashAddress.classify(unified))
        val recipient = assertNotNull(ZcashAddress.transparentRecipient(unified))
        assertEquals(ZcashUnifiedAddress.t1Address(hash), recipient)
        assertEquals(ZcashAddressKind.TRANSPARENT_P2PKH, ZcashAddress.classify(recipient))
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
