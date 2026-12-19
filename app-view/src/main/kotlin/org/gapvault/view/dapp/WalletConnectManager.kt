package org.gapvault.view.dapp

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.reown.android.Core
import com.reown.android.CoreClient
import com.reown.android.relay.ConnectionType
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import org.gapvault.core.network.NetworkCatalog
import org.gapvault.view.R

/**
 * WalletConnect v2 钱包端。
 *
 * 仅观察端使用；只收发会话与请求，私钥始终留在冷端。
 */
object WalletConnectManager {

    enum class Status { IDLE, CONNECTING, READY, ERROR }

    interface Listener {
        fun onStatus(status: Status, detail: String?)
        fun onProposal(proposal: Wallet.Model.SessionProposal)
        fun onRequest(request: Wallet.Model.SessionRequest)
        fun onSessionDeleted(topic: String)
        fun onSessionsChanged(sessions: List<Wallet.Model.Session>)
    }

    private val main = Handler(Looper.getMainLooper())
    private val startup = WalletConnectStartup()
    @Volatile private var initialized = false

    private var status = Status.IDLE
    private var statusDetail: String? = null

    private fun report(value: Status, detail: String? = null) {
        status = value
        statusDetail = detail
        listener?.onStatus(value, detail)
    }

    var listener: Listener? = null
        set(value) {
            field = value
            if (value != null) {
                value.onStatus(status, statusDetail)
                if (initialized) postSessions()
            }
        }

    internal suspend fun awaitReady(): Boolean = startup.awaitReady()

    private val delegate = object : WalletKit.WalletDelegate {
        override fun onSessionProposal(
            sessionProposal: Wallet.Model.SessionProposal,
            verifyContext: Wallet.Model.VerifyContext
        ) {
            main.post { listener?.onProposal(sessionProposal) }
        }

        override fun onSessionRequest(
            sessionRequest: Wallet.Model.SessionRequest,
            verifyContext: Wallet.Model.VerifyContext
        ) {
            main.post { listener?.onRequest(sessionRequest) }
        }

        override fun onSessionDelete(sessionDelete: Wallet.Model.SessionDelete) {
            if (sessionDelete is Wallet.Model.SessionDelete.Success) {
                main.post {
                    listener?.onSessionDeleted(sessionDelete.topic)
                    postSessions()
                }
            }
        }

        override fun onSessionExtend(session: Wallet.Model.Session) {
            postSessions()
        }

        override fun onSessionSettleResponse(
            settleSessionResponse: Wallet.Model.SettledSessionResponse
        ) {
            postSessions()
        }

        override fun onSessionUpdateResponse(
            sessionUpdateResponse: Wallet.Model.SessionUpdateResponse
        ) = Unit

        override fun onConnectionStateChange(state: Wallet.Model.ConnectionState) {
            main.post {
                if (initialized) {
                    report(if (state.isAvailable) Status.READY else Status.CONNECTING)
                    if (state.isAvailable) postSessions()
                }
            }
        }

        override fun onError(error: Wallet.Model.Error) {
            main.post {
                report(Status.ERROR, error.throwable.message ?: rpcString(R.string.wvm_wc_error))
            }
        }
    }

    /** 进程内只初始化一次；重复调用安全。 */
    internal fun initialize(application: Application, projectId: String): WalletConnectStartup.Action {
        val action = startup.configure(projectId)
        when (action) {
            WalletConnectStartup.Action.DISABLED -> fail(rpcString(R.string.wvm_wc_missing_project_id))
            WalletConnectStartup.Action.REUSE, WalletConnectStartup.Action.RESTART -> Unit
            WalletConnectStartup.Action.START -> start(application, projectId)
        }
        return action
    }

    private fun start(application: Application, projectId: String) {
        main.post { report(Status.CONNECTING, null) }

        val metadata = Core.Model.AppMetaData(
            name = "View",
            description = rpcString(R.string.wvm_wc_metadata_description),
            url = "https://gapvault.local",
            icons = emptyList(),
            redirect = null
        )
        runCatching {
            CoreClient.initialize(
                application = application,
                projectId = projectId,
                metaData = metadata,
                connectionType = ConnectionType.AUTOMATIC,
                telemetryEnabled = false,
                onError = { error -> fail(error.throwable.message ?: rpcString(R.string.wvm_wc_relay_failed)) }
            )
            initializeWallet(0)
        }.onFailure { failStartup(it.message) }
    }

    /** CoreClient 初始化是异步的，WalletKit 需在其就绪后重试初始化。 */
    private fun initializeWallet(attempt: Int) {
        runCatching {
            WalletKit.initialize(
                Wallet.Params.Init(CoreClient),
                onSuccess = {
                    runCatching { WalletKit.setWalletDelegate(delegate) }
                        .onSuccess {
                            initialized = true
                            startup.finish(true)
                            main.post { report(Status.READY, null) }
                            postSessions()
                        }
                        .onFailure { failStartup(it.message) }
                },
                onError = { error ->
                    if (attempt < MAX_INIT_ATTEMPTS) {
                        main.postDelayed({ initializeWallet(attempt + 1) }, INIT_RETRY_DELAY_MS)
                    } else {
                        failStartup(error.throwable.message)
                    }
                }
            )
        }.onFailure { error ->
            if (attempt < MAX_INIT_ATTEMPTS) {
                main.postDelayed({ initializeWallet(attempt + 1) }, INIT_RETRY_DELAY_MS)
            } else {
                failStartup(error.message)
            }
        }
    }

    fun pair(uri: String, onResult: (Boolean, String?) -> Unit) {
        val text = uri.trim()
        if (!text.startsWith("wc:", ignoreCase = true)) {
            onResult(false, rpcString(R.string.wvm_wc_invalid_uri))
            return
        }
        if (!initialized) {
            onResult(false, rpcString(R.string.wvm_wc_not_initialized))
            return
        }
        try {
            WalletKit.pair(
                Wallet.Params.Pair(text),
                onSuccess = { onResult(true, null) },
                onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_pair_failed)) }
            )
        } catch (error: Exception) {
            onResult(false, error.message ?: rpcString(R.string.wvm_wc_pair_failed))
        }
    }

    fun approve(
        proposal: Wallet.Model.SessionProposal,
        evmAddress: String?,
        tronAddress: String?,
        onResult: (Boolean, String?) -> Unit
    ) {
        val requiredEvm = proposal.requiredNamespaces["eip155"]
        val optionalEvm = proposal.optionalNamespaces["eip155"]
        val requiredTron = proposal.requiredNamespaces["tron"]
        val optionalTron = proposal.optionalNamespaces["tron"]
        if (proposal.requiredNamespaces.keys.any { it != "eip155" && it != "tron" }) {
            onResult(false, rpcString(R.string.wvm_wc_evm_only))
            return
        }
        if (requiredEvm != null) {
            if (requiredEvm.chains.orEmpty().any { it !in SUPPORTED_CHAINS }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_chain))
                return
            }
            if (requiredEvm.methods.orEmpty().any { it !in SUPPORTED_METHODS }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_method))
                return
            }
            if (requiredEvm.events.orEmpty().any { it !in SUPPORTED_EVENTS }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_event))
                return
            }
            if (evmAddress.isNullOrBlank()) {
                onResult(false, rpcString(R.string.wvm_reexport_for_evm))
                return
            }
        }
        if (requiredTron != null) {
            if (requiredTron.chains.orEmpty().any { it != TRON_CHAIN }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_chain))
                return
            }
            if (requiredTron.methods.orEmpty().any { it !in TRON_METHODS }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_method))
                return
            }
            if (requiredTron.events.orEmpty().any { it.isNotEmpty() }) {
                onResult(false, rpcString(R.string.wvm_wc_unsupported_event))
                return
            }
            if (tronAddress.isNullOrBlank()) {
                onResult(false, rpcString(R.string.wvm_no_tron_account))
                return
            }
        }
        val namespaces = mutableMapOf<String, Wallet.Model.Namespace.Session>()
        val evmChains = (requiredEvm?.chains.orEmpty() + optionalEvm?.chains.orEmpty())
            .distinct()
            .filter { it in SUPPORTED_CHAINS }
            .ifEmpty { if (requiredEvm != null || optionalEvm != null) listOf("eip155:1") else emptyList() }
        if (evmChains.isNotEmpty() && !evmAddress.isNullOrBlank()) {
            namespaces["eip155"] = Wallet.Model.Namespace.Session(
                chains = evmChains,
                accounts = evmChains.map { "$it:$evmAddress" },
                methods = SUPPORTED_METHODS,
                events = SUPPORTED_EVENTS
            )
        }
        if ((requiredTron != null || optionalTron != null) && !tronAddress.isNullOrBlank()) {
            namespaces["tron"] = Wallet.Model.Namespace.Session(
                chains = listOf(TRON_CHAIN),
                accounts = listOf("$TRON_CHAIN:$tronAddress"),
                methods = TRON_METHODS,
                events = emptyList()
            )
        }
        if (namespaces.isEmpty()) {
            onResult(false, rpcString(R.string.wvm_wc_unsupported_chain))
            return
        }
        WalletKit.approveSession(
            Wallet.Params.SessionApprove(
                proposerPublicKey = proposal.proposerPublicKey,
                namespaces = namespaces,
                relayProtocol = proposal.relayProtocol
            ),
            onSuccess = {
                onResult(true, null)
                postSessions()
            },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_approve_failed)) }
        )
    }

    fun reject(proposal: Wallet.Model.SessionProposal, reason: String = rpcString(R.string.wvm_wc_rejected_by_user)) {
        WalletKit.rejectSession(
            Wallet.Params.SessionReject(proposal.proposerPublicKey, reason),
            onSuccess = {},
            onError = {}
        )
    }

    fun respond(topic: String, id: Long, result: String, onResult: (Boolean, String?) -> Unit) {
        WalletKit.respondSessionRequest(
            Wallet.Params.SessionRequestResponse(
                sessionTopic = topic,
                jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcResult(id, result)
            ),
            onSuccess = { onResult(true, null) },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_respond_failed)) }
        )
    }

    fun respondError(
        topic: String,
        id: Long,
        code: Int,
        message: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        WalletKit.respondSessionRequest(
            Wallet.Params.SessionRequestResponse(
                sessionTopic = topic,
                jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcError(id, code, message)
            ),
            onSuccess = { onResult(true, null) },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_respond_error_failed)) }
        )
    }

    fun disconnect(topic: String, onResult: (Boolean, String?) -> Unit) {
        WalletKit.disconnectSession(
            Wallet.Params.SessionDisconnect(topic),
            onSuccess = {
                onResult(true, null)
                postSessions()
            },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_disconnect_failed)) }
        )
    }

    fun sessions(): List<Wallet.Model.Session> =
        runCatching { WalletKit.getListOfActiveSessions() }.getOrDefault(emptyList())

    private fun postSessions() {
        if (!initialized) return
        val active = sessions()
        main.post { listener?.onSessionsChanged(active) }
    }

    private fun failStartup(detail: String?) {
        startup.finish(false)
        fail(detail ?: rpcString(R.string.wvm_wc_init_failed))
    }

    private fun fail(message: String) {
        main.post { report(Status.ERROR, message) }
    }

    private const val MAX_INIT_ATTEMPTS = 12
    private const val INIT_RETRY_DELAY_MS = 500L

    /** 与 NetworkCatalog 的 EVM 网络目录保持一致，避免会话支持范围漂移。 */
    private val SUPPORTED_CHAINS: Set<String> =
        NetworkCatalog.evmChainIds.mapTo(mutableSetOf()) { "eip155:$it" }

    private val SUPPORTED_METHODS = listOf(
        "eth_sendTransaction",
        "eth_signTransaction",
        "personal_sign",
        "eth_signTypedData",
        "eth_signTypedData_v3",
        "eth_signTypedData_v4"
    )

    private val SUPPORTED_EVENTS = listOf("chainChanged", "accountsChanged")

    private const val TRON_CHAIN = "tron:0x2b6653dc"

    private val TRON_METHODS = listOf("tron_signTransaction", "tron_signMessage")
}
