package org.gapvault.core.network

import org.gapvault.core.chain.Chain

/**
 * 网络目录条目。
 *
 * EVM 兼容网络共用 [Chain.EVM]，通过 [evmChainId] 区分；
 * [networkKey] 用于钱包、签名记录与网络排序的稳定标识。
 */
data class NetworkDescriptor(
    val networkKey: String,
    val chain: Chain,
    val displayName: String,
    val symbol: String,
    val evmChainId: Long? = null,
    val hot: Boolean = false,
    val supportsSigning: Boolean = false
) {
    val isEvm: Boolean
        get() = evmChainId != null
}

/** 冷端与观察端共用的网络目录；默认顺序为热门优先。 */
object NetworkCatalog {

    private fun evm(
        chainId: Long,
        name: String,
        symbol: String,
        hot: Boolean = false
    ): NetworkDescriptor = NetworkDescriptor(
        networkKey = "EVM:$chainId",
        chain = Chain.EVM,
        displayName = name,
        symbol = symbol,
        evmChainId = chainId,
        hot = hot,
        supportsSigning = true
    )

    private fun native(
        chain: Chain,
        name: String,
        symbol: String,
        hot: Boolean = false,
        supportsSigning: Boolean = false
    ): NetworkDescriptor = NetworkDescriptor(
        networkKey = chain.id,
        chain = chain,
        displayName = name,
        symbol = symbol,
        hot = hot,
        supportsSigning = supportsSigning
    )

    val all: List<NetworkDescriptor> = listOf(
        native(Chain.BTC, "Bitcoin", "BTC", hot = true, supportsSigning = true),
        evm(1, "Ethereum", "ETH", hot = true),
        evm(56, "BNB Smart Chain", "BNB", hot = true),
        native(Chain.SOLANA, "Solana", "SOL", hot = true, supportsSigning = true),
        native(Chain.TRON, "TRON", "TRX", hot = true, supportsSigning = true),
        native(Chain.XRP, "XRP Ledger", "XRP", hot = true, supportsSigning = true),
        evm(999, "Hyperliquid", "HYPE", hot = true),
        evm(8453, "Base", "ETH", hot = true),
        evm(42161, "Arbitrum One", "ETH", hot = true),
        evm(137, "Polygon", "POL", hot = true),
        evm(43114, "Avalanche C-Chain", "AVAX", hot = true),
        native(Chain.TON, "TON", "TON", hot = true, supportsSigning = true),

        native(Chain.ZEC, "Zcash", "ZEC", supportsSigning = true),
        native(Chain.DOGE, "Dogecoin", "DOGE", supportsSigning = true),
        native(Chain.XMR, "Monero", "XMR"),
        native(Chain.CARDANO, "Cardano", "ADA"),
        native(Chain.XLM, "Stellar", "XLM"),
        native(Chain.BCH, "Bitcoin Cash", "BCH", supportsSigning = true),
        native(Chain.NEAR, "NEAR", "NEAR"),
        native(Chain.LTC, "Litecoin", "LTC", supportsSigning = true),
        native(Chain.SUI, "Sui", "SUI"),
        native(Chain.COSMOS, "Cosmos Hub", "ATOM", supportsSigning = true),
        native(Chain.APTOS, "Aptos", "APT"),
        native(Chain.SUBSTRATE, "Polkadot", "DOT"),
        native(Chain.FILECOIN, "Filecoin", "FIL"),
        native(Chain.CKB, "CKB", "CKB"),
        native(Chain.HBAR, "Hedera", "HBAR"),

        evm(25, "Cronos", "CRO"),
        evm(10, "OP Mainnet", "ETH"),
        evm(59144, "Linea", "ETH"),
        evm(5000, "Mantle", "MNT"),
        evm(81457, "Blast", "ETH"),
        evm(324, "zkSync Era", "ETH"),
        evm(534352, "Scroll", "ETH"),
        evm(204, "opBNB", "BNB"),
        evm(61, "Ethereum Classic", "ETC"),
        evm(143, "Monad", "MON"),
        evm(9745, "Plasma", "XPL"),
        evm(57073, "Ink", "ETH"),
        evm(196, "X Layer", "OKB")
    )

    val hot: List<NetworkDescriptor>
        get() = all.filter { it.hot }

    val defaultOrder: List<String>
        get() = all.map { it.networkKey }

    fun byKey(key: String): NetworkDescriptor? = all.firstOrNull { it.networkKey == key }

    /** 按已保存顺序排列；未知键忽略，新网络追加到末尾。 */
    fun ordered(keys: List<String>): List<NetworkDescriptor> {
        val known = keys.mapNotNull(::byKey).distinctBy { it.networkKey }
        val present = known.map { it.networkKey }.toSet()
        return known + all.filter { it.networkKey !in present }
    }
}
