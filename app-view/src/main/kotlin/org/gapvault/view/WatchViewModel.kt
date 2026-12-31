package org.gapvault.view

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bitcoindevkit.Address
import org.gapvault.core.btc.AddressPsbtBuilder
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.PsbtOps
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Hashes
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.core.network.NetworkDescriptor
import org.gapvault.core.chain.ImportedAccount
import org.gapvault.core.monero.MoneroAddress
import org.gapvault.core.monero.MoneroAddressType
import org.gapvault.core.monero.MoneroNative
import org.gapvault.core.monero.MoneroNetwork
import org.gapvault.core.monero.MoneroQr
import org.gapvault.core.monero.MoneroWatchWallet
import org.gapvault.core.cosmos.CosmosTransaction
import org.gapvault.core.dapp.DappDecoder
import org.gapvault.core.dapp.DappEnvelope
import org.gapvault.core.dapp.DappRequest
import org.gapvault.core.dapp.DappSignature
import org.gapvault.core.solana.SolanaTransaction
import org.gapvault.core.ton.TonAddress
import org.gapvault.core.ton.TonJettonTransfer
import org.gapvault.core.ton.TonNftTransfer
import org.gapvault.core.ton.TonTransfer
import org.gapvault.core.ton.TonWalletV4R2
import org.gapvault.core.ton.connect.TonConnectLinks
import org.gapvault.core.tron.TronPermission
import org.gapvault.core.tron.TronWitness
import org.gapvault.core.tron.TronWitnesses
import org.gapvault.core.utxo.ZcashAddress
import org.gapvault.core.watch.ExportBundle
import org.gapvault.core.watch.ExportedWallet
import org.gapvault.core.watch.WatchExport
import org.gapvault.core.xrp.XrpPayment
import org.gapvault.core.xrp.XrpTransaction
import org.gapvault.view.dapp.AccountChainRpcSupport
import org.gapvault.view.dapp.CosmosRpc
import org.gapvault.view.dapp.EvmRpc
import org.gapvault.view.dapp.FiatPrice
import org.gapvault.view.dapp.MoneroDaemon
import org.gapvault.view.dapp.MoneroLws
import org.gapvault.view.dapp.SolanaRpc
import org.gapvault.view.dapp.TonRpc
import org.gapvault.view.dapp.TonConnectManager
import org.gapvault.view.dapp.TronRpc
import org.gapvault.view.dapp.XrpRpc
import org.gapvault.view.dapp.UtxoRpc
import org.gapvault.view.dapp.RpcStrings
import org.gapvault.view.dapp.WalletConnectManager
import org.gapvault.view.dapp.WalletConnectStartup
import org.gapvault.view.watch.BalanceQuery
import org.gapvault.view.watch.BalanceResult
import org.gapvault.view.watch.BtcFeeRate
import org.gapvault.view.watch.knownBtcBalance
import org.gapvault.view.watch.EsploraAddress
import org.gapvault.view.watch.MoneroViewKeyStore
import org.gapvault.view.watch.MoneroWalletPasswordStore
import org.gapvault.view.watch.WatchAddressParser
import org.gapvault.view.watch.WatchStore
import org.gapvault.view.watch.WatchToken
import org.gapvault.view.watch.WatchTx
import org.gapvault.view.watch.WatchTxRecord
import org.gapvault.view.watch.WatchWallet
import org.gapvault.view.watch.WatchWalletConfig
import com.reown.walletkit.client.Wallet
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger
import java.util.UUID

/** 手动添加的观察地址使用该路径标记，不可构造交易。 */
internal const val MANUAL_WATCH_PATH = "watch"

/** 观察端界面状态；所有联网与 BDK 操作在 IO 线程执行。 */
class WatchViewModel(application: Application) : AndroidViewModel(application) {

    private val store = WatchStore(application)

    var wallets by mutableStateOf(store.wallets)
        private set
    var selectedId by mutableStateOf(
        store.selectedId?.takeIf { id -> wallets.any { it.id == id } }
            ?: wallets.firstOrNull()?.id
    )
        private set
    var esploraUrl by mutableStateOf(store.esploraUrl)
        private set
    var evmRpc by mutableStateOf(store.evmRpc)
        private set
    var tronApi by mutableStateOf(store.tronApi)
        private set
    var tronApiKey by mutableStateOf(store.tronApiKey)
        private set
    var solanaRpc by mutableStateOf(store.solanaRpc)
        private set
    var cosmosRest by mutableStateOf(store.cosmosRest)
        private set
    var xrpRpc by mutableStateOf(store.xrpRpc)
        private set
    var tonApi by mutableStateOf(store.tonApi)
    var moneroLwsUrl by mutableStateOf(store.moneroLwsUrl)
        private set
    var walletConnectProjectId by mutableStateOf(store.walletConnectProjectId)
        private set
    var standaloneAccounts by mutableStateOf(store.accounts)
        private set
    /** 链账户页高级操作面板展开状态；切换链时重置。 */
    var showAdvancedActions by mutableStateOf(false)

    var selectedNetwork by mutableStateOf(
        NetworkCatalog.byKey(store.selectedNetwork)
            ?: NetworkCatalog.all.firstOrNull { it.chain == (Chain.fromId(store.selectedChain) ?: Chain.BTC) }
            ?: NetworkCatalog.all.first()
    )
        private set

    /** 当前网络所属的链；界面按链聚合的地方仍读它。 */
    val selectedChain: Chain
        get() = selectedNetwork.chain
    var tokens by mutableStateOf(store.tokens)
        private set
    var txRecords by mutableStateOf(store.transactions)
        private set

    var evmTokenBalances by mutableStateOf<Map<String, BigInteger>>(emptyMap())
        private set
    var tronState by mutableStateOf<TronState?>(null)
    var tronPermissions by mutableStateOf<TronPermissions?>(null)
        private set
    val tronAccountAddress: String?
        get() = tronAccount()?.address
    var tronMultisig by mutableStateOf<TronMultisig?>(null)
        private set
    var tronTokenBalances by mutableStateOf<Map<String, BigInteger>>(emptyMap())
        private set
    var tronWitnesses by mutableStateOf<List<TronWitness>>(emptyList())
        private set
    private var tronWitnessesAt = 0L
    private var tronWitnessNames: Map<String, String>? = null
    var tronDelegations by mutableStateOf<List<TronDelegation>>(emptyList())
        private set
    var tronPendingCount by mutableStateOf(0)
        private set
    private var balances by mutableStateOf<Map<BalanceQuery, BigInteger>>(emptyMap())
    private var totals by mutableStateOf<Map<BalanceQuery, BalanceResult>>(emptyMap())
    private var pendingTotals by mutableStateOf<Set<BalanceQuery>>(emptySet())
    private var pendingBalance by mutableStateOf<BalanceQuery?>(null)
    private var balanceJob: kotlinx.coroutines.Job? = null
    private var lastDetail: BalanceQuery? = null

    private fun networkEndpoint(network: NetworkDescriptor) =
        if (network.isEvm) evmRpcFor(network) else endpointFor(network.chain)

    private fun detailQuery(network: NetworkDescriptor, address: String) =
        BalanceQuery(network.networkKey, networkEndpoint(network), listOf(address))

    private fun totalQuery(network: NetworkDescriptor) =
        BalanceQuery(network.networkKey, networkEndpoint(network), accountsFor(network).map { it.second.address })

    fun isNetworkTotalLoading(network: NetworkDescriptor) = totalQuery(network) in pendingTotals

    fun networkFailedCount(network: NetworkDescriptor) = totals[totalQuery(network)]?.failed ?: 0

    // ---- Monero watch-only（view key + 公共 LWS）----
    private val moneroKeys = MoneroViewKeyStore(application)
    private var moneroAddress by mutableStateOf<String?>(null)
    private var moneroJob: kotlinx.coroutines.Job? = null
    private var moneroSnapshot by mutableStateOf<MoneroLws.AddressInfo?>(null)
    val moneroInfo: MoneroLws.AddressInfo?
        get() = moneroSnapshot.takeIf { moneroAddress == accountFor(Chain.XMR)?.address }
    var moneroTxs by mutableStateOf<List<MoneroLws.Tx>>(emptyList())
        private set
    var moneroLoading by mutableStateOf(false)
        private set
    /** 最近一次成功查询时间；失败时保留旧值用于「可能过期」提示。 */
    var moneroUpdatedAt by mutableStateOf(0L)
        private set
    /** 最近一次查询失败原因；成功后清空。 */
    var moneroError by mutableStateOf<String?>(null)
        private set
    /** view key 存储变更计数；用于触发界面刷新。 */
    var moneroKeyVersion by mutableIntStateOf(0)
        private set

    // ---- Monero wallet2 离线构造与广播 ----
    private val moneroPasswords = MoneroWalletPasswordStore(application)
    private var moneroWallet: MoneroWatchWallet? = null
    private var moneroWalletAddress: String? = null
    @Volatile
    private var moneroClosePending = false
    var moneroNodeUrl by mutableStateOf(store.moneroNodeUrl)
        private set
    var moneroSyncHeight by mutableStateOf(0L)
        private set
    var moneroSyncing by mutableStateOf(false)
        private set
    var moneroBuilding by mutableStateOf(false)
        private set
    var moneroBroadcasting by mutableStateOf(false)
        private set
    var moneroUnsignedQr by mutableStateOf<String?>(null)
        private set
    var moneroSendError by mutableStateOf<String?>(null)
        private set
    val chainLoading get() = pendingBalance?.network == selectedNetwork.networkKey
    var forwarding by mutableStateOf<String?>(null)
        private set

    private var awaitingEvmTx: JSONObject? = null
    private var awaitingTronTx: JSONObject? = null
    private var awaitingSolana = false
    private var awaitingCosmos = false
    private var awaitingXrp = false
    private var awaitingTon = false
    private var xrpRebuild: (() -> Unit)? = null
    private var tonRebuild: (() -> Unit)? = null
    private var awaitingUtxoChain: Chain? = null
    private var waitingBroadcastValue: String? = null

    var balanceSat by mutableStateOf<Long?>(null)
        private set
    var transactions by mutableStateOf<List<WatchTx>>(emptyList())
        private set
    var receiveAddress by mutableStateOf<String?>(null)
        private set
    var receiveIndex by mutableStateOf(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var lastSynced by mutableStateOf<Long?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var suggestedFeeRate by mutableStateOf<Long?>(null)
        private set

    var unsignedPsbt by mutableStateOf<String?>(null)
        private set
    var txHex by mutableStateOf<String?>(null)
        private set
    var txid by mutableStateOf<String?>(null)
        private set
    var mergeNotice by mutableStateOf<String?>(null)
        private set

    var dappRequests by mutableStateOf(
        store.dappRequests.mapNotNull { runCatching { DappDecoder.decode(it) }.getOrNull() }
    )
        private set
    var selectedDapp by mutableStateOf<DappRequest?>(null)
        private set
    var dappSignature by mutableStateOf<DappSignature?>(null)
        private set

    var wcStatus by mutableStateOf(WalletConnectManager.Status.IDLE)
        private set
    var wcStatusDetail by mutableStateOf<String?>(null)
        private set
    var wcSessions by mutableStateOf<List<WcSession>>(emptyList())
        private set
    var wcProposal by mutableStateOf<Wallet.Model.SessionProposal?>(null)
        private set
    var wcProposalBusy by mutableStateOf(false)
        private set

    var tonProposal by mutableStateOf<TonConnectManager.Proposal?>(null)
        private set
    var tonProposalBusy by mutableStateOf(false)
        private set
    var tonSessions by mutableStateOf<List<TonConnectManager.SessionInfo>>(emptyList())
        private set

    private var wallet: WatchWallet? = null
    private var openToken = 0
    private var localRead = 0
    private var nodeRevision = 0
    private var feeRequest = 0
    private var pendingCreate: ((Boolean) -> Unit)? = null
    private var awaitingWc: DappRequest? = null
    private var awaitingTonConnect: TonPending? = null

    private data class TonPending(val sessionId: String, val requestId: String)

    init {
        RpcStrings.attach(application)
        TronRpc.apiKey = store.tronApiKey
        refreshPrices()
        selectedId?.let { open(it) }
        WalletConnectManager.listener = object : WalletConnectManager.Listener {
            override fun onStatus(status: WalletConnectManager.Status, detail: String?) {
                wcStatus = status
                wcStatusDetail = detail
            }

            override fun onProposal(proposal: Wallet.Model.SessionProposal) {
                wcProposal = proposal
            }

            override fun onRequest(request: Wallet.Model.SessionRequest) {
                handleWalletConnectRequest(request)
            }

            override fun onSessionDeleted(topic: String) {
                wcSessions = wcSessions.filterNot { it.topic == topic }
            }

            override fun onSessionsChanged(sessions: List<Wallet.Model.Session>) {
                wcSessions = sessions.map { session ->
                    WcSession(
                        topic = session.topic,
                        name = session.metaData?.name ?: "dApp",
                        url = session.metaData?.url.orEmpty(),
                        chains = session.namespaces["eip155"]?.chains.orEmpty() +
                            session.namespaces["tron"]?.chains.orEmpty()
                    )
                }
            }
        }
        WalletConnectManager.initialize(application, store.walletConnectProjectId)
        TonConnectManager.listener = object : TonConnectManager.Listener {
            override fun onProposal(proposal: TonConnectManager.Proposal) {
                tonProposal = proposal
            }

            override fun onRequest(
                sessionId: String,
                name: String,
                requestId: String,
                method: String,
                params: String
            ) {
                handleTonConnectRequest(sessionId, name, requestId, method, params)
            }

            override fun onSessionsChanged(sessions: List<TonConnectManager.SessionInfo>) {
                tonSessions = sessions
            }

            override fun onMessage(text: String) {
                message = text
            }

            override fun onError(text: String) {
                message = text
            }
        }
    }

    val selectedWallet: WatchWalletConfig?
        get() = wallets.firstOrNull { it.id == selectedId }

    /** 全部可用链账户：钱包附带账户 + 独立导入账户。 */
    val allChainAccounts: List<Pair<String, ChainAccount>>
        get() {
            val fromWallets = wallets.flatMap { wallet ->
                wallet.chainAccounts.map { wallet.label to it }
            }
            val fromImported = standaloneAccounts.map { it.label to it.account }
            return (fromWallets + fromImported).distinctBy { it.second.chain to it.second.address }
        }

    fun accountsFor(chain: Chain): List<Pair<String, ChainAccount>> =
        allChainAccounts.filter { it.second.chain == chain }

    fun accountsFor(network: NetworkDescriptor): List<Pair<String, ChainAccount>> =
        accountsFor(network.chain)

    /**
     * EVM 各网络共用同一条链的账户；其余链与网络一一对应。
     *
     * BTC 地址型观察钱包把地址存在 [WatchWalletConfig.watchedAddress] 而非
     * chainAccounts 里，必须单独放行，否则 Bitcoin 会从选择器里消失。
     */
    val availableNetworks: List<NetworkDescriptor>
        get() = NetworkCatalog.all.filter { network ->
            accountsFor(network.chain).isNotEmpty() ||
                (network.chain == Chain.BTC && wallets.isNotEmpty())
        }

    fun removeStandaloneAccount(id: String) {
        standaloneAccounts = standaloneAccounts.filterNot { it.id == id }
        store.accounts = standaloneAccounts
    }

    /** 重命名观察地址；空白输入保持原名，避免出现无标题条目。 */
    fun renameStandaloneAccount(id: String, label: String) {
        val trimmed = label.trim().take(40)
        if (trimmed.isEmpty()) return
        standaloneAccounts = standaloneAccounts.map {
            if (it.id == id) it.copy(label = trimmed) else it
        }
        store.accounts = standaloneAccounts
        message = str(R.string.wvm_account_renamed)
    }

    fun selectChain(chain: Chain) {
        selectNetwork(NetworkCatalog.all.firstOrNull { it.chain == chain } ?: return)
    }

    fun selectNetwork(network: NetworkDescriptor) {
        if (network.networkKey == selectedNetwork.networkKey) return
        focusedAddress = null
        selectedNetwork = network
        showAdvancedActions = false
        store.selectedNetwork = network.networkKey
        store.selectedChain = network.chain.id
        forwarding = null
        awaitingEvmTx = null
        awaitingTronTx = null
        awaitingSolana = false
        awaitingCosmos = false
        awaitingXrp = false
        awaitingTon = false
        awaitingUtxoChain = null
        message = null
        closeMoneroWallet()
        balanceJob?.cancel()
        pendingBalance = null
    }

    fun clearMessage() {
        message = null
    }

    fun showMessage(text: String) {
        message = text
    }

    fun selectWallet(id: String) {
        if (id == selectedId) return
        selectedId = id
        store.selectedId = id
        resetTransaction()
        // 切换钱包前显式关闭旧 BDK 钱包，释放 SQLite 连接与原生句柄。
        wallet?.close()
        wallet = null
        closeMoneroWallet()
        open(id)
    }

    fun createWallet(
        label: String,
        scriptType: ScriptType,
        threshold: Int,
        keysText: String,
        onResult: (Boolean) -> Unit
    ) {
        val keys = keysText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (keys.isEmpty()) {
            message = str(R.string.wvm_keys_required)
            onResult(false)
            return
        }
        if (threshold !in 1..keys.size) {
            message = str(R.string.wvm_threshold_range, keys.size)
            onResult(false)
            return
        }
        if (keys.any { !it.matches(FINGERPRINTED_KEY) }) {
            message = str(R.string.wvm_key_fingerprint_format)
            onResult(false)
            return
        }
        if (keys.distinct().size != keys.size) {
            message = str(R.string.wvm_keys_duplicate)
            onResult(false)
            return
        }
        val config = WatchWalletConfig(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { str(R.string.wvm_default_wallet_label, wallets.size + 1) },
            scriptType = scriptType,
            threshold = threshold,
            publicKeys = keys
        )
        wallet?.close()
        wallet = null
        wallets = wallets + config
        store.wallets = wallets
        selectedId = config.id
        store.selectedId = config.id
        pendingCreate = onResult
        resetTransaction()
        open(config.id)
    }

    /** 从冷端二维码导入钱包与独立账户；钱包名称可覆盖。 */
    fun importBundle(
        bundle: ExportBundle,
        names: List<String> = bundle.wallets.map { it.label },
        onResult: (Boolean) -> Unit
    ) {
        if (bundle.wallets.isEmpty() && bundle.singleSigWallets.isEmpty() && bundle.accounts.isEmpty()) {
            message = str(R.string.wvm_import_empty)
            onResult(false)
            return
        }
        val created = bundle.wallets.mapIndexed { index, export ->
            WatchWalletConfig(
                id = UUID.randomUUID().toString(),
                label = names.getOrNull(index)?.trim()?.ifBlank { export.label } ?: export.label,
                scriptType = export.scriptType,
                threshold = export.threshold,
                publicKeys = export.publicKeys,
                evmAddress = export.evmAddress,
                chainAccounts = export.accounts
            )
        } + bundle.singleSigWallets.map { export ->
            WatchWalletConfig(
                id = UUID.randomUUID().toString(),
                label = export.label,
                scriptType = ScriptType.P2WSH,
                threshold = 1,
                publicKeys = emptyList(),
                network = export.network,
                chainAccounts = export.accounts,
                addressType = export.addressType,
                singleSigReceiveDescriptor = export.receiveDescriptor,
                singleSigChangeDescriptor = export.changeDescriptor
            )
        }
        val merged = (standaloneAccounts + bundle.accounts)
            .distinctBy { it.account.chain to it.account.address }
        standaloneAccounts = merged
        store.accounts = merged
        if (created.isNotEmpty()) {
            wallet?.close()
            wallet = null
            wallets = wallets + created
            store.wallets = wallets
            val first = created.first()
            selectedId = first.id
            store.selectedId = first.id
            store.setReceiveIndex(first.id, 0)
            pendingCreate = onResult
            resetTransaction()
            open(first.id)
        } else {
            message = str(R.string.wvm_imported_accounts, bundle.accounts.size)
            onResult(true)
        }
        refreshPrices()
    }

    /** 兼容旧调用：仅导入钱包。 */
    fun importWallets(entries: List<Pair<ExportedWallet, String>>, onResult: (Boolean) -> Unit) {
        importBundle(
            ExportBundle(entries.map { it.first }, emptyList()),
            entries.map { it.second },
            onResult
        )
    }

    /** 直接解析 GVW1 文本，供扫码与粘贴共用。 */
    fun importRawPayload(raw: String, onResult: (Boolean) -> Unit) {
        val bundle = runCatching { WatchExport.decodeBundle(raw) }.getOrElse {
            message = it.message ?: str(R.string.wvm_import_parse_failed)
            onResult(false)
            return
        }
        importBundle(bundle, bundle.wallets.map { it.label }, onResult)
    }

    /** 粘贴 BTC 主网地址，建立只读观察钱包。 */
    fun importAddress(raw: String, label: String, onResult: (Boolean) -> Unit) {
        val address = runCatching {
            Address(raw.trim(), BtcNetwork.MAINNET.bdk).toString()
        }.getOrNull()
        if (address == null) {
            message = str(R.string.wvm_paste_address_invalid)
            onResult(false)
            return
        }
        if (wallets.any { it.watchedAddress == address }) {
            message = str(R.string.wvm_address_exists)
            onResult(false)
            return
        }
        val config = WatchWalletConfig(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank {
                str(R.string.wvm_default_address_label, shortenAddress(address))
            },
            scriptType = ScriptType.P2WSH,
            threshold = 1,
            publicKeys = emptyList(),
            watchedAddress = address
        )
        wallet?.close()
        wallet = null
        wallets = wallets + config
        store.wallets = wallets
        selectedId = config.id
        store.selectedId = config.id
        resetTransaction()
        message = null
        if (selectedChain != Chain.BTC) selectChain(Chain.BTC)
        open(config.id)
        onResult(true)
    }

    /** 手动添加任意已支持链的观察地址。 */
    fun addWatchedAddress(chain: Chain, raw: String, label: String, onResult: (Boolean) -> Unit) {
        if (chain == Chain.BTC) {
            importAddress(raw, label, onResult)
            return
        }
        val address = WatchAddressParser.normalize(chain, raw)
        if (address == null) {
            message = when (WatchAddressParser.rejectionOf(chain, raw)) {
                WatchAddressParser.Rejection.ZEC_SHIELDED ->
                    str(R.string.wvm_zec_shielded_unsupported)
                WatchAddressParser.Rejection.ZEC_UNIFIED ->
                    str(R.string.wvm_zec_unified_unsupported)
                WatchAddressParser.Rejection.ZEC_P2SH ->
                    str(R.string.wvm_zec_p2sh_unsupported)
                WatchAddressParser.Rejection.GENERIC ->
                    str(R.string.wvm_address_invalid, chain.displayName)
            }
            onResult(false)
            return
        }
        if (allChainAccounts.any {
                it.second.chain == chain && it.second.address.equals(address, ignoreCase = true)
            }
        ) {
            message = str(R.string.wvm_address_exists)
            onResult(false)
            return
        }
        val entry = ImportedAccount(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank {
                str(R.string.wvm_default_address_label, shortenAddress(address))
            },
            account = ChainAccount(chain, address, MANUAL_WATCH_PATH)
        )
        standaloneAccounts = standaloneAccounts + entry
        store.accounts = standaloneAccounts
        refreshPrices()
        message = null
        if (selectedChain != chain) selectChain(chain)
        focusedAddress = entry.account.address
        loadChain(chain)
        loadNetworkTotal(selectedNetwork)
        onResult(true)
    }

    private fun shortenAddress(address: String): String =
        if (address.length <= 18) address else "${address.take(10)}…${address.takeLast(6)}"

    /** 派生下一个收款地址，避免一次生成多个未使用地址。 */
    fun nextReceiveAddress() {
        val current = wallet ?: return
        val id = selectedId ?: return
        val next = receiveIndex + 1
        viewModelScope.launch {
            val address = withContext(Dispatchers.IO) {
                runCatching {
                    current.revealReceive(next)
                    current.receiveAddress(next)
                }.getOrNull()
            }
            if (wallet !== current || selectedId != id) return@launch
            if (address == null) {
                message = str(R.string.wvm_derive_address_failed)
                return@launch
            }
            receiveIndex = next
            store.setReceiveIndex(id, next)
            receiveAddress = address
        }
    }

    fun deleteWallet(id: String) {
        val removingSelected = id == selectedId
        wallets = wallets.filterNot { it.id == id }
        store.wallets = wallets
        if (!removingSelected) return
        wallet?.close()
        wallet = null
        resetTransaction()
        selectedId = wallets.firstOrNull()?.id
        store.selectedId = selectedId
        selectedId?.let(::open) ?: clearWalletSnapshot()
    }

    fun refresh() {
        loadLocal()
    }

    fun sync() {
        if (syncing || busy) return
        val token = openToken
        val endpoint = esploraUrl
        val revision = nodeRevision
        selectedWallet?.takeIf { it.isAddressOnly }?.let { config ->
            syncing = true
            message = null
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val address = config.watchedAddress.orEmpty()
                        coroutineScope {
                            val balance = async {
                                EsploraAddress.balanceSat(endpoint, address)
                            }
                            val history = async {
                                EsploraAddress.transactions(endpoint, address)
                            }
                            AddressSnapshot(balance.await(), history.await())
                        }
                    }
                }
                if (token != openToken || revision != nodeRevision) return@launch
                result.onSuccess {
                    balanceSat = it.balance
                    transactions = it.transactions
                    receiveAddress = config.watchedAddress
                    lastSynced = System.currentTimeMillis()
                }.onFailure {
                    balanceSat = null
                    transactions = emptyList()
                    lastSynced = null
                    message = str(R.string.wvm_sync_failed, it.message ?: "")
                }
                syncing = false
            }
            return
        }
        val current = wallet ?: return
        syncing = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { current.sync(endpoint) }
            }
            if (token != openToken || revision != nodeRevision) return@launch
            result.onSuccess {
                loadLocal(syncedAt = System.currentTimeMillis())
            }.onFailure {
                message = str(R.string.wvm_sync_failed, it.message ?: "")
            }
            syncing = false
        }
    }

    /** 独立地址详情页：地址余额（含 mempool）。 */
    var addressBalanceSat by mutableStateOf<Long?>(null)
        private set

    /** 独立地址详情页：地址交易历史。 */
    var addressTxs by mutableStateOf<List<WatchTx>>(emptyList())
        private set

    /** 独立地址详情页：同步中标记。 */
    var addressSyncing by mutableStateOf(false)
        private set

    private var addressJob: kotlinx.coroutines.Job? = null
    private var syncingAddress: String? = null

    /** 拉取单个观察地址的余额与交易（BTC 独立种子地址详情页用）。 */
    fun syncAddress(address: String) {
        if (addressSyncing && syncingAddress == address) return
        if (syncingAddress != address) clearAddressSnapshot()
        syncingAddress = address
        val endpoint = esploraUrl
        addressSyncing = true
        addressJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    coroutineScope {
                        val balance = async {
                            EsploraAddress.balanceSat(endpoint, address)
                        }
                        val history = async {
                            EsploraAddress.transactions(endpoint, address)
                        }
                        AddressSnapshot(balance.await(), history.await())
                    }
                }
            }
            result.onSuccess {
                addressBalanceSat = it.balance
                addressTxs = it.transactions
            }.onFailure {
                addressBalanceSat = null
                addressTxs = emptyList()
                message = str(R.string.wvm_sync_failed, it.message ?: "")
            }
            addressSyncing = false
        }
    }

    /** 独立地址余额的 USDT 估算；无价格或余额未加载时为 null。 */
    fun addressUsdtValue(): String? {
        val version = pricesVersion
        val usd = FiatPrice.cached(Chain.BTC) ?: return null
        val balance = addressBalanceSat ?: return null
        val value = balance / 1e8 * usd
        if (value <= 0.0) return null
        return if (value >= 0.01) {
            String.format(java.util.Locale.US, "%,.2f", value)
        } else {
            String.format(java.util.Locale.US, "%,.6f", value)
        }
    }

    /** 离开地址详情页时清空快照，避免串址展示。 */
    fun clearAddressSnapshot() {
        addressJob?.cancel()
        syncingAddress = null
        addressBalanceSat = null
        addressTxs = emptyList()
        addressSyncing = false
    }

    fun fetchFeeRate(onRate: (Long) -> Unit = {}) {
        if (selectedWallet == null) return
        val endpoint = esploraUrl
        val request = ++feeRequest
        viewModelScope.launch {
            val rate = withContext(Dispatchers.IO) {
                runCatching { EsploraAddress.feeRateSatPerVb(endpoint) }.getOrNull()
            }
            if (request != feeRequest) return@launch
            suggestedFeeRate = rate
            if (rate != null) onRate(rate)
            message = if (rate == null) str(R.string.wvm_fetch_fee_failed)
                else str(R.string.wvm_fee_rate, rate)
        }
    }

    fun buildPsbt(
        recipient: String,
        amountBtc: String,
        feeRateText: String,
        onResult: (Boolean) -> Unit
    ) {
        val current = wallet
        val token = openToken
        val addressOnly = selectedWallet?.takeIf { it.isAddressOnly }
        if (current == null && addressOnly == null) {
            message = str(R.string.wvm_create_wallet_first)
            onResult(false)
            return
        }
        val amountSat = UtxoRpc.parseUnits(amountBtc, 8)
        if (recipient.isBlank() || amountSat == null || amountSat <= 0) {
            message = str(R.string.wvm_invalid_recipient_amount)
            onResult(false)
            return
        }
        val feeRate = BtcFeeRate.parse(feeRateText)
        if (feeRate == null) {
            message = str(R.string.watch_invalid_btc_fee_rate)
            onResult(false)
            return
        }
        val endpoint = esploraUrl
        val revision = nodeRevision
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (current != null) {
                        current.buildPsbt(recipient.trim(), amountSat, feeRate)
                    } else {
                        buildAddressPsbt(
                            endpoint,
                            addressOnly?.watchedAddress.orEmpty(),
                            recipient.trim(),
                            amountSat,
                            feeRate
                        )
                    }
                }
            }
            busy = false
            if (token != openToken || revision != nodeRevision) {
                onResult(false)
                return@launch
            }
            result.onSuccess {
                unsignedPsbt = it
                txHex = null
                txid = null
                mergeNotice = null
            }.onFailure { message = it.message ?: str(R.string.wvm_build_tx_failed) }
            onResult(result.isSuccess)
        }
    }

    private suspend fun buildAddressPsbt(
        endpoint: String,
        address: String,
        recipient: String,
        amountSat: Long,
        feeRate: Long
    ): String = coroutineScope {
        val utxos = EsploraAddress.utxos(endpoint, address)
        val txids = utxos.map { it.txid }.distinct()
        val previous = txids.chunked(RPC_PARALLEL).flatMap { chunk ->
            chunk.map { txid ->
                async(Dispatchers.IO) {
                    txid to EsploraAddress.transactionHex(endpoint, txid)
                }
            }.awaitAll()
        }.toMap()
        return@coroutineScope AddressPsbtBuilder.build(
            watchedAddress = address,
            utxos = utxos,
            previousTransactions = previous,
            recipient = recipient,
            amountSat = amountSat,
            feeRateSatPerVb = feeRate
        )
    }

    /** 合并冷端返回的签名 PSBT；签名足够时完成并生成广播交易。 */
    fun mergeSigned(signedPsbt: String, onResult: (Boolean) -> Unit) {
        val current = wallet
        val token = openToken
        val addressOnly = selectedWallet?.takeIf { it.isAddressOnly }
        if (current == null && addressOnly == null) {
            message = str(R.string.wvm_create_wallet_first)
            onResult(false)
            return
        }
        val base = unsignedPsbt
        if (base == null) {
            // 无基线时无法确认签名对象，要求先构造或扫描未签名 PSBT。
            message = str(R.string.wvm_unsigned_required)
            onResult(false)
            return
        }
        if (busy) return
        busy = true
        message = null
        mergeNotice = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val combined = current?.combine(base, signedPsbt)
                        ?: PsbtOps.combine(base, signedPsbt)
                    val hex = current?.let {
                        runCatching { it.extractTransaction(it.finalize(combined)) }.getOrNull()
                    } ?: PsbtOps.finalizeAndExtract(combined)
                    MergeOutcome(
                        combined = combined,
                        txHex = hex,
                        txid = hex?.let { current?.txidOf(it) ?: PsbtOps.txidOfTransactionHex(it) }
                    )
                }
            }
            busy = false
            if (token != openToken) {
                onResult(false)
                return@launch
            }
            result.onSuccess { outcome ->
                unsignedPsbt = outcome.combined
                txHex = outcome.txHex
                txid = outcome.txid
                mergeNotice = if (outcome.txHex != null) {
                    str(R.string.wvm_signatures_complete)
                } else {
                    str(R.string.wvm_signatures_partial)
                }
                onResult(true)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_merge_failed)
                onResult(false)
            }
        }
    }

    fun broadcast(onResult: (Boolean) -> Unit) {
        val hex = txHex ?: run {
            onResult(false)
            return
        }
        val endpoint = esploraUrl
        val current = wallet
        val token = openToken
        val addressOnly = selectedWallet?.takeIf { it.isAddressOnly }
        if (current == null && addressOnly == null) {
            onResult(false)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (current != null) {
                        current.broadcast(endpoint, hex)
                    } else {
                        EsploraAddress.broadcast(endpoint, hex)
                    }
                }
            }
            busy = false
            if (token != openToken) {
                onResult(result.isSuccess)
                return@launch
            }
            result.onSuccess {
                val hash = txid
                message = if (hash.isNullOrBlank()) {
                    str(R.string.wvm_broadcast_success)
                } else {
                    str(R.string.wvm_broadcast_success_txid, hash)
                }
                // 广播成功后清空已签交易，避免重复广播；txid 已写入提示。
                txHex = null
                unsignedPsbt = null
                txid = null
                mergeNotice = null
                if (current != null) loadLocal() else sync()
            }.onFailure {
                message = str(R.string.wvm_broadcast_failed, it.message ?: "")
            }
            onResult(result.isSuccess)
        }
    }

    // ---- 多链账户 ----

    /** 当前地址详情页聚焦的账户；为空时各链仍使用第一个账户。 */
    private var focusedAddress by mutableStateOf<String?>(null)

    val focusedAccount: ChainAccount?
        get() = focusedAddress?.let { address ->
            allChainAccounts.firstOrNull {
                it.second.chain == selectedChain && it.second.address == address
            }?.second
        }

    /** 优先返回地址详情页选中的账户，否则回退到该链第一个账户。 */
    fun accountFor(chain: Chain): ChainAccount? =
        accountsFor(chain).firstOrNull {
            chain == selectedChain && it.second.address == focusedAddress
        }?.second ?: accountsFor(chain).firstOrNull()?.second

    fun clearFocusedAccount() {
        focusedAddress = null
    }

    /** 进入非 BTC 地址详情页时锁定账户，避免误用同链其他地址。 */
    fun focusAccount(account: ChainAccount) {
        if (selectedChain != account.chain) selectChain(account.chain)
        focusedAddress = account.address
        loadChain(account.chain)
    }

    private fun evmAccount(): ChainAccount? = accountFor(Chain.EVM)

    private fun tronAccount(): ChainAccount? = accountFor(Chain.TRON)

    private fun solanaAccount(): ChainAccount? = accountFor(Chain.SOLANA)

    private fun cosmosAccount(): ChainAccount? = accountFor(Chain.COSMOS)

    private fun xrpAccount(): ChainAccount? = accountFor(Chain.XRP)

    private fun tonAccount(): ChainAccount? = accountFor(Chain.TON)

    private fun networkFor(chain: Chain): NetworkDescriptor =
        if (chain == selectedChain) selectedNetwork else NetworkCatalog.all.first { it.chain == chain }

    private fun balanceFor(chain: Chain): BigInteger =
        networkBalance(networkFor(chain), false) ?: BigInteger.ZERO

    /** 未查询或失败的余额保持未知，零余额只在节点确认后展示。 */
    fun networkBalance(network: NetworkDescriptor, total: Boolean): BigInteger? {
        if (total) return totals[totalQuery(network)]?.amount
        val address = accountFor(network.chain)?.address ?: return null
        return balances[detailQuery(network, address)]
    }

    /** 网络二级页余额的 USDT 估算；[total] 与 [networkBalance] 一致。 */
    fun networkUsdtValue(network: NetworkDescriptor, total: Boolean): String? {
        // 读取价格版本，价格到达后触发重组。
        val version = pricesVersion
        val usd = FiatPrice.cached(network) ?: return null
        val decimals = DECIMALS[network.chain] ?: return null
        val raw = networkBalance(network, total) ?: return null
        val amount = java.math.BigDecimal(raw, decimals).toDouble()
        val value = amount * usd
        return if (value >= 0.01) {
            String.format(java.util.Locale.US, "%,.2f", value)
        } else {
            String.format(java.util.Locale.US, "%,.6f", value)
        }
    }

    /** 各链主币种最小单位到整单位的换算精度。 */
    private val DECIMALS = mapOf(
        Chain.BTC to 8, Chain.EVM to 18, Chain.TRON to 6, Chain.SOLANA to 9,
        Chain.COSMOS to 6, Chain.XRP to 6, Chain.TON to 9,
        Chain.LTC to 8, Chain.DOGE to 8, Chain.BCH to 8, Chain.ZEC to 8
    ) + AccountChainRpcSupport.chains.associateWith(AccountChainRpcSupport::decimals)

    /** 余额整单位数值；USDT 换算用。 */
    private fun balanceDecimal(chain: Chain): Double? {
        if (chain == Chain.XMR) {
            val info = moneroInfo ?: return null
            return java.math.BigDecimal(info.balance, 12).toDouble()
        }
        val decimals = DECIMALS[chain] ?: return null
        val raw = if (chain == Chain.BTC) BigInteger.valueOf(balanceSat ?: return null)
        else networkBalance(networkFor(chain), true) ?: balanceFor(chain)
        return java.math.BigDecimal(raw, decimals).toDouble()
    }

    /** 价格缓存版本号；价格到达后递增以触发界面刷新。 */
    var pricesVersion by mutableIntStateOf(0)
        private set

    /** 链主币种的美元价缓存查询；未取到为 null。 */
    fun usdPrice(chain: Chain): Double? = FiatPrice.cached(chain)

    /** 刷新价格缓存；网络失败静默。 */
    fun refreshPrices() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    FiatPrice.refresh(setOf(Chain.BTC) + allChainAccounts.map { it.second.chain })
                    tokens.filter { it.chainId != Chain.EVM.id || it.network == "EVM:1" }.groupBy { it.chainId }.forEach { (chainId, list) ->
                        val chain = Chain.entries.firstOrNull { it.id == chainId }
                            ?: return@forEach
                        FiatPrice.refreshTokens(chain, list.map { it.contract }.toSet())
                    }
                }
            }
            pricesVersion++
        }
    }

    /** 代币余额的 USDT 换算文本；无价格时为 null。 */
    fun tokenUsdtValue(token: WatchToken, raw: java.math.BigInteger): String? {
        val version = pricesVersion
        val chain = Chain.entries.firstOrNull { it.id == token.chainId } ?: return null
        if (chain == Chain.EVM && token.network != "EVM:1") return null
        val usd = FiatPrice.tokenCached(chain, token.contract) ?: return null
        val amount = java.math.BigDecimal(raw, token.decimals).toDouble()
        val value = amount * usd
        if (value <= 0.0) return null
        return if (value >= 0.01) {
            String.format(java.util.Locale.US, "%,.2f", value)
        } else {
            String.format(java.util.Locale.US, "%,.6f", value)
        }
    }

    /** 余额换算为 USDT 的展示文本；无价格时为 null。 */
    fun usdtValue(chain: Chain): String? {
        val version = pricesVersion
        val usd = FiatPrice.cached(chain) ?: return null
        val value = (balanceDecimal(chain) ?: return null) * usd
        return if (value >= 0.01) {
            String.format(java.util.Locale.US, "%,.2f", value)
        } else {
            String.format(java.util.Locale.US, "%,.6f", value)
        }
    }

    /**
     * 观察端总资产（USDT 估算）。
     *
     * 仅统计已知价格且有余额的链；任一价格缺失时跳过该链，宁少不多。
     */
    fun totalUsdtValue(): String? {
        // 读取价格版本以在价格到达后触发重组
        val version = pricesVersion
        val loadedNetworks = (totals.keys + balances.keys).map { it.network }.toSet()
        var total = BigDecimal.ZERO
        for (key in loadedNetworks + setOf(Chain.BTC.id, Chain.XMR.id)) {
            val network = NetworkCatalog.byKey(key) ?: continue
            val price = FiatPrice.cached(network) ?: continue
            val chain = network.chain
            val amount = when (chain) {
                Chain.BTC -> BigDecimal.valueOf(balanceSat ?: continue, 8)
                Chain.XMR -> BigDecimal(moneroInfo?.balance ?: continue, 12)
                else -> {
                    val raw = networkBalance(network, true) ?: networkBalance(network, false) ?: continue
                    BigDecimal(raw, DECIMALS[chain] ?: continue)
                }
            }
            if (amount.signum() > 0) total += amount * BigDecimal.valueOf(price)
        }
        if (total.signum() == 0) return null
        return String.format(java.util.Locale.US, "%,.2f", total)
    }

    /** 指定网络的 EVM 节点：用户设置过覆盖节点则用它，否则用该网络的默认节点。 */
    fun evmRpcFor(network: NetworkDescriptor = selectedNetwork): String =
        evmRpc.ifBlank {
            network.rpcUrl ?: NetworkCatalog.byKey("EVM:1")?.rpcUrl.orEmpty()
        }

    fun endpointFor(chain: Chain): String = when (chain) {
        Chain.EVM -> evmRpcFor()
        Chain.TRON -> tronApi
        Chain.SOLANA -> solanaRpc
        Chain.COSMOS -> cosmosRest
        Chain.XRP -> xrpRpc
        Chain.TON -> tonApi
        Chain.LTC -> "https://litecoinspace.org/api"
        Chain.DOGE -> "https://api.blockcypher.com/v1/doge/main"
        Chain.BCH -> "https://api.blockchair.com/bitcoin-cash"
        Chain.ZEC -> "https://api.blockchair.com/zcash"
        in AccountChainRpcSupport.chains -> AccountChainRpcSupport.endpoint(chain)
        else -> ""
    }

    fun loadChain(chain: Chain = selectedChain) {
        if (chain != selectedChain) return
        when (chain) {
            Chain.EVM -> refreshEvm()
            Chain.TRON -> refreshTron()
            Chain.SOLANA, Chain.COSMOS, Chain.XRP, Chain.TON,
            Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC,
            in AccountChainRpcSupport.chains -> refreshNative(chain)
            Chain.XMR -> {
                refreshMonero()
                refreshPrices()
            }
            else -> Unit
        }
    }

    /** Monero 账户是否有已保存的 view key（仅影响余额观察，不涉及花费权限）。 */
    fun hasMoneroViewKey(): Boolean {
        val account = accountFor(Chain.XMR) ?: return false
        return moneroKeys.has(account.address)
    }

    /** 导入 view key 并立即查询；view key 经 Keystore AES-GCM 加密后落盘。 */
    fun importMoneroViewKey(viewKeyHex: String, onResult: (Boolean) -> Unit) {
        val account = accountFor(Chain.XMR) ?: run {
            message = str(R.string.wvm_account_not_found_chain, Chain.XMR.displayName)
            onResult(false)
            return
        }
        val normalized = viewKeyHex.trim().lowercase().removePrefix("0x")
        if (!normalized.matches(Regex("[0-9a-f]{64}"))) {
            message = str(R.string.wvm_monero_viewkey_invalid)
            onResult(false)
            return
        }
        closeMoneroWallet()
        moneroKeys.put(account.address, normalized).let { stored ->
            if (!stored) {
                message = str(R.string.wvm_monero_viewkey_store_failed)
                onResult(false)
                return
            }
        }
        moneroKeyVersion++
        clearMoneroSnapshot()
        refreshMonero()
        refreshPrices()
        onResult(true)
    }

    fun removeMoneroViewKey() {
        closeMoneroWallet()
        accountFor(Chain.XMR)?.let { moneroKeys.remove(it.address) }
        clearMoneroSnapshot()
        moneroKeyVersion++
    }

    private fun clearMoneroSnapshot() {
        moneroJob?.cancel()
        moneroLoading = false
        moneroAddress = null
        moneroSnapshot = null
        moneroTxs = emptyList()
        moneroUpdatedAt = 0L
        moneroError = null
    }

    /** 公共 LWS 只读查询余额与历史；view key 通过请求体发送，需在 UI 明示。 */
    fun refreshMonero() {
        val account = accountFor(Chain.XMR) ?: return
        if (account.address != moneroAddress) clearMoneroSnapshot()
        if (moneroLoading) return
        val viewKey = moneroKeys.get(account.address) ?: return
        moneroAddress = account.address
        moneroLoading = true
        val endpoint = moneroLwsUrl
        moneroJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val info = MoneroLws.addressInfo(endpoint, account.address, viewKey)
                    val txs = runCatching {
                        MoneroLws.addressTxs(endpoint, account.address, viewKey)
                    }.getOrDefault(emptyList())
                    info to txs
                }
            }
            moneroLoading = false
            result.onSuccess {
                moneroSnapshot = it.first
                moneroTxs = it.second
                moneroUpdatedAt = System.currentTimeMillis()
                moneroError = null
            }.onFailure {
                val text = it.message ?: str(R.string.wvm_monero_lws_failed, "")
                moneroError = text
                message = text
            }
        }
    }

    // ---- Monero wallet2 离线构造与广播 ----

    /** 更新 monerod 节点；离线构造交易需要本地扫描区块。 */
    fun updateMoneroNode(url: String) {
        val normalized = url.trim().trimEnd('/')
        if (normalized.isNotEmpty() && !normalized.startsWith("https://")) {
            message = str(R.string.wvm_monero_node_https)
            return
        }
        store.moneroNodeUrl = normalized
        moneroNodeUrl = store.moneroNodeUrl
        closeMoneroWallet()
        message = str(R.string.wvm_monero_node_saved)
    }

    fun moneroRestoreHeight(): Long {
        val account = accountFor(Chain.XMR) ?: return 0L
        return store.moneroRestoreHeight(account.address)
    }

    private fun closeMoneroWallet() {
        // 同步在原生层阻塞执行；此时关闭会导致 use-after-free，延后到同步结束。
        if (moneroSyncing) {
            moneroClosePending = true
            return
        }
        moneroWallet?.close()
        moneroWallet = null
        moneroWalletAddress = null
    }

    private fun openMoneroWallet(
        restoreHeight: Long,
        allowDuringSync: Boolean = false
    ): MoneroWatchWallet {
        if (moneroSyncing && !allowDuringSync) error(str(R.string.wvm_monero_busy))
        val account = accountFor(Chain.XMR)
            ?: error(str(R.string.wvm_account_not_found_chain, Chain.XMR.displayName))
        moneroWallet?.let { existing ->
            if (moneroWalletAddress == account.address) return existing
            closeMoneroWallet()
        }
        if (!MoneroNative.isAvailable()) error(str(R.string.wvm_monero_native_missing))
        val viewKey = moneroKeys.get(account.address) ?: error(str(R.string.wvm_monero_viewkey_missing))
        val password = moneroPasswords.ensure(account.address)
        // 每个地址独立目录，避免不同观察账户覆盖 wallet2 缓存。
        val workDir = File(
            File(getApplication<Application>().filesDir, "monero-wallet2"),
            account.address
        ).apply { mkdirs() }
        val wallet = try {
            MoneroWatchWallet.watchOnly(
                MoneroNetwork.MAINNET,
                account.address,
                viewKey,
                password,
                workDir.absolutePath,
                store.moneroRestoreHeight(account.address)
            )
        } finally {
            password.fill(0)
        }
        if (!wallet.setDaemon(moneroNodeUrl, trusted = false)) {
            wallet.close()
            error(str(R.string.wvm_monero_sync_failed))
        }
        if (restoreHeight > 0) store.setMoneroRestoreHeight(account.address, restoreHeight)
        moneroWallet = wallet
        moneroWalletAddress = account.address
        return wallet
    }

    /** 同步 Monero 观察钱包；首次同步耗时取决于恢复高度。 */
    fun syncMoneroWallet(restoreHeight: Long, onResult: (Boolean) -> Unit = {}) {
        if (moneroSyncing) return
        moneroSyncing = true
        moneroSendError = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { openMoneroWallet(restoreHeight, allowDuringSync = true).sync() }
            }
            moneroSyncing = false
            if (moneroClosePending) {
                moneroClosePending = false
                closeMoneroWallet()
            }
            result.onSuccess { moneroSyncHeight = it }.onFailure {
                moneroSendError = it.message ?: str(R.string.wvm_monero_sync_failed)
                message = moneroSendError
            }
            onResult(result.isSuccess)
        }
    }

    /** 构造未签名 RingCT 交易集并生成冷端二维码。 */
    fun buildMoneroUnsigned(
        address: String,
        amountText: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        if (moneroBuilding) return
        val account = accountFor(Chain.XMR) ?: run {
            message = str(R.string.wvm_account_not_found_chain, Chain.XMR.displayName)
            onResult(false)
            return
        }
        val destination = address.trim()
        if (!MoneroAddress.isValid(destination, MoneroNetwork.MAINNET)) {
            moneroSendError = str(R.string.wvm_monero_destination_invalid)
            onResult(false)
            return
        }
        if (MoneroAddress.decode(destination)?.type == MoneroAddressType.INTEGRATED) {
            moneroSendError = str(R.string.wvm_monero_integrated_unsupported)
            onResult(false)
            return
        }
        val amount = runCatching {
            BigDecimal(amountText.trim()).movePointRight(12).toBigIntegerExact()
        }.getOrNull()?.takeIf { it.signum() > 0 && it.bitLength() < 63 }?.toLong()
        if (amount == null) {
            moneroSendError = str(R.string.wvm_monero_amount_invalid)
            onResult(false)
            return
        }
        moneroBuilding = true
        moneroSendError = null
        moneroUnsignedQr = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val wallet = moneroWallet ?: openMoneroWallet(0)
                    val unsigned = wallet.createTransfer(listOf(destination to amount))
                    MoneroQr.encodeUnsigned(account.address, unsigned)
                }
            }
            moneroBuilding = false
            result.onSuccess { moneroUnsignedQr = it }.onFailure {
                moneroSendError = it.message ?: str(R.string.wvm_monero_build_failed)
                message = moneroSendError
            }
            onResult(result.isSuccess)
        }
    }

    fun clearMoneroUnsigned() {
        moneroUnsignedQr = null
    }

    /** 扫描冷端 GVM2 结果并广播其中的原始交易。 */
    fun broadcastMoneroSigned(text: String, onResult: (Boolean) -> Unit = {}) {
        val signed = MoneroQr.decodeSigned(text.trim())
        if (signed == null || signed.raw.isEmpty()) {
            moneroSendError = str(R.string.wvm_monero_signed_invalid)
            onResult(false)
            return
        }
        if (moneroBroadcasting) return
        moneroBroadcasting = true
        moneroSendError = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { signed.raw.map { MoneroDaemon.broadcast(moneroNodeUrl, it) } }
            }
            moneroBroadcasting = false
            result.onSuccess { ids ->
                moneroUnsignedQr = null
                message = str(R.string.wvm_monero_broadcast_ok, ids.joinToString(", "))
            }.onFailure {
                moneroSendError = it.message ?: str(R.string.wvm_monero_broadcast_failed)
                message = moneroSendError
            }
            onResult(result.isSuccess)
        }
    }

    /** 切换地址时取消旧任务，同一地址刷新去重。所有状态写回均在主线程。 */
    private fun <T> refreshDetail(
        account: ChainAccount,
        query: suspend (BalanceQuery) -> T,
        apply: (T) -> BigInteger
    ) {
        val network = selectedNetwork
        if (account.chain != network.chain) return
        val key = detailQuery(network, account.address)
        if (pendingBalance == key) return
        balanceJob?.cancel()
        if (lastDetail != key) {
            evmTokenBalances = emptyMap()
            tronTokenBalances = emptyMap()
            tronState = null
            tronPermissions = null
            tronDelegations = emptyList()
            lastDetail = key
        }
        pendingBalance = key
        balanceJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { query(key) } }
            pendingBalance = null
            if (network != selectedNetwork || accountFor(network.chain)?.address != account.address ||
                detailQuery(network, account.address) != key
            ) return@launch
            result.onSuccess {
                balances = balances + (key to apply(it))
            }.onFailure {
                balances = balances - key
                message = str(R.string.wvm_query_failed_chain, network.displayName, it.message.orEmpty())
            }
        }
    }

    private fun refreshNative(chain: Chain) {
        val account = accountFor(chain) ?: return
        val network = selectedNetwork
        refreshDetail(account, { nativeBalance(network, account, it.endpoint) }) { it }
    }

    private fun refreshEvm() {
        val account = evmAccount() ?: return
        val network = selectedNetwork
        val keys = tokens.filter { it.chainId == Chain.EVM.id && it.network == network.networkKey }
        refreshDetail(account, { key ->
            EvmRpc.verifyNetwork(key.endpoint, network.evmChainId)
            coroutineScope {
                val balance = async { EvmRpc.balance(key.endpoint, account.address) }
                val tokenBalances = async { evmTokenBalances(account.address, key.endpoint, keys) }
                balance.await() to tokenBalances.await()
            }
        }) {
            evmTokenBalances = it.second
            it.first
        }
    }

    private suspend fun evmTokenBalances(
        address: String, endpoint: String, keys: List<WatchToken>
    ): Map<String, BigInteger> = coroutineScope {
        keys.chunked(RPC_PARALLEL).flatMap { chunk ->
            chunk.map { token ->
                async(Dispatchers.IO) {
                    token.contract to runCatching {
                        val data = "0x70a08231" +
                            address.removePrefix("0x").padStart(64, '0')
                        val response = EvmRpc.call(endpoint, token.contract, data)
                        EvmRpc.parseQuantity(response.optString("result")) ?: BigInteger.ZERO
                    }.getOrDefault(BigInteger.ZERO)
                }
            }.awaitAll()
        }.toMap()
    }

    private fun refreshTron() {
        val account = tronAccount() ?: return
        refreshTronWitnesses()
        refreshDetail(account, {
            coroutineScope {
                val info = async { TronRpc.account(tronApi, account.address) }
                val resource = async {
                    runCatching {
                        TronRpc.accountResource(tronApi, account.address)
                    }.getOrDefault(JSONObject())
                }
                val balances = async { tronTokenBalances(account.address) }
                val delegations = async {
                    runCatching {
                        parseTronDelegations(account.address)
                    }.getOrDefault(emptyList())
                }
                val infoValue = info.await()
                TronSnapshot(
                    balance = BigInteger.valueOf(infoValue.optLong("balance", 0L)),
                    tokens = balances.await(),
                    state = parseTronState(infoValue, resource.await()),
                    permissions = parseTronPermissions(infoValue, account.address),
                    delegations = delegations.await()
                )
            }
        }) {
            tronTokenBalances = it.tokens
            tronState = it.state
            tronPermissions = it.permissions
            tronDelegations = it.delegations
            it.balance
        }
    }

    private suspend fun tronTokenBalances(address: String): Map<String, BigInteger> = coroutineScope {
        val keys = tokens.filter { it.chainId == Chain.TRON.id }
        keys.chunked(RPC_PARALLEL).flatMap { chunk ->
            chunk.map { token ->
                async(Dispatchers.IO) {
                    token.contract to runCatching {
                        TronRpc.trc20Balance(tronApi, address, token.contract)
                    }.getOrDefault(BigInteger.ZERO)
                }
            }.awaitAll()
        }.toMap()
    }

    /** 超级代表列表变动缓慢，缓存五分钟，避免频繁触发节点限流。 */
    private fun refreshTronWitnesses() {
        val now = System.currentTimeMillis()
        if (tronWitnesses.isNotEmpty() && now - tronWitnessesAt < WITNESS_CACHE_MS) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = TronWitnesses.parse(
                        TronRpc.listWitnesses(tronApi).toString()
                    )
                    val names = tronWitnessNames ?: runCatching {
                        TronRpc.witnessNames()
                    }.getOrDefault(emptyMap()).also {
                        if (it.isNotEmpty()) tronWitnessNames = it
                    }
                    TronWitnesses.topByApy(TronWitnesses.applyNames(parsed, names))
                }
            }
            result.onSuccess {
                if (it.isNotEmpty()) {
                    tronWitnesses = it
                    tronWitnessesAt = System.currentTimeMillis()
                }
            }.onFailure {
                if (tronWitnesses.isEmpty()) {
                    message = str(R.string.wvm_tron_witness_failed)
                }
            }
        }
    }

    /** 代理明细：toAccounts 仅给出接收方，并行读取带宽/能量额度与到期时间。 */
    private suspend fun parseTronDelegations(owner: String): List<TronDelegation> = coroutineScope {
        val index = TronRpc.delegatedResourceIndexV2(tronApi, owner)
        val accounts = index.optJSONArray("toAccounts") ?: return@coroutineScope emptyList()
        val receivers = (0 until accounts.length()).mapNotNull { position ->
            runCatching {
                TronRpc.normalizeBase58(accounts.optString(position))
            }.getOrNull()
        }
        receivers.chunked(RPC_PARALLEL).flatMap { chunk ->
            chunk.map { receiver ->
                async(Dispatchers.IO) {
                    runCatching {
                        tronDelegation(owner, receiver)
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun tronDelegation(owner: String, receiver: String): TronDelegation? {
        val detail = TronRpc.delegatedResourceV2(tronApi, owner, receiver)
        val entries = detail.optJSONArray("delegatedResource") ?: return null
        var bandwidth = 0L
        var energy = 0L
        var bandwidthExpire = 0L
        var energyExpire = 0L
        for (position in 0 until entries.length()) {
            val entry = entries.optJSONObject(position) ?: continue
            val bandwidthAmount = entry.optLong("frozen_balance_for_bandwidth", 0L)
            val energyAmount = entry.optLong("frozen_balance_for_energy", 0L)
            if (bandwidthAmount > 0) {
                bandwidth += bandwidthAmount
                bandwidthExpire = maxOf(
                    bandwidthExpire,
                    entry.optLong("expire_time_for_bandwidth", 0L)
                )
            }
            if (energyAmount > 0) {
                energy += energyAmount
                energyExpire = maxOf(
                    energyExpire,
                    entry.optLong("expire_time_for_energy", 0L)
                )
            }
        }
        if (bandwidth <= 0 && energy <= 0) return null
        return TronDelegation(
            receiver = receiver,
            bandwidthSun = bandwidth,
            energySun = energy,
            bandwidthExpire = bandwidthExpire,
            energyExpire = energyExpire
        )
    }

    /** 按已有代理记录回收资源，金额取链上额度，无需用户填写。 */
    fun reclaimTronDelegation(
        delegation: TronDelegation,
        resource: String,
        onResult: (String?) -> Unit = {}
    ) {
        val sun = if (resource == "ENERGY") delegation.energySun else delegation.bandwidthSun
        if (sun <= 0) {
            message = str(R.string.wvm_tron_nothing_to_reclaim)
            onResult(null)
            return
        }
        buildTronAction(
            action = "undelegate",
            amountText = TronRpc.formatSun(BigInteger.valueOf(sun)),
            resource = resource,
            receiver = delegation.receiver,
            onResult = onResult
        )
    }

    private fun parseTronState(info: JSONObject, resource: JSONObject): TronState {
        var frozenBandwidth = 0L
        var frozenEnergy = 0L
        info.optJSONArray("frozenV2")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val amount = item.optLong("amount", 0L)
                if (item.optString("type", "BANDWIDTH") == "ENERGY") {
                    frozenEnergy += amount
                } else {
                    frozenBandwidth += amount
                }
            }
        }
        val votes = mutableListOf<Pair<String, Long>>()
        var voteCount = 0L
        info.optJSONArray("votes")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val count = item.optLong("vote_count", 0L)
                val address = runCatching {
                    TronRpc.base58Address(item.optString("vote_address"))
                }.getOrDefault(item.optString("vote_address"))
                votes += address to count
                voteCount += count
            }
        }
        val bandwidth = (resource.optLong("freeNetLimit", 0L) - resource.optLong("freeNetUsed", 0L))
            .coerceAtLeast(0L) +
            (resource.optLong("NetLimit", 0L) - resource.optLong("NetUsed", 0L)).coerceAtLeast(0L)
        val energy = (resource.optLong("EnergyLimit", 0L) - resource.optLong("EnergyUsed", 0L))
            .coerceAtLeast(0L)
        val activePermission = info.optJSONArray("active_permission")?.optJSONObject(0)
        return TronState(
            bandwidth = bandwidth,
            energy = energy,
            frozenBandwidth = frozenBandwidth,
            frozenEnergy = frozenEnergy,
            rewards = info.optLong("reward", 0L),
            voteCount = voteCount,
            votes = votes,
            ownerThreshold = info.optJSONObject("owner_permission")?.optInt("threshold", 1) ?: 1,
            ownerKeyCount = info.optJSONObject("owner_permission")
                ?.optJSONArray("keys")?.length() ?: 0,
            activeThreshold = activePermission?.optInt("threshold", 1) ?: 1,
            activeKeyCount = activePermission?.optJSONArray("keys")?.length() ?: 0,
            activePermissionId = activePermission?.optInt("id", 2) ?: 2
        )
    }

    /** 链上 owner 与 active 权限；账户未激活时返回 null。 */
    private fun parseTronPermissions(info: JSONObject, ownerAddress: String): TronPermissions? {
        val ownerObject = info.optJSONObject("owner_permission") ?: return null
        val owner = parseTronPermission(ownerObject, TronPermission.TYPE_OWNER, 0, "owner")
        val actives = mutableListOf<TronPermissionDraft>()
        info.optJSONArray("active_permission")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                actives += parseTronPermission(item, TronPermission.TYPE_ACTIVE, index + 2, "active")
            }
        }
        if (actives.isEmpty()) {
            actives += TronPermissionDraft(
                type = TronPermission.TYPE_ACTIVE,
                id = 2,
                name = "active",
                threshold = 1,
                parentId = 0,
                operations = TronPermission.DEFAULT_ACTIVE_OPERATIONS,
                keys = listOf(TronPermissionKey(ownerAddress, 1))
            )
        }
        return TronPermissions(owner, actives)
    }

    private fun parseTronPermission(
        obj: JSONObject,
        type: Int,
        fallbackId: Int,
        fallbackName: String
    ): TronPermissionDraft {
        val keys = mutableListOf<TronPermissionKey>()
        obj.optJSONArray("keys")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val raw = item.optString("address")
                val address = runCatching { TronRpc.normalizeBase58(raw) }.getOrDefault(raw)
                keys += TronPermissionKey(address, item.optInt("weight", 1))
            }
        }
        val operations = obj.optString("operations")
        return TronPermissionDraft(
            type = type,
            id = obj.optInt("id", fallbackId),
            name = obj.optString("permission_name").ifBlank { fallbackName },
            threshold = obj.optInt("threshold", 1),
            parentId = obj.optInt("parent_id", 0),
            operations = if (type == TronPermission.TYPE_ACTIVE) {
                TronPermission.normalizeActiveOperations(operations)
            } else {
                operations
            },
            keys = keys
        )
    }

    /** 构造账户权限变更交易并进入签名队列。 */
    fun buildTronPermissionUpdate(
        owner: TronPermissionDraft,
        actives: List<TronPermissionDraft>,
        onResult: (String?) -> Unit
    ) {
        val account = tronAccount() ?: run {
            message = str(R.string.wvm_no_tron_account)
            onResult(null)
            return
        }
        validateTronPermissions(account.address, owner, actives)?.let {
            message = it
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val activesJson = JSONArray()
                    actives.forEach { activesJson.put(tronPermissionJson(it, active = true)) }
                    val tx = TronRpc.accountPermissionUpdate(
                        tronApi,
                        account.address,
                        tronPermissionJson(owner, active = false),
                        activesJson
                    )
                    if (tx.optString("raw_data_hex").isBlank()) {
                        error(str(R.string.wvm_tron_no_raw_tx))
                    }
                    tx
                }
            }
            busy = false
            result.onSuccess { tx ->
                resetAwaitingBroadcast()
                awaitingTronTx = tx
                waitingBroadcastValue = "permission"
                forwarding = DappEnvelope.encode(
                    DappDecoder.decode(buildDappRequest("tron_signTransaction", JSONArray().put(tx)))
                )
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_tron_failed)
                onResult(null)
            }
        }
    }

    private fun validateTronPermissions(
        ownerAddress: String,
        owner: TronPermissionDraft,
        actives: List<TronPermissionDraft>
    ): String? {
        if (owner.keys.none { it.address.equals(ownerAddress, ignoreCase = true) }) {
            return str(R.string.wvm_tron_permission_owner_requires_self)
        }
        validateTronPermission(owner, owner = true)?.let { return it }
        if (actives.isEmpty()) return str(R.string.wvm_tron_permission_no_active)
        if (actives.size > TronPermission.MAX_ACTIVES) {
            return str(R.string.wvm_tron_permission_too_many_actives, TronPermission.MAX_ACTIVES)
        }
        val ids = actives.map { it.id }
        if (ids.distinct().size != ids.size) {
            return str(R.string.wvm_tron_permission_duplicate_id)
        }
        actives.forEach { permission ->
            validateTronPermission(permission, owner = false)?.let { return it }
        }
        return null
    }

    private fun validateTronPermission(
        permission: TronPermissionDraft,
        owner: Boolean
    ): String? {
        if (permission.keys.isEmpty()) return str(R.string.wvm_tron_permission_no_keys)
        if (permission.keys.size > TronPermission.MAX_KEYS) {
            return str(R.string.wvm_tron_permission_too_many_keys, TronPermission.MAX_KEYS)
        }
        if (permission.name.toByteArray(Charsets.UTF_8).size > 32) {
            return str(R.string.wvm_tron_permission_name_too_long)
        }
        if (permission.keys.any { it.weight <= 0 }) {
            return str(R.string.wvm_tron_permission_bad_weight)
        }
        val total = permission.keys.sumOf { it.weight.toLong() }
        if (permission.threshold <= 0 || permission.threshold.toLong() > total) {
            return str(R.string.wvm_tron_permission_bad_threshold)
        }
        if (permission.keys.any { !it.address.startsWith("T") || it.address.length != 34 }) {
            return str(R.string.wvm_invalid_tron_address)
        }
        if (!owner && !TronPermission.isValidOperations(permission.operations)) {
            return str(R.string.wvm_tron_permission_bad_operations)
        }
        return null
    }

    private fun tronPermissionJson(permission: TronPermissionDraft, active: Boolean): JSONObject {
        val json = JSONObject()
            .put("type", permission.type)
            .put("id", permission.id)
            .put("permission_name", permission.name)
            .put("threshold", permission.threshold)
            .put("parent_id", permission.parentId)
            .put(
                "keys",
                JSONArray().apply {
                    permission.keys.forEach { key ->
                        put(
                            JSONObject()
                                .put("address", TronRpc.hexAddress(key.address))
                                .put("weight", key.weight)
                        )
                    }
                }
            )
        if (active) {
            json.put(
                "operations",
                TronPermission.normalizeActiveOperations(permission.operations)
            )
        }
        return json
    }

    /** 构造 TRON 质押、代理、投票与奖励交易。 */
    fun buildTronAction(
        action: String,
        amountText: String = "",
        resource: String = "BANDWIDTH",
        receiver: String = "",
        lock: Boolean = false,
        lockDays: Int = 3,
        witness: String = "",
        voteCount: String = "",
        onResult: (String?) -> Unit
    ) {
        val account = tronAccount() ?: run {
            message = str(R.string.wvm_no_tron_account)
            onResult(null)
            return
        }
        val needsAmount = action in setOf("freeze", "unfreeze", "delegate", "undelegate")
        val target = when (action) {
            "delegate", "undelegate" -> receiver.trim()
            "vote" -> witness.trim()
            else -> ""
        }
        if (target.isNotEmpty() && (!target.startsWith("T") || target.length != 34)) {
            message = str(R.string.wvm_invalid_tron_address)
            onResult(null)
            return
        }
        if (needsAmount && TronRpc.parseSun(amountText)?.let {
                it.signum() > 0 && it.bitLength() <= 62
            } != true
        ) {
            message = str(R.string.wvm_invalid_amount)
            onResult(null)
            return
        }
        if (action == "vote" && (voteCount.toLongOrNull() ?: 0L) <= 0L) {
            message = str(R.string.wvm_invalid_vote_count)
            onResult(null)
            return
        }
        if (action == "delegate" && lock && lockDays < TRON_LOCK_MIN_DAYS) {
            message = str(R.string.wvm_tron_lock_min_days, TRON_LOCK_MIN_DAYS)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sun = TronRpc.parseSun(amountText)
                        ?.takeIf { it.bitLength() <= 62 }
                        ?.toLong() ?: 0L
                    val tx = when (action) {
                        "freeze" -> TronRpc.freezeBalanceV2(tronApi, account.address, sun, resource)
                        "unfreeze" -> TronRpc.unfreezeBalanceV2(tronApi, account.address, sun, resource)
                        "withdrawExpire" -> TronRpc.withdrawExpireUnfreeze(tronApi, account.address)
                        "cancelUnfreeze" -> TronRpc.cancelAllUnfreezeV2(tronApi, account.address)
                        "delegate" -> TronRpc.delegateResource(
                            tronApi,
                            account.address,
                            receiver.trim(),
                            sun,
                            resource,
                            lock,
                            if (lock) lockDays.toLong() * SECONDS_PER_DAY else 0L
                        )
                        "undelegate" -> TronRpc.unDelegateResource(
                            tronApi, account.address, receiver.trim(), sun, resource
                        )
                        "vote" -> TronRpc.voteWitness(
                            tronApi,
                            account.address,
                            mapOf(witness.trim() to (voteCount.toLongOrNull() ?: 0L))
                        )
                        "claimReward" -> TronRpc.withdrawBalance(tronApi, account.address)
                        else -> error(str(R.string.wvm_tron_unsupported_action))
                    }
                    if (tx.optString("raw_data_hex").isBlank()) error(str(R.string.wvm_tron_no_raw_tx))
                    tx
                }
            }
            busy = false
            result.onSuccess { tx ->
                resetAwaitingBroadcast()
                awaitingTronTx = tx
                waitingBroadcastValue = action
                forwarding = DappEnvelope.encode(
                    DappDecoder.decode(
                        buildDappRequest("tron_signTransaction", JSONArray().put(tx))
                    )
                )
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_tron_failed)
                onResult(null)
            }
        }
    }

    /** 分批汇总，避免多地址钱包一次占满 IO 线程。旧快照不能覆盖新增或删除地址后的结果。 */
    fun loadNetworkTotal(network: NetworkDescriptor = selectedNetwork) {
        val accounts = accountsFor(network)
        val key = totalQuery(network)
        if (accounts.isEmpty() || key in pendingTotals || network.chain !in DECIMALS || network.chain == Chain.BTC) return
        pendingTotals = pendingTotals + key
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (network.chain == Chain.EVM) EvmRpc.verifyNetwork(key.endpoint, network.evmChainId)
                    val outcomes = accounts.chunked(RPC_PARALLEL).flatMap { chunk ->
                        chunk.map { (_, account) ->
                            async { runCatching { nativeBalance(network, account, key.endpoint) } }
                        }.awaitAll()
                    }
                    BalanceResult.aggregate(outcomes)
                }
            }
            pendingTotals = pendingTotals - key
            if (key != totalQuery(network)) return@launch
            totals = totals.filterKeys { it.network != key.network }
            result.onSuccess { totals = totals + (key to it) }.onFailure {
                if (network == selectedNetwork) {
                    message = str(R.string.wvm_query_failed_chain, network.displayName, it.message.orEmpty())
                }
            }
        }
    }

    /** 单地址原生币余额；用于网络总余额汇总。 */
    private fun nativeBalance(network: NetworkDescriptor, account: ChainAccount, endpoint: String): BigInteger =
        when (network.chain) {
            Chain.EVM -> EvmRpc.balance(endpoint, account.address)
            Chain.TRON -> BigInteger.valueOf(
                TronRpc.account(endpoint, account.address).optLong("balance", 0L)
            )
            Chain.SOLANA -> SolanaRpc.balance(endpoint, account.address)
            Chain.COSMOS -> CosmosRpc.balance(endpoint, account.address)
            Chain.XRP -> XrpRpc.account(endpoint, account.address).balanceDrops
            Chain.TON -> TonRpc.wallet(endpoint, account.address).balance
            Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC ->
                UtxoRpc.utxos(network.chain, account.address).sumOf { BigInteger.valueOf(it.valueSat) }
            in AccountChainRpcSupport.chains -> AccountChainRpcSupport.balance(network.chain, account.address)
            else -> error("Unsupported balance query for ${network.networkKey}")
        }

    /** TON 账户地址；旧导出可能只含公钥，按 V4R2 现算地址。 */
    private fun tonAddress(account: ChainAccount): String {
        val publicKey = account.publicKeyHex?.let {
            runCatching { Hashes.hexToBytes(it) }.getOrNull()
        } ?: error(str(R.string.wvm_ton_missing_pubkey))
        return TonWalletV4R2.address(publicKey).format(bounceable = false)
    }

    /**
     * 构造 EVM 转账请求并生成转发二维码。
     *
     * [kind] 为 native、erc20、erc721、erc1155；ERC-1155 的金额格式为 `id:数量`。
     */
    fun buildEvmTransfer(
        to: String,
        amountText: String,
        kind: String,
        contract: String,
        decimals: Int,
        onResult: (String?) -> Unit
    ) {
        val account = evmAccount() ?: run {
            message = str(R.string.wvm_no_evm_account)
            onResult(null)
            return
        }
        val target = to.trim()
        if (!target.matches(ADDRESS_0X)) {
            message = str(R.string.wvm_invalid_evm_address)
            onResult(null)
            return
        }
        // 交易必须落在当前网络：把网络 chainId 写进请求，冷端与 dApp 都据此核对。
        val tx = JSONObject()
            .put("from", account.address)
            .put("chainId", "eip155:${selectedNetwork.evmChainId ?: 1L}")
        val label: String
        when (kind) {
            "native" -> {
                val value = EvmRpc.parseUnits(amountText, 18) ?: run {
                    message = str(R.string.wvm_invalid_amount)
                    onResult(null)
                    return
                }
                if (value.signum() <= 0) {
                    message = str(R.string.wvm_amount_must_be_positive)
                    onResult(null)
                    return
                }
                tx.put("to", target).put("value", quantity(value)).put("data", "0x")
                label = "${EvmRpc.formatUnits(value, 18)} ETH"
            }
            "erc20" -> {
                if (!contract.matches(ADDRESS_0X)) {
                    message = str(R.string.wvm_invalid_token_contract)
                    onResult(null)
                    return
                }
                val units = EvmRpc.parseUnits(amountText, decimals.coerceIn(0, 36)) ?: run {
                    message = str(R.string.wvm_invalid_token_amount)
                    onResult(null)
                    return
                }
                if (units.signum() <= 0) {
                    message = str(R.string.wvm_token_amount_must_be_positive)
                    onResult(null)
                    return
                }
                val data = "0xa9059cbb" + addressWord(target) + uintWord(units)
                tx.put("to", contract).put("value", "0x0").put("data", data)
                label = str(R.string.wvm_token_label, amountText)
            }
            "erc721" -> {
                if (!contract.matches(ADDRESS_0X)) {
                    message = str(R.string.wvm_invalid_nft_contract)
                    onResult(null)
                    return
                }
                val tokenId = amountText.trim().toBigIntegerOrNull() ?: run {
                    message = str(R.string.wvm_invalid_token_id)
                    onResult(null)
                    return
                }
                val data = "0x23b872dd" + addressWord(account.address) +
                    addressWord(target) + uintWord(tokenId)
                tx.put("to", contract).put("value", "0x0").put("data", data)
                label = "NFT #$tokenId"
            }
            "erc1155" -> {
                if (!contract.matches(ADDRESS_0X)) {
                    message = str(R.string.wvm_invalid_contract)
                    onResult(null)
                    return
                }
                val parts = amountText.split(':')
                val tokenId = parts.getOrNull(0)?.trim()?.toBigIntegerOrNull()
                val count = parts.getOrNull(1)?.trim()?.toBigIntegerOrNull()
                if (tokenId == null || count == null || count.signum() <= 0) {
                    message = str(R.string.wvm_invalid_erc1155_format)
                    onResult(null)
                    return
                }
                val data = "0xf242432a" + addressWord(account.address) + addressWord(target) +
                    uintWord(tokenId) + uintWord(count) + uintWord(BigInteger.valueOf(160)) +
                    uintWord(BigInteger.ZERO)
                tx.put("to", contract).put("value", "0x0").put("data", data)
                label = "ERC-1155 #$tokenId × $count"
            }
            else -> {
                message = str(R.string.wvm_unsupported_transfer_type)
                onResult(null)
                return
            }
        }
        val network = selectedNetwork
        val rpc = evmRpcFor(network)
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    coroutineScope {
                        EvmRpc.verifyNetwork(rpc, network.evmChainId)
                        val priorityAsync = async { EvmRpc.maxPriorityFee(rpc) }
                        val baseAsync = async { EvmRpc.baseFee(rpc) }
                        val nonceAsync = async { EvmRpc.nonce(rpc, account.address) }
                        val gasAsync = async {
                            runCatching {
                                EvmRpc.estimateGas(
                                    rpc,
                                    account.address,
                                    tx.getString("to"),
                                    EvmRpc.parseQuantity(tx.optString("value")) ?: BigInteger.ZERO,
                                    tx.optString("data", "0x")
                                ).multiply(BigInteger.valueOf(12)).divide(BigInteger.TEN)
                            }.getOrElse {
                                when (kind) {
                                    "native" -> BigInteger.valueOf(21_000)
                                    "erc20" -> BigInteger.valueOf(80_000)
                                    "erc721" -> BigInteger.valueOf(120_000)
                                    else -> BigInteger.valueOf(220_000)
                                }
                            }
                        }
                        val priority = priorityAsync.await()
                        val maxFee = baseAsync.await().multiply(BigInteger.valueOf(2))
                            .add(priority)
                        tx.put("nonce", quantity(nonceAsync.await()))
                        tx.put("gas", quantity(gasAsync.await()))
                        tx.put("maxFeePerGas", quantity(maxFee))
                        tx.put("maxPriorityFeePerGas", quantity(priority))
                        buildDappRequest("eth_sendTransaction", JSONArray().put(tx), tx.getString("chainId"))
                    }
                }
            }
            busy = false
            if (selectedNetwork != network || rpc != evmRpcFor() || evmAccount() != account) {
                onResult(null)
                return@launch
            }
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingEvmTx = JSONObject(raw).getJSONArray("params").getJSONObject(0)
                waitingBroadcastValue = label
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(raw)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_evm_failed)
                onResult(null)
            }
        }
    }

    /** 构造 TRON 转账请求并生成转发二维码。 */
    fun buildTronTransfer(
        to: String,
        amountText: String,
        contract: String,
        decimals: Int,
        onResult: (String?) -> Unit
    ) {
        val account = tronAccount() ?: run {
            message = str(R.string.wvm_no_tron_account)
            onResult(null)
            return
        }
        if (!to.trim().startsWith("T") || to.trim().length != 34) {
            message = str(R.string.wvm_invalid_tron_address)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tx = if (contract.isBlank()) {
                        val sun = TronRpc.parseSun(amountText) ?: error(str(R.string.wvm_invalid_amount))
                        if (sun.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                        if (sun.bitLength() > 62) error(str(R.string.wvm_amount_out_of_range))
                        TronRpc.createTrxTransfer(tronApi, account.address, to.trim(), sun.toLong())
                    } else {
                        val units = EvmRpc.parseUnits(amountText, decimals.coerceIn(0, 36))
                            ?: error(str(R.string.wvm_invalid_token_amount))
                        TronRpc.createTrc20Transfer(
                            tronApi,
                            account.address,
                            contract,
                            to.trim(),
                            units,
                            30_000_000L
                        )
                    }
                    if (tx.optString("raw_data_hex").isBlank()) error(str(R.string.wvm_tron_no_raw_tx))
                    tx
                }
            }
            busy = false
            result.onSuccess { tx ->
                resetAwaitingBroadcast()
                awaitingTronTx = tx
                waitingBroadcastValue = if (contract.isBlank()) "$amountText TRX" else str(R.string.wvm_token_label, amountText)
                val raw = buildDappRequest("tron_signTransaction", JSONArray().put(tx))
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_tron_failed)
                onResult(null)
            }
        }
    }

    /** 构造 Solana 原生转账请求。 */
    fun buildSolanaTransfer(to: String, amountText: String, onResult: (String?) -> Unit) {
        val account = solanaAccount() ?: run {
            message = str(R.string.wvm_no_solana_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val lamports = SolanaRpc.parseUnits(amountText, 9)
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (lamports.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (lamports > BigInteger.valueOf(1_000_000_000_000_000_000L)) {
                        error(str(R.string.wvm_amount_out_of_range))
                    }
                    val blockhash = SolanaRpc.latestBlockhash(solanaRpc)
                    val message = SolanaTransaction.buildMessage(
                        account.address,
                        to.trim(),
                        lamports.toLong(),
                        blockhash
                    )
                    val param = JSONObject()
                        .put("message", android.util.Base64.encodeToString(message, android.util.Base64.NO_WRAP))
                        .put("from", account.address)
                    buildDappRequest(
                        "solana_signTransaction",
                        JSONArray().put(param),
                        "solana:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingSolana = true
                waitingBroadcastValue = "$amountText SOL"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_solana_failed)
                onResult(null)
            }
        }
    }

    /** 构造 Cosmos MsgSend 请求；手续费与 gas 取内置默认值。 */
    fun buildCosmosTransfer(
        to: String,
        amountText: String,
        memo: String,
        onResult: (String?) -> Unit
    ) {
        val account = cosmosAccount() ?: run {
            message = str(R.string.wvm_no_cosmos_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val amount = CosmosRpc.parseUnits(amountText, 6)
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (amount.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (amount.bitLength() > 62) error(str(R.string.wvm_amount_out_of_range))
                    val publicKey = account.publicKeyHex?.let { Hashes.hexToBytes(it) }
                        ?: error(str(R.string.wvm_cosmos_missing_pubkey))
                    val info = CosmosRpc.account(cosmosRest, account.address)
                    val chainId = CosmosRpc.chainId(cosmosRest)
                    val unsigned = CosmosTransaction.buildTransfer(
                        chainId = chainId,
                        accountNumber = info.accountNumber,
                        sequence = info.sequence,
                        from = account.address,
                        to = to.trim(),
                        denom = CosmosRpc.DENOM,
                        amount = amount.toString(),
                        feeDenom = CosmosRpc.DENOM,
                        feeAmount = CosmosRpc.DEFAULT_FEE,
                        gasLimit = CosmosRpc.DEFAULT_GAS,
                        memo = memo.trim(),
                        publicKey = publicKey
                    )
                    val param = JSONObject()
                        .put("chainId", chainId)
                        .put("accountNumber", info.accountNumber.toString())
                        .put("body", android.util.Base64.encodeToString(unsigned.body, android.util.Base64.NO_WRAP))
                        .put("authInfo", android.util.Base64.encodeToString(unsigned.authInfo, android.util.Base64.NO_WRAP))
                        .put("from", account.address)
                    buildDappRequest(
                        "cosmos_signTransaction",
                        JSONArray().put(param),
                        "cosmos:$chainId"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingCosmos = true
                waitingBroadcastValue = "$amountText ATOM"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_cosmos_failed)
                onResult(null)
            }
        }
    }

    /**
     * 构造 Cosmos 质押 / 治理 / IBC 请求；[kind] 为
     * delegate / undelegate / redelegate / withdraw_reward / vote / deposit / ibc_transfer。
     */
    fun buildCosmosMessage(
        kind: String,
        validator: String,
        dstValidator: String,
        proposalIdText: String,
        voteOption: String,
        sourcePort: String,
        sourceChannel: String,
        receiver: String,
        amountText: String,
        memo: String,
        onResult: (String?) -> Unit
    ) {
        val account = cosmosAccount() ?: run {
            message = str(R.string.wvm_no_cosmos_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val publicKey = account.publicKeyHex?.let { Hashes.hexToBytes(it) }
                        ?: error(str(R.string.wvm_cosmos_missing_pubkey))
                    val info = CosmosRpc.account(cosmosRest, account.address)
                    val chainId = CosmosRpc.chainId(cosmosRest)
                    val needsAmount = kind !in setOf("withdraw_reward", "vote")
                    var amount = BigInteger.ZERO
                    if (needsAmount) {
                        amount = CosmosRpc.parseUnits(amountText, 6)
                            ?: error(str(R.string.wvm_invalid_amount))
                        if (amount.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                        if (amount.bitLength() > 62) error(str(R.string.wvm_amount_out_of_range))
                    }
                    val unsigned = when (kind) {
                        "delegate" -> CosmosTransaction.buildDelegate(
                            chainId, info.accountNumber, info.sequence,
                            account.address, validator.trim(),
                            CosmosRpc.DENOM, amount.toString(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 300_000,
                            memo.trim(), publicKey
                        )
                        "undelegate" -> CosmosTransaction.buildUndelegate(
                            chainId, info.accountNumber, info.sequence,
                            account.address, validator.trim(),
                            CosmosRpc.DENOM, amount.toString(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 300_000,
                            memo.trim(), publicKey
                        )
                        "redelegate" -> CosmosTransaction.buildRedelegate(
                            chainId, info.accountNumber, info.sequence,
                            account.address, validator.trim(), dstValidator.trim(),
                            CosmosRpc.DENOM, amount.toString(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 300_000,
                            memo.trim(), publicKey
                        )
                        "withdraw_reward" -> CosmosTransaction.buildWithdrawReward(
                            chainId, info.accountNumber, info.sequence,
                            account.address, validator.trim(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 250_000,
                            memo.trim(), publicKey
                        )
                        "vote" -> CosmosTransaction.buildVote(
                            chainId, info.accountNumber, info.sequence,
                            account.address,
                            proposalIdText.trim().toLongOrNull()
                                ?: error(str(R.string.wvm_invalid_amount)),
                            voteOption.trim().uppercase(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 250_000,
                            memo.trim(), publicKey
                        )
                        "deposit" -> CosmosTransaction.buildDeposit(
                            chainId, info.accountNumber, info.sequence,
                            account.address,
                            proposalIdText.trim().toLongOrNull()
                                ?: error(str(R.string.wvm_invalid_amount)),
                            CosmosRpc.DENOM, amount.toString(),
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 250_000,
                            memo.trim(), publicKey
                        )
                        "ibc_transfer" -> CosmosTransaction.buildIbcTransfer(
                            chainId, info.accountNumber, info.sequence,
                            sourcePort.trim(), sourceChannel.trim(),
                            account.address, receiver.trim(),
                            CosmosRpc.DENOM, amount.toString(),
                            (System.currentTimeMillis() + 30 * 60_000L) * 1_000_000L,
                            CosmosRpc.DENOM, CosmosRpc.DEFAULT_FEE, 300_000,
                            memo.trim(), publicKey
                        )
                        else -> error("未知的 Cosmos 消息类型")
                    }
                    val param = JSONObject()
                        .put("chainId", chainId)
                        .put("accountNumber", info.accountNumber.toString())
                        .put(
                            "body",
                            android.util.Base64.encodeToString(unsigned.body, android.util.Base64.NO_WRAP)
                        )
                        .put(
                            "authInfo",
                            android.util.Base64.encodeToString(unsigned.authInfo, android.util.Base64.NO_WRAP)
                        )
                        .put("from", account.address)
                    buildDappRequest(
                        "cosmos_signTransaction",
                        JSONArray().put(param),
                        "cosmos:$chainId"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingCosmos = true
                waitingBroadcastValue = kindLabel(kind)
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_cosmos_failed)
                onResult(null)
            }
        }
    }

    private fun kindLabel(kind: String): String = when (kind) {
        "delegate" -> "Delegate ATOM"
        "undelegate" -> "Undelegate ATOM"
        "redelegate" -> "Redelegate ATOM"
        "withdraw_reward" -> "Withdraw rewards"
        "vote" -> "Governance vote"
        "deposit" -> "Proposal deposit"
        "ibc_transfer" -> "IBC transfer"
        else -> "Cosmos"
    }

    /** 构造 XRP Payment 请求；LastLedgerSequence 取当前账本 + 200，覆盖冷端扫码往返。 */
    fun buildXrpTransfer(
        to: String,
        amountText: String,
        destinationTagText: String,
        onResult: (String?) -> Unit
    ) {
        val account = xrpAccount() ?: run {
            message = str(R.string.wvm_no_xrp_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val drops = XrpRpc.parseUnits(amountText, 6)
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (drops.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (drops.bitLength() > 62) error(str(R.string.wvm_amount_out_of_range))
                    val tagText = destinationTagText.trim()
                    val destinationTag = if (tagText.isEmpty()) {
                        null
                    } else {
                        tagText.toLongOrNull()?.takeIf { it in 0..0xFFFFFFFFL }
                            ?: error(str(R.string.wvm_invalid_destination_tag))
                    }
                    val state = XrpRpc.account(xrpRpc, account.address)
                    if (state.currentLedger <= 0) error(str(R.string.wvm_xrp_no_ledger))
                    val payment = XrpPayment(
                        account = account.address,
                        destination = to.trim(),
                        amountDrops = drops.toLong(),
                        feeDrops = XrpRpc.feeDrops(xrpRpc),
                        sequence = state.sequence,
                        lastLedgerSequence = state.currentLedger + 200,
                        destinationTag = destinationTag
                    )
                    XrpTransaction.review(payment)
                    val param = JSONObject()
                        .put("account", payment.account)
                        .put("destination", payment.destination)
                        .put("amountDrops", payment.amountDrops.toString())
                        .put("feeDrops", payment.feeDrops.toString())
                        .put("sequence", payment.sequence.toString())
                        .put("lastLedgerSequence", payment.lastLedgerSequence.toString())
                    payment.destinationTag?.let {
                        param.put("destinationTag", it.toString())
                    }
                    buildDappRequest(
                        "xrp_signTransaction",
                        JSONArray().put(param),
                        "xrpl:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingXrp = true
                xrpRebuild = { buildXrpTransfer(to, amountText, destinationTagText) {} }
                waitingBroadcastValue = "$amountText XRP"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_xrp_failed)
                onResult(null)
            }
        }
    }

    /**
     * 构造 XRP 通用交易（TrustSet / NFTokenAcceptOffer / Escrow 系列）；
     * 金额以 XRP 计价，托管解锁时间以账本秒表示。
     */
    fun buildXrpTx(
        type: String,
        onResult: (String?) -> Unit,
        limitCurrency: String = "",
        limitIssuer: String = "",
        limitValue: String = "",
        offerIndex: String = "",
        sellOffer: Boolean = false,
        escrowOwner: String = "",
        escrowSequence: String = "",
        finishAfterText: String = "",
        destination: String = "",
        amountText: String = ""
    ) {
        val account = xrpAccount() ?: run {
            message = str(R.string.wvm_no_xrp_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val state = XrpRpc.account(xrpRpc, account.address)
                    if (state.currentLedger <= 0) error(str(R.string.wvm_xrp_no_ledger))
                    val param = JSONObject()
                        .put("type", type)
                        .put("account", account.address)
                        .put("feeDrops", XrpRpc.feeDrops(xrpRpc).toString())
                        .put("sequence", state.sequence.toString())
                        .put("lastLedgerSequence", (state.currentLedger + 20).toString())
                    when (type) {
                        "TrustSet" -> {
                            param.put("limitCurrency", limitCurrency.trim().uppercase())
                                .put("limitIssuer", limitIssuer.trim())
                                .put("limitValue", limitValue.trim())
                        }
                        "NFTokenAcceptOffer" -> {
                            param.put("offerIndex", offerIndex.trim())
                                .put("sellOffer", sellOffer)
                        }
                        "EscrowCreate" -> {
                            val drops = XrpRpc.parseUnits(amountText, 6)
                                ?: error(str(R.string.wvm_invalid_amount))
                            if (drops.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                            val finishAfter = finishAfterText.trim().toLongOrNull()
                                ?: error(str(R.string.wvm_invalid_amount))
                            param.put("destination", destination.trim())
                                .put("amountDrops", drops.toString())
                                .put("finishAfter", finishAfter.toString())
                        }
                        "EscrowFinish", "EscrowCancel" -> {
                            param.put("escrowOwner", escrowOwner.trim())
                                .put("escrowSequence", escrowSequence.trim())
                        }
                        else -> error("未知的 XRP 交易类型")
                    }
                    buildDappRequest(
                        "xrp_signTransaction",
                        JSONArray().put(param),
                        "xrpl:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingXrp = true
                waitingBroadcastValue = type
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_xrp_failed)
                onResult(null)
            }
        }
    }

    /** 构造 Solana SPL 代币转账；金额为最小单位，checked 模式携带精度校验。 */
    fun buildSolanaSplTransfer(
        mint: String,
        source: String,
        destination: String,
        amountText: String,
        decimalsText: String,
        checked: Boolean,
        onResult: (String?) -> Unit
    ) {
        val account = solanaAccount() ?: run {
            message = str(R.string.wvm_no_solana_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val amount = amountText.trim().toLongOrNull()
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (amount <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    val blockhash = SolanaRpc.latestBlockhash(solanaRpc)
                    // checked 模式下若目标 ATA 不存在，自动前置 ATA 幂等创建指令。
                    val needsAta = checked && runCatching {
                        !SolanaRpc.accountExists(solanaRpc, destination.trim())
                    }.getOrDefault(false)
                    val message = if (checked) {
                        val decimals = decimalsText.trim().toIntOrNull()
                            ?: error(str(R.string.wvm_invalid_amount))
                        SolanaTransaction.buildSplTransferCheckedMessage(
                            owner = account.address,
                            sourceTokenAccount = source.trim(),
                            mint = mint.trim(),
                            destinationTokenAccount = destination.trim(),
                            amount = amount,
                            decimals = decimals,
                            recentBlockhash = blockhash,
                            createDestinationAta = needsAta
                        )
                    } else {
                        SolanaTransaction.buildSplTransferMessage(
                            owner = account.address,
                            sourceTokenAccount = source.trim(),
                            destinationTokenAccount = destination.trim(),
                            amount = amount,
                            recentBlockhash = blockhash
                        )
                    }
                    val param = JSONObject()
                        .put(
                            "message",
                            android.util.Base64.encodeToString(message, android.util.Base64.NO_WRAP)
                        )
                        .put("from", account.address)
                    buildDappRequest(
                        "solana_signTransaction",
                        JSONArray().put(param),
                        "solana:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingSolana = true
                waitingBroadcastValue = "SPL token transfer"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_solana_failed)
                onResult(null)
            }
        }
    }

    /**
     * 创建并初始化质押账户（create_account_with_seed）；
     * 创建成功后可复制返回的地址继续委托。
     */
    fun buildSolanaStakeCreate(
        lamportsText: String,
        onResult: (String?) -> Unit
    ) {
        val account = solanaAccount() ?: run {
            message = str(R.string.wvm_no_solana_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val lamports = SolanaRpc.parseUnits(lamportsText, 9)
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (lamports.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (lamports > BigInteger.valueOf(1_000_000_000_000_000_000L)) {
                        error(str(R.string.wvm_amount_out_of_range))
                    }
                    val seedText = (1..8)
                        .map { "abcdefghijkmnpqrstuvwxyz23456789".random() }
                        .joinToString("")
                    val derived = SolanaTransaction.stakeAccountWithSeed(account.address, seedText)
                    val blockhash = SolanaRpc.latestBlockhash(solanaRpc)
                    val message = SolanaTransaction.buildStakeCreateMessage(
                        authority = account.address,
                        seed = seedText,
                        lamports = lamports.toLong(),
                        recentBlockhash = blockhash
                    )
                    val param = JSONObject()
                        .put(
                            "message",
                            android.util.Base64.encodeToString(message, android.util.Base64.NO_WRAP)
                        )
                        .put("from", account.address)
                    buildDappRequest(
                        "solana_signTransaction",
                        JSONArray().put(param),
                        "solana:mainnet"
                    ) to derived
                }
            }
            busy = false
            result.onSuccess { (raw, derived) ->
                resetAwaitingBroadcast()
                awaitingSolana = true
                waitingBroadcastValue = "Stake account create"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_solana_stake_account, derived)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_solana_failed)
                onResult(null)
            }
        }
    }

    /** 构造 Solana Stake Program 交易：delegate / deactivate / withdraw。 */
    fun buildSolanaStake(
        action: String,
        stakeAccount: String,
        validator: String,
        amountText: String,
        onResult: (String?) -> Unit
    ) {
        val account = solanaAccount() ?: run {
            message = str(R.string.wvm_no_solana_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val blockhash = SolanaRpc.latestBlockhash(solanaRpc)
                    val message = when (action) {
                        "delegate" -> SolanaTransaction.buildStakeDelegateMessage(
                            authority = account.address,
                            stakeAccount = stakeAccount.trim(),
                            validatorVoteAccount = validator.trim(),
                            recentBlockhash = blockhash
                        )
                        "deactivate" -> SolanaTransaction.buildStakeDeactivateMessage(
                            authority = account.address,
                            stakeAccount = stakeAccount.trim(),
                            recentBlockhash = blockhash
                        )
                        "withdraw" -> {
                            val lamports = SolanaRpc.parseUnits(amountText, 9)
                                ?: error(str(R.string.wvm_invalid_amount))
                            if (lamports.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                            if (lamports > BigInteger.valueOf(1_000_000_000_000_000_000L)) {
                                error(str(R.string.wvm_amount_out_of_range))
                            }
                            SolanaTransaction.buildStakeWithdrawMessage(
                                authority = account.address,
                                stakeAccount = stakeAccount.trim(),
                                withdrawTo = account.address,
                                lamports = lamports.toLong(),
                                recentBlockhash = blockhash
                            )
                        }
                        else -> error("未知的 Stake 操作")
                    }
                    val param = JSONObject()
                        .put(
                            "message",
                            android.util.Base64.encodeToString(message, android.util.Base64.NO_WRAP)
                        )
                        .put("from", account.address)
                    buildDappRequest(
                        "solana_signTransaction",
                        JSONArray().put(param),
                        "solana:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingSolana = true
                waitingBroadcastValue = "Stake $action"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_solana_failed)
                onResult(null)
            }
        }
    }

    /** 构造 LTC/DOGE/BCH/ZEC 的 UTXO 转账请求；冷端负责签名。 */
    fun buildUtxoTransfer(to: String, amountText: String, onResult: (String?) -> Unit) {
        val chain = selectedChain
        if (chain !in setOf(Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC)) {
            message = str(R.string.wvm_utxo_chain_unsupported, chain.displayName)
            onResult(null)
            return
        }
        val account = accountFor(chain) ?: run {
            message = str(R.string.wvm_no_utxo_account)
            onResult(null)
            return
        }
        // ZEC 允许填统一地址：取其透明接收者付款，并在界面上明确告知资金透明到账。
        val recipient = if (chain == Chain.ZEC) {
            ZcashAddress.transparentRecipient(to) ?: run {
                message = str(R.string.wvm_zec_recipient_unsupported)
                onResult(null)
                return
            }
        } else {
            to.trim()
        }
        if (recipient != to.trim()) {
            message = str(R.string.wvm_zec_unified_transparent, recipient)
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val amountSat = UtxoRpc.parseUnits(amountText)
                        ?: error(str(R.string.wvm_utxo_invalid_amount))
                    if (amountSat <= 0) error(str(R.string.wvm_utxo_invalid_amount))
                    val utxos = UtxoRpc.utxos(chain, account.address)
                    if (utxos.isEmpty()) error(str(R.string.wvm_utxo_insufficient))
                    val selected = mutableListOf<UtxoRpc.UtxoRef>()
                    var total = 0L
                    var fee = 0L
                    for (utxo in utxos.sortedByDescending { it.valueSat }) {
                        selected += utxo
                        total += utxo.valueSat
                        fee = UtxoRpc.estimatedFee(chain, selected.size, 2)
                        if (total >= amountSat + fee) break
                    }
                    if (total < amountSat + fee) {
                        error(str(R.string.wvm_utxo_insufficient))
                    }
                    val change = total - amountSat - fee
                    val dust = if (chain == Chain.ZEC) 1_000L else 546L
                    val inputs = JSONArray()
                    selected.forEach { utxo ->
                        inputs.put(
                            JSONObject()
                                .put("txid", utxo.txid)
                                .put("vout", utxo.vout)
                                .put("valueSat", utxo.valueSat)
                                .put("address", account.address)
                        )
                    }
                    val outputs = JSONArray().put(
                        JSONObject()
                            .put("address", recipient)
                            .put("valueSat", amountSat)
                    )
                    if (change > dust) {
                        outputs.put(
                            JSONObject()
                                .put("address", account.address)
                                .put("valueSat", change)
                        )
                    }
                    val param = JSONObject()
                        .put("chain", chain.id)
                        .put("inputs", inputs)
                        .put("outputs", outputs)
                        .put("lockTime", 0)
                    buildDappRequest(
                        "utxo_signTransaction",
                        JSONArray().put(param),
                        "utxo:${chain.id.lowercase()}"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingUtxoChain = chain
                waitingBroadcastValue = "$amountText ${chain.symbol}"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_utxo_build_failed)
                onResult(null)
            }
        }
    }

    /** 构造 TON V4R2 转账请求；未激活钱包附带 StateInit。 */
    fun buildTonTransfer(to: String, amountText: String, onResult: (String?) -> Unit) {
        val account = tonAccount() ?: run {
            message = str(R.string.wvm_no_ton_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val amount = TonRpc.parseUnits(amountText, 9)
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (amount.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (amount > BigInteger.valueOf(1_000_000_000_000_000_000L)) {
                        error(str(R.string.wvm_amount_out_of_range))
                    }
                    val address = tonAddress(account)
                    TonAddress.parse(to.trim())
                    val state = TonRpc.wallet(tonApi, address)
                    val seqno = state.seqno
                    val validUntil = if (seqno == 0L) {
                        0xFFFFFFFFL
                    } else {
                        (System.currentTimeMillis() / 1000 + 600).coerceAtMost(0xFFFFFFFFL)
                    }
                    val transfer = TonTransfer(
                        destination = to.trim(),
                        amountNano = amount.toLong(),
                        seqno = seqno,
                        validUntil = validUntil,
                        includeStateInit = !state.deployed
                    )
                    val param = JSONObject()
                        .put("from", address)
                        .put("to", transfer.destination)
                        .put("amountNano", transfer.amountNano.toString())
                        .put("seqno", transfer.seqno.toString())
                        .put("validUntil", transfer.validUntil.toString())
                        .put("stateInit", transfer.includeStateInit)
                    buildDappRequest(
                        "ton_signTransaction",
                        JSONArray().put(param),
                        "ton:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingTon = true
                tonRebuild = { buildTonTransfer(to, amountText) {} }
                waitingBroadcastValue = "$amountText TON"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_ton_failed)
                onResult(null)
            }
        }
    }

    /**
     * 构造 TON Jetton 转账请求；[jettonAmountText] 为代币最小单位的十进制文本，
     * Jetton 钱包地址由 tonapi 链上查询确定。
     */
    fun buildTonJettonTransfer(
        jettonMaster: String,
        to: String,
        jettonAmountText: String,
        onResult: (String?) -> Unit
    ) {
        val account = tonAccount() ?: run {
            message = str(R.string.wvm_no_ton_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val jettonAmount = jettonAmountText.trim().toBigIntegerOrNull()
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (jettonAmount.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    TonAddress.parse(to.trim())
                    val address = tonAddress(account)
                    val state = TonRpc.wallet(tonApi, address)
                    if (!state.deployed) error(str(R.string.wvm_ton_node_error))
                    val jettonWallet = TonRpc.jettonWalletAddress(tonApi, address, jettonMaster.trim())
                    val transfer = TonJettonTransfer(
                        jettonWallet = jettonWallet,
                        jettonAmount = jettonAmount,
                        destination = to.trim(),
                        responseDestination = address,
                        forwardTonNano = 1L,
                        amountNano = 50_000_000L,
                        seqno = state.seqno,
                        validUntil = (System.currentTimeMillis() / 1000 + 600)
                            .coerceAtMost(0xFFFFFFFFL)
                    )
                    val param = JSONObject()
                        .put("kind", "jetton_transfer")
                        .put("from", address)
                        .put("to", transfer.destination)
                        .put("jettonWallet", transfer.jettonWallet)
                        .put("jettonAmount", transfer.jettonAmount.toString())
                        .put("responseDestination", transfer.responseDestination)
                        .put("forwardTonNano", transfer.forwardTonNano)
                        .put("amountNano", transfer.amountNano)
                        .put("seqno", transfer.seqno.toString())
                        .put("validUntil", transfer.validUntil.toString())
                    buildDappRequest(
                        "ton_signTransaction",
                        JSONArray().put(param),
                        "ton:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingTon = true
                waitingBroadcastValue = "Jetton transfer"
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_ton_failed)
                onResult(null)
            }
        }
    }

    /**
     * 构造 TON NFT 转账请求；[nftAddress] 为 NFT 合约地址，附带固定 0.05 TON 手续费。
     */
    fun buildTonNftTransfer(
        nftAddress: String,
        to: String,
        onResult: (String?) -> Unit
    ) {
        val account = tonAccount() ?: run {
            message = str(R.string.wvm_no_ton_account)
            onResult(null)
            return
        }
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    TonAddress.parse(nftAddress.trim())
                    TonAddress.parse(to.trim())
                    val address = tonAddress(account)
                    val state = TonRpc.wallet(tonApi, address)
                    if (!state.deployed) error(str(R.string.wvm_ton_node_error))
                    val transfer = TonNftTransfer(
                        nftAddress = nftAddress.trim(),
                        destination = to.trim(),
                        responseDestination = address,
                        forwardTonNano = 1L,
                        amountNano = 50_000_000L,
                        seqno = state.seqno,
                        validUntil = (System.currentTimeMillis() / 1000 + 600)
                            .coerceAtMost(0xFFFFFFFFL)
                    )
                    val param = JSONObject()
                        .put("kind", "nft_transfer")
                        .put("from", address)
                        .put("to", transfer.destination)
                        .put("nftAddress", transfer.nftAddress)
                        .put("responseDestination", transfer.responseDestination)
                        .put("forwardTonNano", transfer.forwardTonNano)
                        .put("amountNano", transfer.amountNano)
                        .put("seqno", transfer.seqno.toString())
                        .put("validUntil", transfer.validUntil.toString())
                    buildDappRequest(
                        "ton_signTransaction",
                        JSONArray().put(param),
                        "ton:mainnet"
                    )
                }
            }
            busy = false
            result.onSuccess { raw ->
                resetAwaitingBroadcast()
                awaitingTon = true
                waitingBroadcastValue = str(R.string.wvm_ton_nft_transfer_label)
                forwarding = DappEnvelope.encode(DappDecoder.decode(raw))
                message = str(R.string.wvm_scan_to_sign)
                onResult(forwarding)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_build_ton_failed)
                onResult(null)
            }
        }
    }

    private fun resetAwaitingBroadcast() {
        awaitingEvmTx = null
        awaitingTronTx = null
        awaitingSolana = false
        awaitingCosmos = false
        awaitingXrp = false
        awaitingTon = false
        awaitingUtxoChain = null
        xrpRebuild = null
        tonRebuild = null
    }

    fun clearForwarding() {
        forwarding = null
    }

    private fun buildDappRequest(
        method: String,
        params: JSONArray,
        chainId: String? = null
    ): String = JSONObject()
        .put("method", method)
        .put("params", params)
        .put(
            "chainId",
            chainId ?: if (method.startsWith("tron")) {
                "tron:mainnet"
            } else {
                "eip155:${selectedNetwork.evmChainId ?: 1L}"
            }
        )
        .put("peer", "GapVault View")
        .toString()

    fun addToken(
        chain: Chain,
        contract: String,
        symbol: String,
        decimalsText: String,
        onResult: (Boolean) -> Unit
    ) {
        val address = contract.trim()
        val valid = if (chain == Chain.TRON) {
            address.startsWith("T") && address.length == 34
        } else {
            address.matches(ADDRESS_0X)
        }
        val decimals = decimalsText.trim().toIntOrNull()
        if (!valid || decimals == null || decimals !in 0..36 || symbol.isBlank()) {
            message = str(R.string.wvm_invalid_token_params)
            onResult(false)
            return
        }
        val token = WatchToken(
            chainId = chain.id,
            contract = address,
            symbol = symbol.trim(),
            decimals = decimals,
            networkKey = if (chain == Chain.EVM) selectedNetwork.networkKey else chain.id
        )
        tokens = (tokens.filterNot {
            it.network == token.network && it.contract.equals(token.contract, ignoreCase = true)
        } + token)
        store.tokens = tokens
        refreshPrices()
        message = str(R.string.wvm_token_added, token.symbol)
        loadChain(chain)
        onResult(true)
    }

    fun removeToken(token: WatchToken) {
        tokens = tokens.filterNot { it == token }
        store.tokens = tokens
        loadChain(selectedChain)
    }

    fun updateEvmRpc(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (normalized.isNotEmpty() && !normalized.startsWith("https://")) {
            message = str(R.string.wvm_evm_url_https)
            return
        }
        evmRpc = normalized
        store.evmRpc = normalized
        if (selectedChain == Chain.EVM) {
            loadChain()
            loadNetworkTotal()
        }
        message = str(R.string.wvm_evm_url_saved)
    }

    fun updateTronApi(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_tron_url_https)
            return
        }
        tronApi = normalized
        store.tronApi = normalized
        message = str(R.string.wvm_tron_url_saved)
    }

    /** 可选 TronGrid API Key；配置后待签交易与见证人查询不再受公共额度限制。 */
    fun updateTronApiKey(value: String) {
        val normalized = value.trim()
        tronApiKey = normalized
        store.tronApiKey = normalized
        TronRpc.apiKey = normalized
        message = str(R.string.wvm_tron_api_key_saved)
    }

    fun updateSolanaRpc(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_solana_url_https)
            return
        }
        solanaRpc = normalized
        store.solanaRpc = normalized
        message = str(R.string.wvm_solana_url_saved)
    }

    fun updateCosmosRest(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_cosmos_url_https)
            return
        }
        cosmosRest = normalized
        store.cosmosRest = normalized
        message = str(R.string.wvm_cosmos_url_saved)
    }

    fun updateXrpRpc(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_xrp_url_https)
            return
        }
        xrpRpc = normalized
        store.xrpRpc = normalized
        message = str(R.string.wvm_xrp_url_saved)
    }

    fun updateTonApi(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_ton_url_https)
            return
        }
        tonApi = normalized
        store.tonApi = normalized
        message = str(R.string.wvm_ton_url_saved)
    }

    fun updateMoneroLws(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_monero_lws_https)
            return
        }
        clearMoneroSnapshot()
        moneroLwsUrl = normalized
        store.moneroLwsUrl = normalized
        message = str(R.string.wvm_monero_lws_saved)
    }

    /** 探测 LWS 是否可达；只读，不发送 view key。 */
    fun testMoneroLws(value: String) {
        val endpoint = value.trim().trimEnd('/')
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { MoneroLws.version(endpoint) }
            }
            result.onSuccess { version ->
                message = str(
                    R.string.wvm_monero_lws_ok,
                    version.ifBlank { "OK" }
                )
            }.onFailure {
                message = str(R.string.wvm_monero_lws_failed, it.message ?: "")
            }
        }
    }

    fun updateWalletConnectProjectId(value: String) {
        val normalized = value.trim()
        store.walletConnectProjectId = normalized
        walletConnectProjectId = store.walletConnectProjectId
        val action = WalletConnectManager.initialize(getApplication(), walletConnectProjectId)
        message = str(when (action) {
            WalletConnectStartup.Action.DISABLED -> R.string.wvm_wc_missing_project_id
            WalletConnectStartup.Action.RESTART -> R.string.wvm_wc_project_id_saved
            else -> R.string.wvm_wc_project_id_applied
        })
    }

    fun updateEsplora(value: String) {
        val normalized = value.trim().trimEnd('/')
        if (!normalized.startsWith("https://")) {
            message = str(R.string.wvm_node_url_https)
            return
        }
        if (esploraUrl != normalized) {
            nodeRevision++
            feeRequest++
            localRead++
            syncing = false
            suggestedFeeRate = null
            lastSynced = null
            balanceSat = null
            transactions = emptyList()
            clearAddressSnapshot()
            esploraUrl = normalized
            store.esploraUrl = normalized
        }
        message = str(R.string.wvm_node_url_saved)
    }

    fun resetTransaction() {
        unsignedPsbt = null
        txHex = null
        txid = null
        mergeNotice = null
    }

    /** 接收并持久化一条 dApp 请求；解析失败时不入队。 */
    fun importDappRequest(raw: String, onResult: (Boolean) -> Unit) {
        val request = runCatching { DappDecoder.decode(raw) }.getOrElse {
            message = it.message ?: str(R.string.wvm_dapp_parse_failed)
            onResult(false)
            return
        }
        val stored = (listOf(request.raw) + store.dappRequests).distinct().take(20)
        store.dappRequests = stored
        dappRequests = stored.mapNotNull {
            runCatching { DappDecoder.decode(it) }.getOrNull()
        }
        selectedDapp = request
        message = null
        onResult(true)
    }

    fun selectDapp(request: DappRequest?) {
        selectedDapp = request
    }

    fun removeDapp(request: DappRequest) {
        val stored = store.dappRequests.filterNot { it == request.raw }
        store.dappRequests = stored
        dappRequests = dappRequests.filterNot { it.raw == request.raw }
        if (selectedDapp?.raw == request.raw) selectedDapp = null
    }

    /** 生成转发二维码；WalletConnect、TON Connect 与 TRON 请求会记下待回传的上下文。 */
    fun beginDappForward(request: DappRequest): String {
        awaitingWc = request.takeIf { it.raw.contains("\"wcTopic\"") }
        awaitingTonConnect = tonPendingOf(request)
        awaitingTronTx = tronTxOf(request)
        // TON Connect 请求必须同时进入 TON 回执分支，否则冷端回执只会本地展示，
        // 不会回传给 dApp（会话挂起直到超时）。
        awaitingTon = awaitingTonConnect != null
        return DappEnvelope.encode(request)
    }

    private fun tronTxOf(request: DappRequest): JSONObject? {
        if (request.rawMethod != "tron_signTransaction") return null
        return runCatching { JSONObject(request.raw) }.getOrNull()
            ?.optJSONArray("params")?.optJSONObject(0)
    }

    private fun tonPendingOf(request: DappRequest): TonPending? {
        val json = runCatching { JSONObject(request.raw) }.getOrNull() ?: return null
        val sessionId = json.optString("tonTopic").ifBlank { return null }
        val requestId = json.optString("tonId").ifBlank { return null }
        return TonPending(sessionId, requestId)
    }

    /** 取回冷端签名结果；接受 GVS1 或通用文本 UR。 */
    fun importDappSignature(raw: String, onResult: (Boolean) -> Unit) {
        val result = runCatching { DappEnvelope.decodeSignature(raw.trim()) }.getOrElse {
            message = it.message ?: str(R.string.wvm_signature_parse_failed)
            onResult(false)
            return
        }
        dappSignature = result
        val wcPending = awaitingWc
        if (wcPending != null) {
            awaitingWc = null
            resetAwaitingBroadcast()
            respondWalletConnect(wcPending, result)
            onResult(true)
            return
        }
        val evmTx = awaitingEvmTx
        if (evmTx != null) {
            awaitingEvmTx = null
            broadcastEvmSignature(result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        val tronTx = awaitingTronTx
        if (tronTx != null) {
            awaitingTronTx = null
            broadcastTronSignature(tronTx, result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        if (awaitingSolana) {
            awaitingSolana = false
            broadcastSolanaSignature(result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        if (awaitingCosmos) {
            awaitingCosmos = false
            broadcastCosmosSignature(result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        if (awaitingXrp) {
            awaitingXrp = false
            broadcastXrpSignature(result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        if (awaitingTon) {
            awaitingTon = false
            val pending = awaitingTonConnect
            awaitingTonConnect = null
            if (pending != null) {
                // TON Connect 约定：钱包只回传已签名 BOC，由 dApp 负责广播。
                // 若在此处广播，一旦广播失败就会把「签名成功」误报为错误，
                // 且 dApp 再广播同一外部消息会因 seqno 被拒。
                respondTonConnect(pending, result.signature)
                onResult(true)
                return
            }
            broadcastTonSignature(result.signature, waitingBroadcastValue.orEmpty(), null)
            onResult(true)
            return
        }
        val utxoChain = awaitingUtxoChain
        if (utxoChain != null) {
            awaitingUtxoChain = null
            broadcastUtxoSignature(utxoChain, result.signature, waitingBroadcastValue.orEmpty())
            onResult(true)
            return
        }
        message = null
        onResult(true)
    }

    private fun broadcastEvmSignature(signature: String, label: String) {
        val network = selectedNetwork
        val rpc = evmRpcFor(network)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EvmRpc.verifyNetwork(rpc, network.evmChainId)
                    EvmRpc.sendRaw(rpc, signature)
                }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_broadcast_evm_success, hash)
                forwarding = null
                addTxRecord(Chain.EVM.id, hash, label, str(R.string.wvm_status_broadcasted))
                refreshEvm()
            }.onFailure {
                message = str(R.string.wvm_broadcast_evm_failed, it.message ?: "")
            }
        }
    }

    private fun broadcastTronSignature(tx: JSONObject, signature: String, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val signed = mergeTronSignature(tx, signature)
                    val weight = runCatching { TronRpc.signWeight(tronApi, signed) }.getOrNull()
                    signed to weight
                }
            }
            result.onSuccess { (signed, weight) ->
                if (weight == null) {
                    broadcastTronMerged(signed, label)
                    return@onSuccess
                }
                val current = weight.optInt("current_weight", 0)
                val threshold = weight.optJSONObject("permission")?.optInt("threshold", 1) ?: 1
                val enough = weight.optJSONObject("result")?.optString("code") ==
                    "ENOUGH_PERMISSION"
                if (enough) {
                    broadcastTronMerged(signed, label)
                } else {
                    forwarding = null
                    tronMultisig = TronMultisig(
                        txId = signed.optString("txID"),
                        signedJson = signed.toString(),
                        currentWeight = current,
                        threshold = threshold,
                        approved = approvedOf(weight),
                        enough = false
                    )
                    message = str(R.string.wvm_tron_need_more_signatures, current, threshold)
                }
            }.onFailure {
                message = if (isExpiredTransaction(it.message)) {
                    str(R.string.wvm_tx_expired_retry)
                } else {
                    str(R.string.wvm_broadcast_tron_failed, it.message ?: "")
                }
            }
        }
    }

    /** 合并签名：保留链上或前序签名方已有签名，按 65 字节 hex 去重。 */
    private fun mergeTronSignature(tx: JSONObject, signature: String): JSONObject =
        JSONObject(org.gapvault.core.tron.TronMultisig.mergeSignatures(tx.toString(), signature))

    private fun broadcastTronMerged(signed: JSONObject, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { TronRpc.broadcast(tronApi, signed) }
            }
            result.onSuccess { response ->
                val hash = response.optString("txid").ifBlank { response.optString("txID") }
                val rejected = response.optString("code")
                if (rejected.isBlank() && response.optBoolean("result", true)) {
                    message = str(R.string.wvm_broadcast_tron_success, hash)
                    forwarding = null
                    tronMultisig = null
                    addTxRecord(Chain.TRON.id, hash, label, str(R.string.wvm_status_broadcasted))
                    refreshTron()
                } else {
                    message = response.optString("message").ifBlank {
                        str(R.string.wvm_broadcast_tron_rejected)
                    }
                }
            }.onFailure {
                message = str(R.string.wvm_broadcast_tron_failed, it.message ?: "")
            }
        }
    }

    /** 按 txID 读取链上交易（含已有签名）并放入待签队列。 */
    fun fetchTronTransaction(txIdText: String, onResult: (Boolean) -> Unit) {
        val txId = txIdText.trim().removePrefix("0x").lowercase()
        if (!TRON_TX_ID.matches(txId)) {
            message = str(R.string.wvm_tron_invalid_txid)
            onResult(false)
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tx = TronRpc.transactionById(tronApi, txId)
                    if (tx.optString("raw_data_hex").isBlank()) {
                        error(str(R.string.wvm_tron_tx_not_found))
                    }
                    if (tx.optString("txID").isBlank()) tx.put("txID", txId)
                    val raw = buildDappRequest("tron_signTransaction", JSONArray().put(tx))
                    tx to DappDecoder.decode(raw)
                }
            }
            busy = false
            result.onSuccess { (tx, decoded) ->
                val stored = (listOf(decoded.raw) + store.dappRequests).distinct().take(20)
                store.dappRequests = stored
                dappRequests = stored.mapNotNull {
                    runCatching { DappDecoder.decode(it) }.getOrNull()
                }
                awaitingTronTx = tx
                selectedDapp = decoded
                message = str(R.string.wvm_tron_tx_loaded, txId.take(12))
                onResult(true)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_tron_tx_not_found)
                onResult(false)
            }
        }
    }

    /** 拉取当前地址在节点待打包池中的交易，放入待签队列。 */
    fun fetchTronPending(onResult: (Boolean) -> Unit) {
        val account = tronAccount() ?: run {
            message = str(R.string.wvm_no_tron_account)
            onResult(false)
            return
        }
        if (busy) return
        busy = true
        message = str(R.string.wvm_tron_pending_loading)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val owner = TronRpc.normalizeHex(account.address)
                    TronRpc.pendingTransactions(tronApi, account.address).mapNotNull { tx ->
                        if (tx.optString("raw_data_hex").isBlank()) return@mapNotNull null
                        if (tronOwnerOf(tx) != owner) return@mapNotNull null
                        val request = runCatching {
                            DappDecoder.decode(
                                buildDappRequest("tron_signTransaction", JSONArray().put(tx))
                            )
                        }.getOrNull() ?: return@mapNotNull null
                        tx to request
                    }
                }
            }
            busy = false
            result.onSuccess { entries ->
                tronPendingCount = entries.size
                if (entries.isEmpty()) {
                    message = str(R.string.wvm_tron_no_pending)
                    onResult(true)
                    return@onSuccess
                }
                val stored = (entries.map { it.second.raw } + store.dappRequests)
                    .distinct()
                    .take(20)
                store.dappRequests = stored
                dappRequests = stored.mapNotNull {
                    runCatching { DappDecoder.decode(it) }.getOrNull()
                }
                awaitingTronTx = entries.first().first
                selectedDapp = entries.first().second
                message = str(R.string.wvm_tron_pending_loaded, entries.size)
                onResult(true)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_tron_pending_failed)
                onResult(false)
            }
        }
    }

    /** 交易发起账户，用于过滤待打包池中的无关交易。 */
    private fun tronOwnerOf(tx: JSONObject): String? =
        tx.optJSONObject("raw_data")
            ?.optJSONArray("contract")
            ?.optJSONObject(0)
            ?.optJSONObject("parameter")
            ?.optJSONObject("value")
            ?.optString("owner_address")
            ?.removePrefix("0x")
            ?.lowercase()
            ?.takeIf(String::isNotBlank)

    /** 导入其他签名方导出的已签名交易；权重足够直接进入广播，否则继续冷端签名。 */
    fun importTronSigned(payload: String, onResult: (Boolean) -> Unit) {
        val tx = normalizeTronTx(payload)
        if (tx == null) {
            message = str(R.string.wvm_tron_import_failed)
            onResult(false)
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = DappDecoder.decode(
                        buildDappRequest("tron_signTransaction", JSONArray().put(tx))
                    )
                    Triple(decoded, runCatching { TronRpc.signWeight(tronApi, tx) }.getOrNull(), tx)
                }
            }
            busy = false
            result.onSuccess { (decoded, weight, normalized) ->
                val enough = weight?.optJSONObject("result")?.optString("code") ==
                    "ENOUGH_PERMISSION"
                if (enough) {
                    tronMultisig = TronMultisig(
                        txId = normalized.optString("txID"),
                        signedJson = normalized.toString(),
                        currentWeight = weight?.optInt("current_weight", 0) ?: 0,
                        threshold = weight?.optJSONObject("permission")?.optInt("threshold", 1) ?: 1,
                        approved = approvedOf(weight),
                        enough = true
                    )
                    message = str(R.string.wvm_tron_multisig_ready)
                } else {
                    val stored = (listOf(decoded.raw) + store.dappRequests).distinct().take(20)
                    store.dappRequests = stored
                    dappRequests = stored.mapNotNull {
                        runCatching { DappDecoder.decode(it) }.getOrNull()
                    }
                    awaitingTronTx = normalized
                    selectedDapp = decoded
                    message = str(R.string.wvm_tron_multisig_loaded)
                }
                onResult(true)
            }.onFailure {
                message = it.message ?: str(R.string.wvm_tron_import_failed)
                onResult(false)
            }
        }
    }

    fun broadcastTronMultisig() {
        val pending = tronMultisig ?: return
        val signed = runCatching { JSONObject(pending.signedJson) }.getOrNull() ?: return
        broadcastTronMerged(signed, pending.txId.take(12))
    }

    fun dismissTronMultisig() {
        tronMultisig = null
    }

    private fun approvedOf(weight: JSONObject?): List<String> =
        weight?.optJSONArray("approved_list")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf(String::isNotBlank)
            }
        }.orEmpty()

    private fun normalizeTronTx(payload: String): JSONObject? {
        val root = runCatching { JSONObject(payload.trim()) }.getOrNull() ?: return null
        return listOfNotNull(
            root,
            root.optJSONObject("transaction"),
            root.optJSONArray("params")?.optJSONObject(0)
        ).firstOrNull { it.has("raw_data_hex") && it.has("raw_data") }
    }

    private fun broadcastSolanaSignature(signature: String, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { SolanaRpc.sendTransaction(solanaRpc, signature) }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_broadcast_solana_success, hash)
                forwarding = null
                addTxRecord(Chain.SOLANA.id, hash, label, str(R.string.wvm_status_broadcasted))
                loadChain(Chain.SOLANA)
            }.onFailure {
                message = str(R.string.wvm_broadcast_solana_failed, it.message ?: "")
            }
        }
    }

    private fun broadcastCosmosSignature(signature: String, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { CosmosRpc.broadcast(cosmosRest, signature) }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_broadcast_cosmos_success, hash)
                forwarding = null
                addTxRecord(Chain.COSMOS.id, hash, label, str(R.string.wvm_status_broadcasted))
                loadChain(Chain.COSMOS)
            }.onFailure {
                message = str(R.string.wvm_broadcast_cosmos_failed, it.message ?: "")
            }
        }
    }

    private fun broadcastXrpSignature(signature: String, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { XrpRpc.submit(xrpRpc, signature) }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_broadcast_xrp_success, hash)
                forwarding = null
                addTxRecord(Chain.XRP.id, hash, label, str(R.string.wvm_status_broadcasted))
                loadChain(Chain.XRP)
            }.onFailure {
                if (xrpRebuild != null && isExpiredTransaction(it.message)) {
                    busy = false
                    xrpRebuild?.invoke()
                } else {
                    message = str(R.string.wvm_broadcast_xrp_failed, it.message ?: "")
                }
            }
        }
    }

    /** 交易在冷端往返期间过期；节点错误码覆盖 TRON、XRP 与 TON。 */
    private fun isExpiredTransaction(message: String?): Boolean {
        val text = message.orEmpty().lowercase()
        return text.contains("tefmax_ledger") || text.contains("tefpast_seq") ||
            text.contains("transaction_expiration_error") || text.contains("valid_until") ||
            text.contains("exit code 36") || text.contains("expired")
    }

    private fun broadcastUtxoSignature(chain: Chain, signature: String, label: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UtxoRpc.broadcast(chain, signature) }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_utxo_broadcast_success, hash)
                forwarding = null
                addTxRecord(chain.id, hash, label, str(R.string.wvm_status_broadcasted))
            }.onFailure {
                message = str(R.string.wvm_utxo_broadcast_failed, it.message ?: "")
            }
        }
    }

    private fun broadcastTonSignature(
        signature: String,
        label: String,
        pending: TonPending? = null
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { TonRpc.sendBoc(tonApi, signature) }
            }
            result.onSuccess { hash ->
                message = str(R.string.wvm_broadcast_ton_success, hash)
                forwarding = null
                addTxRecord(Chain.TON.id, hash, label, str(R.string.wvm_status_broadcasted))
                loadChain(Chain.TON)
                pending?.let { respondTonConnect(it, signature) }
            }.onFailure {
                if (pending == null && tonRebuild != null && isExpiredTransaction(it.message)) {
                    busy = false
                    tonRebuild?.invoke()
                } else {
                    message = str(R.string.wvm_broadcast_ton_failed, it.message ?: "")
                    pending?.let {
                        TonConnectManager.respondError(
                            it.sessionId,
                            it.requestId,
                            1,
                            str(R.string.wvm_tc_broadcast_failed)
                        )
                    }
                }
            }
        }
    }

    private fun respondTonConnect(pending: TonPending, signature: String) {
        TonConnectManager.respond(pending.sessionId, pending.requestId, signature) { ok, error ->
            viewModelScope.launch {
                message = if (ok) str(R.string.wvm_tc_response_sent) else error
            }
        }
    }

    private fun addTxRecord(chain: String, hash: String, label: String, status: String) {
        val record = WatchTxRecord(
            chain = chain,
            hash = hash,
            label = label,
            amount = label,
            timestamp = System.currentTimeMillis(),
            status = status
        )
        txRecords = (listOf(record) + txRecords).distinctBy { it.chain to it.hash }.take(100)
        store.transactions = txRecords
    }

    fun clearDappSignature() {
        dappSignature = null
    }

    private var pendingWalletLink: kotlinx.coroutines.Job? = null

    /** 统一处理浏览器深链：WalletConnect 配对或 TON Connect 连接。 */
    fun handleDeepLink(uri: String) {
        pendingWalletLink?.cancel()
        val text = uri.trim()
        when {
            text.startsWith("wc:", ignoreCase = true) -> {
                pendingWalletLink = viewModelScope.launch {
                    if (WalletConnectManager.awaitReady()) pairWalletConnect(text) { }
                    else message = wcStatusDetail ?: str(R.string.wvm_wc_not_initialized)
                }
            }
            TonConnectLinks.isTonConnect(text) -> connectTon(text) { }
            else -> message = str(R.string.wvm_tc_invalid_link)
        }
    }

    /** 解析 TON Connect 深链并拉取 dApp manifest。 */
    fun connectTon(raw: String, onResult: (Boolean) -> Unit) {
        if (!TonConnectLinks.isTonConnect(raw)) {
            message = str(R.string.wvm_tc_invalid_link)
            onResult(false)
            return
        }
        message = str(R.string.wvm_tc_loading_manifest)
        TonConnectManager.propose(raw) { ok ->
            viewModelScope.launch {
                if (ok) message = null
                onResult(ok)
            }
        }
    }

    fun approveTonConnect() {
        val proposal = tonProposal ?: return
        if (tonProposalBusy) return
        val account = tonAccount() ?: run {
            message = str(R.string.wvm_no_ton_account)
            return
        }
        val publicKey = account.publicKeyHex.hexToBytesOrNull() ?: run {
            message = str(R.string.wvm_ton_missing_pubkey)
            return
        }
        tonProposalBusy = true
        viewModelScope.launch {
            val data = withContext(Dispatchers.Default) {
                val address = TonWalletV4R2.address(publicKey)
                val stateInit = android.util.Base64.encodeToString(
                    TonWalletV4R2.stateInit(publicKey).toBoc(),
                    android.util.Base64.NO_WRAP
                )
                address.toRaw() to stateInit
            }
            TonConnectManager.approve(
                proposal,
                data.first,
                account.publicKeyHex.lowercase(),
                data.second
            ) { ok, error ->
                viewModelScope.launch {
                    tonProposalBusy = false
                    if (ok) {
                        tonProposal = null
                    } else {
                        message = error
                    }
                }
            }
        }
    }

    fun rejectTonConnect() {
        val proposal = tonProposal ?: return
        TonConnectManager.reject(proposal)
        tonProposal = null
    }

    fun disconnectTon(sessionId: String) {
        TonConnectManager.disconnect(sessionId)
        message = str(R.string.wvm_disconnected)
    }

    /** dApp 通过 bridge 发来的请求；仅支持单条原生转账。 */
    private fun handleTonConnectRequest(
        sessionId: String,
        name: String,
        requestId: String,
        method: String,
        params: String
    ) {
        if (method != "sendTransaction") {
            TonConnectManager.respondError(
                sessionId,
                requestId,
                400,
                str(R.string.wvm_tc_unsupported_method)
            )
            message = str(R.string.wvm_tc_unsupported_method)
            return
        }
        val payload = runCatching { JSONObject(JSONArray(params).optString(0)) }.getOrNull()
        if (payload == null) {
            TonConnectManager.respondError(sessionId, requestId, 1, str(R.string.wvm_tc_bad_request))
            return
        }
        val network = payload.optString("network")
        if (network.isNotBlank() && network != "-239") {
            TonConnectManager.respondError(sessionId, requestId, 1, str(R.string.wvm_tc_wrong_network))
            message = str(R.string.wvm_tc_wrong_network)
            return
        }
        val messages = payload.optJSONArray("messages")
        val tonMessage = messages?.optJSONObject(0)
        if (messages == null || messages.length() != 1 || tonMessage == null) {
            TonConnectManager.respondError(sessionId, requestId, 400, str(R.string.wvm_tc_unsupported_messages))
            message = str(R.string.wvm_tc_unsupported_messages)
            return
        }
        val address = tonMessage.optString("address")
        val amountText = tonMessage.optString("amount")
        val hasPayload = tonMessage.optString("payload").isNotBlank() ||
            tonMessage.optString("stateInit").isNotBlank() ||
            tonMessage.has("extra_currency")
        if (address.isBlank() || amountText.isBlank() || hasPayload) {
            TonConnectManager.respondError(sessionId, requestId, 400, str(R.string.wvm_tc_unsupported_messages))
            message = str(R.string.wvm_tc_unsupported_messages)
            return
        }
        val validUntil = payload.opt("valid_until")?.toString()?.toLongOrNull()
        if (validUntil != null && validUntil <= System.currentTimeMillis() / 1000) {
            TonConnectManager.respondError(sessionId, requestId, 300, str(R.string.wvm_tc_expired))
            return
        }
        val account = tonAccount() ?: run {
            TonConnectManager.respondError(sessionId, requestId, 1, str(R.string.wvm_no_ton_account))
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    TonAddress.parse(address)
                    val amount = amountText.toBigIntegerOrNull()
                        ?: error(str(R.string.wvm_invalid_amount))
                    if (amount.signum() <= 0) error(str(R.string.wvm_amount_must_be_positive))
                    if (amount > BigInteger.valueOf(1_000_000_000_000_000_000L)) {
                        error(str(R.string.wvm_amount_out_of_range))
                    }
                    val ownAddress = tonAddress(account)
                    val from = payload.optString("from")
                    if (from.isNotBlank() &&
                        TonAddress.parse(from) != TonAddress.parse(ownAddress)
                    ) {
                        error(str(R.string.wvm_tc_wrong_account))
                    }
                    val state = TonRpc.wallet(tonApi, ownAddress)
                    // 首次部署（seqno 为 0）时 V4R2 约定 valid_until 为全 1，
                    // dApp 给的有效期在此场景下必须被覆盖，否则冷端会拒绝签名。
                    val expiry = if (state.seqno == 0L) {
                        0xFFFFFFFFL
                    } else {
                        validUntil?.coerceAtMost(0xFFFFFFFFL)
                            ?: (System.currentTimeMillis() / 1000 + 90).coerceAtMost(0xFFFFFFFFL)
                    }
                    val param = JSONObject()
                        .put("from", ownAddress)
                        .put("to", address)
                        .put("amountNano", amount.toString())
                        .put("seqno", state.seqno.toString())
                        .put("validUntil", expiry.toString())
                        .put("stateInit", !state.deployed)
                    JSONObject()
                        .put("method", "ton_signTransaction")
                        .put("params", JSONArray().put(param))
                        .put("chainId", "ton:mainnet")
                        .put("tonTopic", sessionId)
                        .put("tonId", requestId)
                        .put("peer", name)
                        .toString()
                }
            }
            result.onSuccess { raw ->
                val decoded = runCatching { DappDecoder.decode(raw) }.getOrElse {
                    TonConnectManager.respondError(sessionId, requestId, 1, str(R.string.wvm_tc_bad_request))
                    return@onSuccess
                }
                val stored = (listOf(decoded.raw) + store.dappRequests).distinct().take(20)
                store.dappRequests = stored
                dappRequests = stored.mapNotNull {
                    runCatching { DappDecoder.decode(it) }.getOrNull()
                }
                selectedDapp = decoded
                message = str(R.string.wvm_tc_request_received, name)
            }.onFailure {
                TonConnectManager.respondError(
                    sessionId,
                    requestId,
                    1,
                    it.message ?: str(R.string.wvm_tc_bad_request)
                )
                message = it.message ?: str(R.string.wvm_tc_bad_request)
            }
        }
    }

    private fun String.hexToBytesOrNull(): ByteArray? {
        if (length != 64 || !matches(Regex("^[0-9a-fA-F]+$"))) return null
        return ByteArray(32) { index ->
            substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun pairWalletConnect(uri: String, onResult: (Boolean) -> Unit) {
        WalletConnectManager.pair(uri) { ok, error ->
            viewModelScope.launch {
                message = if (ok) str(R.string.wvm_connecting_dapp) else error
                onResult(ok)
            }
        }
    }

    /** TronLink WalletConnect 使用的 TRON 主网账户地址。 */
    fun walletConnectTronAddress(): String? = tronAccount()?.address

    fun approveWalletConnect() {
        val proposal = wcProposal ?: return
        val requiresEvm = proposal.requiredNamespaces.containsKey("eip155") ||
            (proposal.requiredNamespaces.isEmpty() && proposal.optionalNamespaces.containsKey("eip155"))
        val requiresTron = proposal.requiredNamespaces.containsKey("tron") ||
            (proposal.requiredNamespaces.isEmpty() && proposal.optionalNamespaces.containsKey("tron"))
        val evmAddress = if (requiresEvm) {
            selectedWallet?.takeIf { it.evmAddress != null }?.evmAddress
                ?: wallets.firstOrNull { it.evmAddress != null }?.evmAddress
        } else {
            null
        }
        if (requiresEvm && evmAddress == null) {
            message = str(R.string.wvm_reexport_for_evm)
            return
        }
        val tronAddress = if (requiresTron) walletConnectTronAddress() else null
        if (requiresTron && tronAddress == null) {
            message = str(R.string.wvm_no_tron_account)
            return
        }
        if (wcProposalBusy) return
        wcProposalBusy = true
        WalletConnectManager.approve(proposal, evmAddress, tronAddress) { ok, error ->
            viewModelScope.launch {
                wcProposalBusy = false
                if (ok) {
                    wcProposal = null
                    message = str(R.string.wvm_dapp_connected, proposal.name)
                } else {
                    message = error
                }
            }
        }
    }

    fun rejectWalletConnect() {
        wcProposal?.let { WalletConnectManager.reject(it) }
        wcProposal = null
    }

    fun disconnectWalletConnect(topic: String) {
        WalletConnectManager.disconnect(topic) { ok, error ->
            viewModelScope.launch {
                message = if (ok) str(R.string.wvm_disconnected) else error
                if (ok) wcSessions = wcSessions.filterNot { it.topic == topic }
            }
        }
    }

    private fun handleWalletConnectRequest(request: Wallet.Model.SessionRequest) {
        val peer = request.peerMetaData?.name ?: "dApp"
        val raw = buildString {
            append("{\"method\":")
            append(JSONObject.quote(request.request.method))
            append(",\"params\":")
            append(request.request.params)
            append(",\"chainId\":")
            append(JSONObject.quote(request.chainId.orEmpty()))
            append(",\"peer\":")
            append(JSONObject.quote(peer))
            append(",\"wcTopic\":")
            append(JSONObject.quote(request.topic))
            append(",\"wcId\":")
            append(request.request.id)
            append('}')
        }
        val decoded = runCatching { DappDecoder.decode(raw) }.getOrElse {
            WalletConnectManager.respondError(
                request.topic,
                request.request.id,
                4200,
                str(R.string.wvm_wc_request_undecodable)
            )
            message = str(R.string.wvm_wc_request_rejected)
            return
        }
        val stored = (listOf(decoded.raw) + store.dappRequests).distinct().take(20)
        store.dappRequests = stored
        dappRequests = stored.mapNotNull {
            runCatching { DappDecoder.decode(it) }.getOrNull()
        }
        selectedDapp = decoded
        message = str(R.string.wvm_wc_request_received, peer)
    }

    private fun respondWalletConnect(pending: DappRequest, result: DappSignature) {
        val json = runCatching { JSONObject(pending.raw) }.getOrNull()
        val topic = json?.optString("wcTopic").orEmpty()
        val id = json?.optLong("wcId") ?: -1L
        if (topic.isBlank() || id < 0L) {
            message = str(R.string.wvm_signature_missing_wc_info)
            return
        }
        if (pending.rawMethod == "tron_signMessage") {
            val payload = JSONObject().put("signature", result.signature).toString()
            WalletConnectManager.respond(topic, id, payload) { ok, error ->
                viewModelScope.launch {
                    message = if (ok) str(R.string.wvm_signature_returned) else error
                }
            }
            return
        }
        if (pending.rawMethod == "tron_signTransaction" ||
            pending.rawMethod == "tron_sendTransaction"
        ) {
            val signed = tronSignedTransaction(pending.raw, result.signature)
            if (signed == null) {
                WalletConnectManager.respondError(topic, id, -32000, str(R.string.wvm_tron_sign_failed))
                message = str(R.string.wvm_tron_sign_failed)
                return
            }
            if (pending.rawMethod == "tron_signTransaction") {
                WalletConnectManager.respond(topic, id, signed.toString()) { ok, error ->
                    viewModelScope.launch {
                        message = if (ok) str(R.string.wvm_signature_returned) else error
                    }
                }
            } else {
                viewModelScope.launch {
                    val broadcast = withContext(Dispatchers.IO) {
                        runCatching { TronRpc.broadcast(tronApi, signed) }
                    }
                    broadcast.onSuccess { response ->
                        val hash = response.optString("txid").ifBlank {
                            response.optJSONObject("transaction")?.optString("txID").orEmpty()
                        }
                        WalletConnectManager.respond(topic, id, hash) { ok, error ->
                            viewModelScope.launch {
                                message = if (ok) str(R.string.wvm_broadcast_wc_success, hash) else error
                            }
                        }
                    }.onFailure {
                        WalletConnectManager.respondError(
                            topic,
                            id,
                            -32000,
                            it.message ?: str(R.string.wvm_broadcast_failed_plain)
                        )
                        message = str(R.string.wvm_broadcast_failed, it.message ?: "")
                    }
                }
            }
            return
        }
        if (pending.rawMethod != "eth_sendTransaction") {
            WalletConnectManager.respond(topic, id, result.signature) { ok, error ->
                viewModelScope.launch {
                    message = if (ok) str(R.string.wvm_signature_returned) else error
                }
            }
            return
        }
        viewModelScope.launch {
            val chain = pending.chainId?.let { "eip155:$it" }
            val broadcast = withContext(Dispatchers.IO) {
                runCatching { EvmRpc.sendRawTransaction(chain, result.signature) }
            }
            broadcast.onSuccess { hash ->
                WalletConnectManager.respond(topic, id, hash) { ok, error ->
                    viewModelScope.launch {
                        message = if (ok) str(R.string.wvm_broadcast_wc_success, hash) else error
                    }
                }
            }.onFailure {
                WalletConnectManager.respondError(topic, id, -32000, it.message ?: str(R.string.wvm_broadcast_failed_plain))
                message = str(R.string.wvm_broadcast_failed, it.message ?: "")
            }
        }
    }

    /** 将冷端返回的 0x 签名合并进 TronLink 请求中的交易对象。 */
    private fun tronSignedTransaction(raw: String, signature: String): JSONObject? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val params = root.opt("params")
        val holder = when (params) {
            is JSONObject -> params
            is JSONArray -> params.optJSONObject(0)
            else -> null
        } ?: return null
        val wrapper = holder.optJSONObject("transaction")
        val tx = when {
            wrapper == null -> holder
            wrapper.has("transaction") -> wrapper.optJSONObject("transaction")
            else -> wrapper
        } ?: return null
        val signatures = tx.optJSONArray("signature") ?: JSONArray()
        signatures.put(signature.removePrefix("0x"))
        tx.put("signature", signatures)
        return tx
    }

    private fun clearWalletSnapshot() {
        openToken++
        syncing = false
        loading = false
        lastSynced = null
        feeRequest++
        suggestedFeeRate = null
        balanceSat = null
        transactions = emptyList()
        receiveAddress = null
        receiveIndex = 0
    }

    private fun open(id: String) {
        val config = wallets.firstOrNull { it.id == id } ?: return
        clearWalletSnapshot()
        val token = openToken
        if (config.isAddressOnly) {
            wallet?.close()
            wallet = null
            receiveAddress = config.watchedAddress
            pendingCreate?.invoke(true)
            pendingCreate = null
            sync()
            return
        }
        loading = true
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                runCatching { WatchWallet.open(getApplication(), config) }
            }
            if (token != openToken) {
                opened.getOrNull()?.close()
                return@launch
            }
            loading = false
            opened.onSuccess {
                // 防御性关闭：异步打开期间旧钱包可能尚未释放。
                wallet?.close()
                wallet = it
                lastSynced = null
                loadLocal()
                pendingCreate?.invoke(true)
                pendingCreate = null
            }.onFailure {
                // 失败详情仅进入本地化消息，不写日志（避免泄漏地址/节点信息）。
                message = str(R.string.wvm_open_wallet_failed, "${it.javaClass.simpleName} ${it.message.orEmpty()}")
                pendingCreate?.invoke(false)
                pendingCreate = null
            }
        }
    }

    private fun loadLocal(syncedAt: Long? = null) {
        val current = wallet ?: return
        val read = ++localRead
        viewModelScope.launch {
            val index = store.receiveIndex(current.config.id)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    current.revealReceive(index)
                    LocalSnapshot(
                        balance = current.balanceSat(),
                        transactions = current.transactions(),
                        address = current.receiveAddress(index),
                        index = index
                    )
                }
            }
            if (wallet !== current || read != localRead) return@launch
            result.onSuccess {
                if (syncedAt != null) lastSynced = syncedAt
                balanceSat = knownBtcBalance(it.balance, it.transactions.isNotEmpty(), lastSynced != null)
                transactions = it.transactions
                if (it.index >= receiveIndex) {
                    receiveAddress = it.address
                    receiveIndex = it.index
                }
            }.onFailure {
                message = str(R.string.wvm_read_wallet_failed, it.message ?: "")
            }
        }
    }

    override fun onCleared() {
        TonConnectManager.listener = null
        WalletConnectManager.listener = null
        wallet?.close()
        wallet = null
        closeMoneroWallet()
        super.onCleared()
    }

    private data class LocalSnapshot(
        val balance: Long,
        val transactions: List<WatchTx>,
        val address: String?,
        val index: Int
    )

    private data class AddressSnapshot(
        val balance: Long,
        val transactions: List<WatchTx>
    )

    data class TronDelegation(
        val receiver: String,
        val bandwidthSun: Long,
        val energySun: Long,
        val bandwidthExpire: Long,
        val energyExpire: Long
    )

    private data class TronSnapshot(
        val balance: BigInteger,
        val tokens: Map<String, BigInteger>,
        val state: TronState,
        val permissions: TronPermissions?,
        val delegations: List<TronDelegation>
    )

    data class TronState(
        val bandwidth: Long,
        val energy: Long,
        val frozenBandwidth: Long,
        val frozenEnergy: Long,
        val rewards: Long,
        val voteCount: Long,
        val votes: List<Pair<String, Long>>,
        val ownerThreshold: Int = 1,
        val ownerKeyCount: Int = 0,
        val activeThreshold: Int = 1,
        val activeKeyCount: Int = 0,
        val activePermissionId: Int = 2
    ) {
        val isMultisig: Boolean
            get() = ownerThreshold > 1 || ownerKeyCount > 1 ||
                activeThreshold > 1 || activeKeyCount > 1
    }

    data class TronPermissionKey(val address: String, val weight: Int)

    data class TronPermissionDraft(
        val type: Int,
        val id: Int,
        val name: String,
        val threshold: Int,
        val parentId: Int,
        val operations: String,
        val keys: List<TronPermissionKey>
    )

    data class TronPermissions(
        val owner: TronPermissionDraft,
        val actives: List<TronPermissionDraft>
    )

    data class TronMultisig(
        val txId: String,
        val signedJson: String,
        val currentWeight: Int,
        val threshold: Int,
        val approved: List<String>,
        val enough: Boolean
    )

    private data class MergeOutcome(
        val combined: String,
        val txHex: String?,
        val txid: String?
    )

    private fun quantity(value: BigInteger): String = "0x" + value.toString(16)

    private fun addressWord(address: String): String =
        address.removePrefix("0x").lowercase().padStart(64, '0')

    private fun uintWord(value: BigInteger): String =
        value.toString(16).padStart(64, '0')

    private fun str(id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private companion object {
        val FINGERPRINTED_KEY = Regex("""^\[[0-9a-fA-F]{8}/[^\]]*\].+$""")
        val ADDRESS_0X = Regex("^0x[0-9a-fA-F]{40}$")
        val TRON_TX_ID = Regex("^[0-9a-f]{64}$")
        const val RPC_PARALLEL = 4
        const val WITNESS_CACHE_MS = 5 * 60_000L

        /** Stake 2.0 锁定代理的最短期限：3 天。 */
        const val TRON_LOCK_MIN_DAYS = 3
        const val SECONDS_PER_DAY = 24 * 60 * 60L
    }
}

/** 已连接的 WalletConnect 会话摘要。 */
data class WcSession(
    val topic: String,
    val name: String,
    val url: String,
    val chains: List<String>
)
