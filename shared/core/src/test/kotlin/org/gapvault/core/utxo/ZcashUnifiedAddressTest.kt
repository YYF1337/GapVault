package org.gapvault.core.utxo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull

/**
 * ZIP-316 统一地址与 Sapling 地址测试。
 *
 * 官方向量取自 librustzcash `components/zcash_address/src/encoding.rs`
 * （同一字符串既是 decode 输入，也是 encode 期望输出）。
 */
class ZcashUnifiedAddressTest {

    private val saplingOnlyUa =
        "u1qpatys4zruk99pg59gcscrt7y6akvl9vrhcfyhm9yxvxz7h87q6n8cgrzzpe9zru68uq39uhmlpp5uefxu0su5uqyqfe5zp3tycn0ecl"

    private val saplingAddress = "zs1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqpq6d8g"

    @Test
    fun `decodes official sapling-only unified address`() {
        val decoded = assertNotNull(ZcashUnifiedAddress.decode(saplingOnlyUa))
        assertEquals(ZcashUnifiedAddress.Network.MAIN, decoded.network)
        assertEquals(1, decoded.receivers.size)
        val receiver = decoded.receivers.single() as ZcashUnifiedAddress.Receiver.Sapling
        assertContentEquals(ByteArray(43), receiver.raw)
        assertTrue(decoded.hasShieldedReceiver)
        assertNull(decoded.transparentP2pkh)
    }

    @Test
    fun `re-encodes the official vector byte for byte`() {
        val decoded = ZcashUnifiedAddress.decode(saplingOnlyUa)!!
        assertEquals(
            saplingOnlyUa,
            ZcashUnifiedAddress.encode(decoded.network, decoded.receivers)
        )
    }

    @Test
    fun `official testnet vector roundtrips`() {
        val testnet =
            "utest10c5kutapazdnf8ztl3pu43nkfsjx89fy3uuff8tsmxm6s86j37pe7uz94z5jhkl49pqe8yz75rlsaygexk6jpaxwx0esjr8wm5ut7d5s"
        val decoded = ZcashUnifiedAddress.decode(testnet)!!
        assertEquals(ZcashUnifiedAddress.Network.TEST, decoded.network)
        assertEquals(testnet, ZcashUnifiedAddress.encode(decoded.network, decoded.receivers))
    }

    @Test
    fun `extracts transparent receiver from mixed unified address`() {
        val hash = ByteArray(20) { (it + 1).toByte() }
        val encoded = ZcashUnifiedAddress.encode(
            ZcashUnifiedAddress.Network.MAIN,
            listOf(
                ZcashUnifiedAddress.Receiver.P2pkh(hash),
                ZcashUnifiedAddress.Receiver.Sapling(ByteArray(43) { 7 })
            )
        )
        val decoded = ZcashUnifiedAddress.decode(encoded)!!
        assertContentEquals(hash, decoded.transparentP2pkh)
        assertEquals(
            ZcashUnifiedAddress.t1Address(hash),
            ZcashUnifiedAddress.transparentAddress(decoded)
        )
        ZcashAddress.classify(ZcashUnifiedAddress.t1Address(hash)).let {
            assertEquals(ZcashAddressKind.TRANSPARENT_P2PKH, it)
        }
    }

    @Test
    fun `validates raw sapling address`() {
        assertTrue(ZcashUnifiedAddress.isSaplingAddress(saplingAddress))
        assertFalse(ZcashUnifiedAddress.isSaplingAddress(saplingAddress.dropLast(1)))
        assertFalse(ZcashUnifiedAddress.isSaplingAddress("zs1abc"))
    }

    @Test
    fun `rejects corrupted unified address`() {
        val corrupted = saplingOnlyUa.dropLast(1) + if (saplingOnlyUa.last() == 'q') "p" else "q"
        assertNull(ZcashUnifiedAddress.decode(corrupted))
        assertNull(ZcashUnifiedAddress.decode(saplingOnlyUa.uppercase()))
        assertNull(ZcashUnifiedAddress.decode("u1qqqq"))
    }

    @Test
    fun `rejects transparent-only and duplicate receivers`() {
        val hash = ByteArray(20) { 3 }
        // 只有透明接收者：ZIP-316 要求至少一个屏蔽接收者
        val transparentOnly = ZcashUnifiedAddress.encode(
            ZcashUnifiedAddress.Network.MAIN,
            listOf(ZcashUnifiedAddress.Receiver.P2pkh(hash))
        )
        assertNull(ZcashUnifiedAddress.decode(transparentOnly))
        // 同一类型出现两次必须拒绝
        val duplicated = ZcashUnifiedAddress.encode(
            ZcashUnifiedAddress.Network.MAIN,
            listOf(
                ZcashUnifiedAddress.Receiver.Sapling(ByteArray(43)),
                ZcashUnifiedAddress.Receiver.Sapling(ByteArray(43))
            )
        )
        assertNull(ZcashUnifiedAddress.decode(duplicated))
    }

    @Test
    fun `f4jumble inverse restores message`() {
        val message = ByteArray(96) { (it * 7 + 1).toByte() }
        val jumbled = ZcashUnifiedAddress.f4Jumble(message)
        assertContentEquals(message, ZcashUnifiedAddress.f4JumbleInverse(jumbled))
        assertFalse(jumbled.contentEquals(message))
    }

    @Test
    fun `handles boundary lengths for f4jumble`() {
        for (size in listOf(38, 39, 64, 65, 128, 129)) {
            val message = ByteArray(size) { it.toByte() }
            assertContentEquals(message, ZcashUnifiedAddress.f4JumbleInverse(ZcashUnifiedAddress.f4Jumble(message)))
        }
    }
}
