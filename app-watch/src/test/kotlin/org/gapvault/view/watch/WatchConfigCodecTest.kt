package org.gapvault.view.watch

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.view.dapp.EvmRpc
import org.gapvault.view.dapp.TronRpc
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchConfigCodecTest {

    @Test
    fun `公钥与标签编码往返`() {
        val config = WatchWalletConfig(
            id = "w1",
            label = "备用金 2-of-3",
            scriptType = ScriptType.P2WSH,
            threshold = 2,
            publicKeys = listOf(
                "[cfa3fdbe/48'/0'/0'/2']xpub6Eg4voGbt7QtzPyRyevpFLEyKehzPkQmTEoMsXwpb612puMxfhaGKTPgaHFaEWmjPx2YQ5iu5V32B4HwMQjQBiCGvExAXfhHvFxiMuMCHGK",
                "[66bca89d/48'/0'/0'/2']xpub6EbbsaM4knSLwBMdVccY5myhNNDjcY6ZpGHPZ5S51MZypjLf5VXSTonQUjUrwGFem5SkDWszqES4ZdX6NKvWKrjnzf8J1zPSxTdMrqaJwko"
            ),
            network = BtcNetwork.MAINNET
        )

        val decoded = WatchConfigCodec.decode(WatchConfigCodec.encode(listOf(config)))
        assertEquals(listOf(config), decoded)
    }

    @Test
    fun `链账户随钱包编码往返`() {
        val config = WatchWalletConfig(
            id = "w1",
            label = "主金库",
            scriptType = ScriptType.P2WSH,
            threshold = 2,
            publicKeys = listOf(
                "xpub6Eg4voGbt7QtzPyRyevpFLEyKehzPkQmTEoMsXwpb612puMxfhaGKTPgaHFaEWmjPx2YQ5iu5V32B4HwMQjQBiCGvExAXfhHvFxiMuMCHGK",
                "xpub6EbbsaM4knSLwBMdVccY5myhNNDjcY6ZpGHPZ5S51MZypjLf5VXSTonQUjUrwGFem5SkDWszqES4ZdX6NKvWKrjnzf8J1zPSxTdMrqaJwko"
            ),
            evmAddress = "0x9858effd232b4033e47d90003d41ec34ecaeda94",
            chainAccounts = listOf(
                ChainAccount(
                    Chain.EVM,
                    "0x9858effd232b4033e47d90003d41ec34ecaeda94",
                    "m/44'/60'/0'/0/0",
                    publicKeyHex = "02".repeat(33)
                ),
                ChainAccount(
                    Chain.SOLANA,
                    "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk",
                    "m/44'/501'/0'/0'",
                    publicKeyHex = "ab".repeat(32)
                )
            )
        )
        assertEquals(listOf(config), WatchConfigCodec.decode(WatchConfigCodec.encode(listOf(config))))
    }

    @Test
    fun `单签钱包配置往返`() {
        val config = WatchWalletConfig(
            id = "s1",
            label = "单签",
            scriptType = ScriptType.P2WSH,
            threshold = 1,
            publicKeys = emptyList(),
            network = BtcNetwork.MAINNET,
            addressType = BtcAddressType.NATIVE_SEGWIT,
            singleSigReceiveDescriptor = "wpkh(xpub/0/*)#receive",
            singleSigChangeDescriptor = "wpkh(xpub/1/*)#change"
        )
        assertEquals(
            listOf(config),
            WatchConfigCodec.decode(WatchConfigCodec.encode(listOf(config)))
        )
    }

    @Test
    fun `粘贴地址观察钱包往返`() {
        val config = WatchWalletConfig(
            id = "a1",
            label = "仅观察地址",
            scriptType = ScriptType.P2WSH,
            threshold = 1,
            publicKeys = emptyList(),
            watchedAddress = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"
        )
        val decoded = WatchConfigCodec.decode(WatchConfigCodec.encode(listOf(config))).single()
        assertEquals(listOf(config), listOf(decoded))
        assertTrue(decoded.isAddressOnly)
    }

    @Test
    fun `兼容旧版本配置`() {
        val v2 = "2|w1|旧钱包|P2WSH|2|MAINNET|0x9858effd232b4033e47d90003d41ec34ecaeda94|" +
            "xpub1|xpub2"
        val decoded = WatchConfigCodec.decode(v2).single()
        assertEquals("旧钱包", decoded.label)
        assertTrue(decoded.chainAccounts.isEmpty())

        val v3 = "3|w1|旧钱包|P2WSH|2|MAINNET||" +
            "SOLANA,HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk,imported|xpub1|xpub2"
        val legacy = WatchConfigCodec.decode(v3).single().chainAccounts.single()
        assertEquals("", legacy.publicKeyHex)
    }

    @Test
    fun `金额换算与 TRON 地址工具`() {
        assertEquals(BigInteger.valueOf(1_500_000), EvmRpc.parseUnits("1.5", 6))
        assertEquals("1.5", EvmRpc.formatUnits(BigInteger.valueOf(1_500_000), 6))

        val payload = byteArrayOf(0x41) + ByteArray(20) { (it + 1).toByte() }
        val address = Base58.encodeCheck(payload)
        val hex = TronRpc.hexAddress(address)
        assertEquals(address, TronRpc.base58Address(hex))
        assertEquals(64, TronRpc.addressWord(address).length)
        assertEquals(64, TronRpc.uintWord(BigInteger.TEN).length)
    }

    @Test
    fun `非法配置被忽略`() {
        assertEquals(emptyList(), WatchConfigCodec.decode("bad|line"))
        assertEquals(emptyList(), WatchConfigCodec.decode(""))
    }
}
