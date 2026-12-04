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
    /** EVM 网络的默认 JSON-RPC；观察端按网络查询余额与广播时使用。 */
    val rpcUrl: String? = null,
    val hot: Boolean = false,
    val supportsSigning: Boolean = false
) {
    val isEvm: Boolean
        get() = evmChainId != null
}

/** 冷端与观察端共用的网络目录；默认顺序为热门优先。 */
object NetworkCatalog {


    /**
     * 各 EVM 网络的默认公共节点。
     *
     * 这些地址在构建时逐个用 `eth_chainId` 校验过；Blast 的官方节点在部分网络不可达，
     * 查询失败会走既有的「查询失败」提示，不会拿别的网络的余额冒充。
     */
    private val EVM_RPC: Map<Long, String> = mapOf(
        1L to "https://ethereum-rpc.publicnode.com",
        10L to "https://mainnet.optimism.io",
        25L to "https://evm.cronos.org",
        56L to "https://bsc-dataseed.binance.org",
        61L to "https://etc.etcdesktop.com",
        137L to "https://polygon-bor-rpc.publicnode.com",
        143L to "https://rpc.monad.xyz",
        196L to "https://rpc.xlayer.tech",
        204L to "https://opbnb-mainnet-rpc.bnbchain.org",
        324L to "https://mainnet.era.zksync.io",
        999L to "https://rpc.hyperliquid.xyz/evm",
        5000L to "https://rpc.mantle.xyz",
        8453L to "https://mainnet.base.org",
        9745L to "https://rpc.plasma.to",
        42161L to "https://arb1.arbitrum.io/rpc",
        43114L to "https://api.avax.network/ext/bc/C/rpc",
        57073L to "https://rpc-gel.inkonchain.com",
        59144L to "https://rpc.linea.build",
        81457L to "https://rpc.blast.io",
        534352L to "https://rpc.scroll.io",
    )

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
        rpcUrl = EVM_RPC[chainId],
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

    /** EVM 兼容网络的 chainId 集合；WalletConnect 等协议按此声明支持范围。 */
    val evmChainIds: Set<Long>
        get() = all.mapNotNull { it.evmChainId }.toSet()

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
