package org.gapvault.core.watch

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ImportedAccount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WatchExportTest {

    private val first = "[cfa3fdbe/48'/0'/0'/2']xpub6Eg4voGbt7QtzPyRyevpFLEyKehzPkQmTEoMsXwpb612puMxfhaGKTPgaHFaEWmjPx2YQ5iu5V32B4HwMQjQBiCGvExAXfhHvFxiMuMCHGK"
    private val second = "[66bca89d/48'/0'/0'/2']xpub6EbbsaM4knSLwBMdVccY5myhNNDjcY6ZpGHPZ5S51MZypjLf5VXSTonQUjUrwGFem5SkDWszqES4ZdX6NKvWKrjnzf8J1zPSxTdMrqaJwko"

    @Test
    fun `多钱包导出编码往返`() {
        val wallets = listOf(
            ExportedWallet("主金库", ScriptType.P2WSH, 2, listOf(first, second)),
            ExportedWallet("日常开销 | 2", ScriptType.P2SH_P2WSH, 2, listOf(second, first))
        )

        assertEquals(wallets, WatchExport.decode(WatchExport.encode(wallets)))
    }

    @Test
    fun `链账户与独立账户往返`() {
        val accounts = listOf(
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
        val bundle = ExportBundle(
            wallets = listOf(
                ExportedWallet("主金库", ScriptType.P2WSH, 2, listOf(first, second),
                    accounts = accounts)
            ),
            accounts = listOf(
                ImportedAccount(
                    "key-1",
                    "TRON 热钱包",
                    ChainAccount(
                        Chain.TRON,
                        "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8",
                        "imported",
                        publicKeyHex = "04".repeat(65)
                    )
                )
            )
        )
        val decoded = WatchExport.decodeBundle(WatchExport.encode(bundle.wallets, bundle.accounts))
        assertEquals(bundle, decoded)
        assertEquals(1, WatchExport.decode(WatchExport.encode(bundle.wallets, bundle.accounts)).size)
    }

    @Test
    fun `单签钱包导出往返`() {
        val single = ExportedSingleSig(
            label = "单签日常",
            network = BtcNetwork.MAINNET,
            addressType = BtcAddressType.NATIVE_SEGWIT,
            receiveDescriptor = "wpkh(xpub/0/*)#receive",
            changeDescriptor = "wpkh(xpub/1/*)#change",
            accounts = listOf(
                ChainAccount(Chain.EVM, "0x9858effd232b4033e47d90003d41ec34ecaeda94", "m/44'/60'/0'/0/0")
            )
        )
        val bundle = WatchExport.decodeBundle(
            WatchExport.encode(emptyList(), emptyList(), listOf(single))
        )
        assertEquals(listOf(single), bundle.singleSigWallets)
        assertEquals(emptyList(), bundle.wallets)
    }

    @Test
    fun `兼容旧版 5 字段钱包导出`() {
        val raw = "GVW1\n旧金库|P2WSH|2|MAINNET|$first,$second"
        val wallet = WatchExport.decode(raw).single()
        assertEquals("旧金库", wallet.label)
        assertEquals(null, wallet.evmAddress)
        assertEquals(listOf(first, second), wallet.publicKeys)
        assertEquals(emptyList(), wallet.accounts)
    }

    @Test
    fun `兼容旧版三字段链账户`() {
        val address = "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"
        val path = java.net.URLEncoder.encode("m/44'/501'/0'/0'", "UTF-8")
        val raw = "GVW1\n旧|P2WSH|2|MAINNET||$first,$second|SOLANA,$address,$path"
        val account = WatchExport.decode(raw).single().accounts.single()
        assertEquals(address, account.address)
        assertEquals("", account.publicKeyHex)
    }

    @Test
    fun `拒绝非主网与空列表`() {
        val testnet = ExportedWallet(
            "测试", ScriptType.P2WSH, 2, listOf(first, second), BtcNetwork.TESTNET
        )
        assertFailsWith<IllegalArgumentException> {
            WatchExport.decode(WatchExport.encode(listOf(testnet)))
        }
        assertFailsWith<IllegalArgumentException> {
            WatchExport.decode("GVW1\n")
        }
    }
}
