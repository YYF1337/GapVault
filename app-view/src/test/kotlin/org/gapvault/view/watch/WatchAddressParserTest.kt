package org.gapvault.view.watch

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Bech32
import org.gapvault.core.chain.Chain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WatchAddressParserTest {

    @Test
    fun `EVM 地址校验与规范化`() {
        val address = "0x9858EFFD232B4033E47D90003D41EC34ECAEDA94"
        assertEquals(address.lowercase(), WatchAddressParser.normalize(Chain.EVM, address))
        assertNull(WatchAddressParser.normalize(Chain.EVM, "0x1234"))
    }

    @Test
    fun `TRON 与 Solana 地址校验`() {
        val tron = Base58.encodeCheck(byteArrayOf(0x41) + ByteArray(20) { (it + 1).toByte() })
        assertEquals(tron, WatchAddressParser.normalize(Chain.TRON, tron))
        assertNull(WatchAddressParser.normalize(Chain.TRON, "T123"))

        val solana = Base58.encode(ByteArray(32) { 7 })
        assertEquals(solana, WatchAddressParser.normalize(Chain.SOLANA, solana))
    }

    @Test
    fun `UTXO 地址校验`() {
        val ltc = Base58.encodeCheck(byteArrayOf(0x30) + ByteArray(20) { 3 })
        assertEquals(ltc, WatchAddressParser.normalize(Chain.LTC, ltc))
        val doge = Base58.encodeCheck(byteArrayOf(0x1e) + ByteArray(20) { 4 })
        assertEquals(doge, WatchAddressParser.normalize(Chain.DOGE, doge))
        assertNull(WatchAddressParser.normalize(Chain.ZEC, ltc))
    }

    @Test
    fun `Zcash 只放行透明 t1 并给出拒绝原因`() {
        val t1 = Base58.encodeCheck(byteArrayOf(0x1C, 0xB8.toByte()) + ByteArray(20) { 8 })
        assertEquals(t1, WatchAddressParser.normalize(Chain.ZEC, t1))
        assertEquals(
            WatchAddressParser.Rejection.GENERIC,
            WatchAddressParser.rejectionOf(Chain.ZEC, t1)
        )

        val t3 = Base58.encodeCheck(byteArrayOf(0x1C, 0xBD.toByte()) + ByteArray(20) { 9 })
        assertNull(WatchAddressParser.normalize(Chain.ZEC, t3))
        assertEquals(
            WatchAddressParser.Rejection.ZEC_P2SH,
            WatchAddressParser.rejectionOf(Chain.ZEC, t3)
        )

        assertNull(WatchAddressParser.normalize(Chain.ZEC, "zs1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqpq6d8g"))
        assertEquals(
            WatchAddressParser.Rejection.ZEC_SHIELDED,
            WatchAddressParser.rejectionOf(
                Chain.ZEC,
                "zs1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqpq6d8g"
            )
        )
        val saplingOnlyUa =
            "u1qpatys4zruk99pg59gcscrt7y6akvl9vrhcfyhm9yxvxz7h87q6n8cgrzzpe9zru68uq39uhmlpp5uefxu0su5uqyqfe5zp3tycn0ecl"
        assertNull(WatchAddressParser.normalize(Chain.ZEC, saplingOnlyUa))
        assertEquals(
            WatchAddressParser.Rejection.ZEC_UNIFIED,
            WatchAddressParser.rejectionOf(Chain.ZEC, saplingOnlyUa)
        )
    }

    @Test
    fun `门罗地址校验区分网络与校验和`() {
        val monero = "44AFFq5kSiGBoZ4NMDwYtN18obc8AemS33DBLWs3H7otXft3XjrpDtQGv7SqSsaBYBb98uNbr2VBBEt7f2wfn3RVGQBEP3A"
        assertEquals(monero, WatchAddressParser.normalize(Chain.XMR, monero))
        assertNull(WatchAddressParser.normalize(Chain.XMR, monero.dropLast(1)))
        assertNull(WatchAddressParser.normalize(Chain.XMR, monero.replaceRange(5, 6, "0")))
    }

    @Test
    fun `Bech32 链地址校验`() {
        val cosmos = Bech32.encode("cosmos", ByteArray(20) { 5 })
        assertEquals(cosmos, WatchAddressParser.normalize(Chain.COSMOS, cosmos))
        val ckb = "ckb1qyqt8xaupvm8837nv3gtc9x0ekkj64vud3jqfwyw5v"
        assertEquals(ckb, WatchAddressParser.normalize(Chain.CKB, ckb))
        assertNull(WatchAddressParser.normalize(Chain.COSMOS, ckb))
    }

    @Test
    fun rejectsWrongChecksumsAndVariants() {
        val addresses = mapOf(
            Chain.XLM to "GAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAWHF",
            Chain.FILECOIN to "f15ihq5ibzwki2b4ep2f46avlkrqzhpqgtga7pdrq",
            Chain.CKB to "ckb1qzda0cr08m85hc8jlnfp3zer7xulejywt49kt2rr0vthywaa50xwsqdnnw7qkdnnclfkg59uzn8umtfd2kwxceqxwquc4",
            Chain.BCH to "bitcoincash:qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a"
        )
        addresses.forEach { (chain, text) ->
            assertEquals(text, WatchAddressParser.normalize(chain, text))
            assertNull(WatchAddressParser.normalize(chain, text.dropLast(1) + "2"))
        }
        assertNull(WatchAddressParser.normalize(Chain.COSMOS, Bech32.encode("cosmos", ByteArray(20), true)))
        assertNull(WatchAddressParser.normalize(Chain.CKB, Bech32.encode("ckb", ByteArray(22), true)))
    }

    @Test
    fun `格式错误返回空`() {
        assertNull(WatchAddressParser.normalize(Chain.EVM, "not-an-address"))
        assertNull(WatchAddressParser.normalize(Chain.DOGE, "D"))
        assertNull(WatchAddressParser.normalize(Chain.NEAR, "bad address"))
    }
}
