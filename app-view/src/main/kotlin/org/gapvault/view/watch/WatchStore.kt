package org.gapvault.view.watch

import android.content.Context
import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.CosignerKey
import org.gapvault.core.btc.MultisigDescriptor
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.ImportedAccount
import java.net.URLDecoder
import java.net.URLEncoder

/** 观察端钱包配置；仅含公钥与地址，不含任何私钥。 */
data class WatchWalletConfig(
    val id: String,
    val label: String,
    val scriptType: ScriptType,
    val threshold: Int,
    val publicKeys: List<String>,
    val network: BtcNetwork = BtcNetwork.MAINNET,
    val evmAddress: String? = null,
    val chainAccounts: List<ChainAccount> = emptyList(),
    val addressType: BtcAddressType? = null,
    val singleSigReceiveDescriptor: String? = null,
    val singleSigChangeDescriptor: String? = null,
    val watchedAddress: String? = null
) {
    init {
        require(network == BtcNetwork.MAINNET) { "观察端仅支持 Bitcoin 主网" }
        require(evmAddress == null || evmAddress.matches(Regex("0x[0-9a-fA-F]{40}"))) {
            "EVM 地址格式不正确"
        }
        require(
            isAddressOnly ||
                !isSingleSig ||
                (singleSigReceiveDescriptor != null && singleSigChangeDescriptor != null)
        ) { "单签描述符不完整" }
    }

    val isSingleSig: Boolean
        get() = singleSigReceiveDescriptor != null

    /** 仅粘贴地址的只读观察，不持有描述符，无法构造交易。 */
    val isAddressOnly: Boolean
        get() = watchedAddress != null

    fun descriptor(): MultisigDescriptor {
        require(!isSingleSig) { "单签钱包不使用多签描述符" }
        return MultisigDescriptor(threshold, publicKeys.map { CosignerKey(it) }, scriptType)
    }

    fun receiveDescriptor(): String =
        singleSigReceiveDescriptor ?: descriptor().receive(false)

    fun changeDescriptor(): String =
        singleSigChangeDescriptor ?: descriptor().change(false)
}

/** 观察端保存的 ERC-20 代币配置。 */
data class WatchToken(
    val chainId: String,
    val contract: String,
    val symbol: String,
    val decimals: Int,
    /** EVM 代币所属网络（networkKey）；旧数据为空，按 Ethereum 处理。 */
    val networkKey: String = ""
) {
    /** 归一化后的网络键；同一份代币不会出现在别的 EVM 网络上。 */
    val network: String
        get() = networkKey.ifBlank { if (chainId == Chain.EVM.id) "EVM:1" else chainId }
}

/** 观察端本地交易摘要。 */
data class WatchTxRecord(
    val chain: String,
    val hash: String,
    val label: String,
    val amount: String,
    val timestamp: Long,
    val status: String
)

/** 观察端配置的纯文本编码；字段使用 URL 编码，避免分隔符冲突。 */
internal object WatchConfigCodec {

    private const val VERSION = "6"

    fun encode(wallets: List<WatchWalletConfig>): String =
        wallets.joinToString("\n") { wallet ->
            (
                listOf(
                    VERSION,
                    wallet.id,
                    wallet.label,
                    wallet.scriptType.name,
                    wallet.threshold.toString(),
                    wallet.network.name,
                    wallet.evmAddress.orEmpty(),
                    encodeAccounts(wallet.chainAccounts),
                    wallet.addressType?.name.orEmpty(),
                    wallet.singleSigReceiveDescriptor.orEmpty(),
                    wallet.singleSigChangeDescriptor.orEmpty(),
                    wallet.watchedAddress.orEmpty()
                ) + wallet.publicKeys
                ).joinToString("|") { URLEncoder.encode(it, "UTF-8") }
        }

    fun decode(raw: String): List<WatchWalletConfig> =
        raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching {
                    val parts = line.split('|').map { URLDecoder.decode(it, "UTF-8") }
                    require(parts.size >= 6)
                    val version = parts[0]
                    require(version in setOf("1", "2", "3", "4", "5", "6"))
                    val scriptType = ScriptType.valueOf(parts[3])
                    val threshold = parts[4].toInt()
                    val network = BtcNetwork.valueOf(parts[5])
                    require(network == BtcNetwork.MAINNET)
                    val evmAddress = if (version != "1") parts[6].ifBlank { null } else null
                    val accounts = if (version in setOf("3", "4", "5", "6")) {
                        decodeAccounts(parts[7])
                    } else {
                        emptyList()
                    }
                    val addressType = if (version in setOf("5", "6")) {
                        parts[8].ifBlank { null }?.let { BtcAddressType.valueOf(it) }
                    } else {
                        null
                    }
                    val singleSigReceive = if (version in setOf("5", "6")) parts[9].ifBlank { null } else null
                    val singleSigChange = if (version in setOf("5", "6")) parts[10].ifBlank { null } else null
                    val watchedAddress = if (version == "6") parts[11].ifBlank { null } else null
                    val keyStart = when (version) {
                        "6" -> 12
                        "5" -> 11
                        "3", "4" -> 8
                        "2" -> 7
                        else -> 6
                    }
                    val keys = parts.drop(keyStart)
                    val single = singleSigReceive != null
                    require(watchedAddress != null || single || threshold in 1..keys.size)
                    WatchWalletConfig(
                        id = parts[1],
                        label = parts[2],
                        scriptType = scriptType,
                        threshold = threshold,
                        publicKeys = keys,
                        network = network,
                        evmAddress = evmAddress,
                        chainAccounts = accounts,
                        addressType = addressType,
                        singleSigReceiveDescriptor = singleSigReceive,
                        singleSigChangeDescriptor = singleSigChange,
                        watchedAddress = watchedAddress
                    )
                }.getOrNull()
            }
            .toList()

    private fun encodeAccounts(accounts: List<ChainAccount>): String =
        accounts.joinToString(";") { account ->
            listOf(account.chain.id, account.address, account.path, account.publicKeyHex)
                .joinToString(",") { URLEncoder.encode(it, "UTF-8") }
        }

    private fun decodeAccounts(value: String): List<ChainAccount> =
        value.split(';').filter { it.isNotBlank() }.mapNotNull { item ->
            runCatching {
                val parts = item.split(',').map { URLDecoder.decode(it, "UTF-8") }
                require(parts.size in 3..4)
                val chain = Chain.fromId(parts[0]) ?: error("未知链")
                ChainAccount(
                    chain,
                    parts[1],
                    parts[2].ifBlank { "imported" },
                    publicKeyHex = parts.getOrNull(3).orEmpty()
                ).let(ChainAddresses::upgradeLegacyAddress)
            }.getOrNull()
        }
}

/** 独立导入账户的本地编码。 */
internal object WatchAccountCodec {

    fun encode(accounts: List<ImportedAccount>): String =
        accounts.joinToString("\n") { entry ->
            listOf(entry.id, entry.label, entry.account.chain.id, entry.account.address,
                entry.account.path, entry.account.publicKeyHex)
                .joinToString("|") { URLEncoder.encode(it, "UTF-8") }
        }

    fun decode(raw: String): List<ImportedAccount> =
        raw.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching {
                val parts = line.split('|').map { URLDecoder.decode(it, "UTF-8") }
                require(parts.size in 5..6)
                val chain = Chain.fromId(parts[2]) ?: error("未知链")
                ImportedAccount(
                    id = parts[0],
                    label = parts[1],
                    account = ChainAccount(
                        chain,
                        parts[3],
                        parts[4].ifBlank { "imported" },
                        publicKeyHex = parts.getOrNull(5).orEmpty()
                    ).let(ChainAddresses::upgradeLegacyAddress)
                )
            }.getOrNull()
        }.toList()
}

class WatchStore(context: Context) {

    private val prefs = context.getSharedPreferences("gapvault.watch", Context.MODE_PRIVATE)

    var wallets: List<WatchWalletConfig>
        get() = WatchConfigCodec.decode(prefs.getString(KEY_WALLETS, "").orEmpty())
        set(value) {
            prefs.edit().putString(KEY_WALLETS, WatchConfigCodec.encode(value)).apply()
        }

    var accounts: List<ImportedAccount>
        get() = WatchAccountCodec.decode(prefs.getString(KEY_ACCOUNTS, "").orEmpty())
        set(value) {
            prefs.edit().putString(KEY_ACCOUNTS, WatchAccountCodec.encode(value)).apply()
        }

    var selectedId: String?
        get() = prefs.getString(KEY_SELECTED, null)
        set(value) {
            prefs.edit().putString(KEY_SELECTED, value).apply()
        }

    var selectedChain: String
        get() = prefs.getString(KEY_SELECTED_CHAIN, Chain.BTC.id).orEmpty().ifBlank { Chain.BTC.id }
        set(value) {
            prefs.edit().putString(KEY_SELECTED_CHAIN, value).apply()
        }

    /** 当前选中的网络（networkKey）；空表示尚未选择，按 accounts 推断。 */
    var selectedNetwork: String
        get() = prefs.getString(KEY_SELECTED_NETWORK, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_SELECTED_NETWORK, value).apply()
        }

    var esploraUrl: String
        get() = prefs.getString(KEY_ESPLORA, DEFAULT_ESPLORA).orEmpty().ifBlank { DEFAULT_ESPLORA }
        set(value) {
            prefs.edit().putString(KEY_ESPLORA, value.trim().trimEnd('/')).apply()
        }

    /** 可选的全 EVM 覆盖节点；为空时每个网络用自己的默认节点。 */
    var evmRpc: String
        get() = prefs.getString(KEY_EVM_RPC, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_EVM_RPC, value.trim().trimEnd('/')).apply()
        }

    var tronApi: String
        get() = prefs.getString(KEY_TRON_API, DEFAULT_TRON_API).orEmpty().ifBlank { DEFAULT_TRON_API }
        set(value) {
            prefs.edit().putString(KEY_TRON_API, value.trim().trimEnd('/')).apply()
        }

    /** TronGrid API Key；为空时使用公共额度。 */
    var tronApiKey: String
        get() = prefs.getString(KEY_TRON_API_KEY, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_TRON_API_KEY, value.trim()).apply()
        }

    var solanaRpc: String
        get() = prefs.getString(KEY_SOLANA_RPC, DEFAULT_SOLANA_RPC).orEmpty()
            .ifBlank { DEFAULT_SOLANA_RPC }
        set(value) {
            prefs.edit().putString(KEY_SOLANA_RPC, value.trim().trimEnd('/')).apply()
        }

    var cosmosRest: String
        get() = prefs.getString(KEY_COSMOS_REST, DEFAULT_COSMOS_REST).orEmpty()
            .ifBlank { DEFAULT_COSMOS_REST }
        set(value) {
            prefs.edit().putString(KEY_COSMOS_REST, value.trim().trimEnd('/')).apply()
        }

    var xrpRpc: String
        get() = prefs.getString(KEY_XRP_RPC, DEFAULT_XRP_RPC).orEmpty().ifBlank { DEFAULT_XRP_RPC }
        set(value) {
            prefs.edit().putString(KEY_XRP_RPC, value.trim().trimEnd('/')).apply()
        }

    var tonApi: String
        get() = prefs.getString(KEY_TON_API, DEFAULT_TON_API).orEmpty().ifBlank { DEFAULT_TON_API }
        set(value) {
            prefs.edit().putString(KEY_TON_API, value.trim().trimEnd('/')).apply()
        }

    /**
     * Monero 轻钱包服务（monero-lws / MyMonero 兼容）地址。
     *
     * 默认公共实例仅供试用；view key 会发送给该节点，建议自建后替换。
     */
    var moneroLwsUrl: String
        get() = prefs.getString(KEY_MONERO_LWS, DEFAULT_MONERO_LWS).orEmpty()
            .ifBlank { DEFAULT_MONERO_LWS }
        set(value) {
            prefs.edit().putString(KEY_MONERO_LWS, value.trim().trimEnd('/')).apply()
        }

    /** monerod JSON-RPC 节点；wallet2 观察钱包用它同步区块并领取环成员。 */
    var moneroNodeUrl: String
        get() = prefs.getString(KEY_MONERO_NODE, DEFAULT_MONERO_NODE).orEmpty()
            .ifBlank { DEFAULT_MONERO_NODE }
        set(value) {
            prefs.edit().putString(KEY_MONERO_NODE, value.trim().trimEnd('/')).apply()
        }

    fun moneroRestoreHeight(address: String): Long =
        prefs.getLong(KEY_MONERO_HEIGHT + address, 0L)

    fun setMoneroRestoreHeight(address: String, height: Long) {
        prefs.edit().putLong(KEY_MONERO_HEIGHT + address, height).apply()
    }

    /** WalletConnect Project ID；优先使用设置页保存的值。 */
    var walletConnectProjectId: String
        get() = prefs.getString(KEY_WC_PROJECT, null).orEmpty().ifBlank {
            org.gapvault.view.BuildConfig.WALLETCONNECT_PROJECT_ID
        }
        set(value) {
            prefs.edit().putString(KEY_WC_PROJECT, value.trim()).apply()
        }

    var tokens: List<WatchToken>
        get() = prefs.getString(KEY_TOKENS, "").orEmpty().lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching {
                    val parts = line.split('|').map { URLDecoder.decode(it, "UTF-8") }
                    require(parts.size >= 4)
                    WatchToken(
                        chainId = parts[0],
                        contract = parts[1],
                        symbol = parts[2],
                        decimals = parts[3].toInt(),
                        networkKey = parts.getOrNull(4).orEmpty()
                    )
                }.getOrNull()
            }.toList()
        set(value) {
            val encoded = value.joinToString("\n") {
                listOf(it.chainId, it.contract, it.symbol, it.decimals.toString(), it.network)
                    .joinToString("|") { part -> URLEncoder.encode(part, "UTF-8") }
            }
            prefs.edit().putString(KEY_TOKENS, encoded).apply()
        }

    var transactions: List<WatchTxRecord>
        get() = prefs.getString(KEY_TXS, "").orEmpty().lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching {
                    val parts = line.split('|').map { URLDecoder.decode(it, "UTF-8") }
                    require(parts.size == 6)
                    WatchTxRecord(parts[0], parts[1], parts[2], parts[3], parts[4].toLong(), parts[5])
                }.getOrNull()
            }.toList()
        set(value) {
            val encoded = value.take(100).joinToString("\n") {
                listOf(it.chain, it.hash, it.label, it.amount, it.timestamp.toString(), it.status)
                    .joinToString("|") { part -> URLEncoder.encode(part, "UTF-8") }
            }
            prefs.edit().putString(KEY_TXS, encoded).apply()
        }

    /** 当前展示的收款地址索引；每个钱包独立保存。 */
    fun receiveIndex(walletId: String): Int =
        prefs.getInt("$KEY_RECEIVE_INDEX$walletId", 0)

    fun setReceiveIndex(walletId: String, index: Int) {
        prefs.edit().putInt("$KEY_RECEIVE_INDEX$walletId", index).apply()
    }

    /** 已接收的 dApp 原始请求，最多保留 20 条。 */
    var dappRequests: List<String>
        get() = prefs.getString(KEY_DAPP, "").orEmpty()
            .lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            .toList()
        set(value) {
            val encoded = value.distinct().take(20)
                .joinToString("\n") { URLEncoder.encode(it, "UTF-8") }
            prefs.edit().putString(KEY_DAPP, encoded).apply()
        }

    private companion object {
        const val KEY_WALLETS = "wallets"
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_SELECTED = "selected"
        const val KEY_SELECTED_CHAIN = "selected_chain"
        const val KEY_SELECTED_NETWORK = "selected_network"
        const val KEY_ESPLORA = "esplora"
        const val KEY_EVM_RPC = "evm_rpc"
        const val KEY_TRON_API = "tron_api"
        const val KEY_TRON_API_KEY = "tron_api_key"
        const val KEY_SOLANA_RPC = "solana_rpc"
        const val KEY_COSMOS_REST = "cosmos_rest"
        const val KEY_XRP_RPC = "xrp_rpc"
        const val KEY_TON_API = "ton_api"
        const val KEY_MONERO_LWS = "monero_lws"
        const val KEY_MONERO_NODE = "monero_node"
        const val KEY_MONERO_HEIGHT = "monero_height_"
        const val KEY_WC_PROJECT = "wc_project"
        const val KEY_TOKENS = "tokens"
        const val KEY_TXS = "transactions"
        const val KEY_RECEIVE_INDEX = "receive_index_"
        const val KEY_DAPP = "dapp_requests"
        const val DEFAULT_ESPLORA = "https://blockstream.info/api"
        const val DEFAULT_TRON_API = "https://api.trongrid.io"
        const val DEFAULT_SOLANA_RPC = "https://solana-rpc.publicnode.com"
        const val DEFAULT_COSMOS_REST = "https://cosmos-rest.publicnode.com"
        const val DEFAULT_XRP_RPC = "https://xrpl.ws"
        const val DEFAULT_TON_API = "https://toncenter.com/api/v2"
        const val DEFAULT_MONERO_LWS = "https://lws.monero.stackwallet.com"
        const val DEFAULT_MONERO_NODE = "https://node.moneroworld.com:18089"
    }
}
