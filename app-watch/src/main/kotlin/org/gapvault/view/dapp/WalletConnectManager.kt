package org.gapvault.view.dapp

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.walletconnect.android.Core
import com.walletconnect.android.CoreClient
import com.walletconnect.android.relay.ConnectionType
import com.walletconnect.web3.wallet.client.Wallet
import com.walletconnect.web3.wallet.client.Web3Wallet
import org.gapvault.view.BuildConfig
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
    private var initialized = false
    private var delegateSet = false

    var listener: Listener? = null
        set(value) {
            field = value
            if (value != null && initialized) {
                postSessions()
            }
        }

    val isReady: Boolean
        get() = initialized

    private val delegate = object : Web3Wallet.WalletDelegate {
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

        override fun onAuthRequest(
            authRequest: Wallet.Model.AuthRequest,
            verifyContext: Wallet.Model.VerifyContext
        ) = Unit

        override fun onSessionSettleResponse(
            settleSessionResponse: Wallet.Model.SettledSessionResponse
        ) {
            postSessions()
        }

        override fun onSessionUpdateResponse(
            sessionUpdateResponse: Wallet.Model.SessionUpdateResponse
        ) = Unit

        override fun onConnectionStateChange(state: Wallet.Model.ConnectionState) {
            if (state.isAvailable && initialized) {
                main.post { listener?.onStatus(Status.READY, null) }
                postSessions()
            }
        }

        override fun onError(error: Wallet.Model.Error) {
            main.post {
                listener?.onStatus(Status.ERROR, error.throwable.message ?: rpcString(R.string.wvm_wc_error))
            }
        }
    }

    /** 进程内只初始化一次；重复调用安全。 */
    fun initialize(application: Application, projectId: String) {
        if (initialized) return
        if (projectId.isBlank()) {
            fail(rpcString(R.string.wvm_wc_missing_project_id))
            return
        }
        initialized = true
        main.post { listener?.onStatus(Status.CONNECTING, null) }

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
                onError = { error -> fail(error.throwable.message ?: rpcString(R.string.wvm_wc_relay_failed)) }
            )
            initializeWallet(0)
        }.onFailure { fail(it.message ?: rpcString(R.string.wvm_wc_init_failed)) }
    }

    /** CoreClient 初始化是异步的，Web3Wallet 需在其就绪后重试初始化。 */
    private fun initializeWallet(attempt: Int) {
        runCatching {
            Web3Wallet.initialize(
                Wallet.Params.Init(CoreClient),
                onSuccess = {
                    runCatching {
                        if (!delegateSet) {
                            Web3Wallet.setWalletDelegate(delegate)
                            delegateSet = true
                        }
                    }
                    main.post { listener?.onStatus(Status.READY, null) }
                    postSessions()
                },
                onError = { error ->
                    if (attempt < MAX_INIT_ATTEMPTS) {
                        main.postDelayed({ initializeWallet(attempt + 1) }, INIT_RETRY_DELAY_MS)
                    } else {
                        fail(error.throwable.message ?: rpcString(R.string.wvm_wc_init_failed))
                    }
                }
            )
        }.onFailure { error ->
            if (attempt < MAX_INIT_ATTEMPTS) {
                main.postDelayed({ initializeWallet(attempt + 1) }, INIT_RETRY_DELAY_MS)
            } else {
                fail(error.message ?: rpcString(R.string.wvm_wc_init_failed))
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
        Web3Wallet.pair(
            Wallet.Params.Pair(text),
            onSuccess = { onResult(true, null) },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_pair_failed)) }
        )
    }

    fun approve(
        proposal: Wallet.Model.SessionProposal,
        address: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val required = proposal.requiredNamespaces["eip155"]
        val optional = proposal.optionalNamespaces["eip155"]
        if (proposal.requiredNamespaces.keys.any { it != "eip155" }) {
            onResult(false, rpcString(R.string.wvm_wc_evm_only))
            return
        }
        val requiredChains = required?.chains.orEmpty()
        if (requiredChains.any { it !in SUPPORTED_CHAINS }) {
            onResult(false, rpcString(R.string.wvm_wc_unsupported_chain))
            return
        }
        val requiredMethods = required?.methods.orEmpty()
        if (requiredMethods.any { it !in SUPPORTED_METHODS }) {
            onResult(false, rpcString(R.string.wvm_wc_unsupported_method))
            return
        }
        val requiredEvents = required?.events.orEmpty()
        if (requiredEvents.any { it !in SUPPORTED_EVENTS }) {
            onResult(false, rpcString(R.string.wvm_wc_unsupported_event))
            return
        }
        val chains = (requiredChains + optional?.chains.orEmpty())
            .distinct()
            .filter { it in SUPPORTED_CHAINS }
            .ifEmpty { listOf("eip155:1") }
        val accounts = chains.map { "$it:$address" }
        val namespaces = mapOf(
            "eip155" to Wallet.Model.Namespace.Session(
                chains = chains,
                accounts = accounts,
                methods = SUPPORTED_METHODS,
                events = SUPPORTED_EVENTS
            )
        )
        Web3Wallet.approveSession(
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
        Web3Wallet.rejectSession(
            Wallet.Params.SessionReject(proposal.proposerPublicKey, reason),
            onSuccess = {},
            onError = {}
        )
    }

    fun respond(topic: String, id: Long, result: String, onResult: (Boolean, String?) -> Unit) {
        Web3Wallet.respondSessionRequest(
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
        Web3Wallet.respondSessionRequest(
            Wallet.Params.SessionRequestResponse(
                sessionTopic = topic,
                jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcError(id, code, message)
            ),
            onSuccess = { onResult(true, null) },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_respond_error_failed)) }
        )
    }

    fun disconnect(topic: String, onResult: (Boolean, String?) -> Unit) {
        Web3Wallet.disconnectSession(
            Wallet.Params.SessionDisconnect(topic),
            onSuccess = {
                onResult(true, null)
                postSessions()
            },
            onError = { error -> onResult(false, error.throwable.message ?: rpcString(R.string.wvm_wc_disconnect_failed)) }
        )
    }

    fun sessions(): List<Wallet.Model.Session> =
        runCatching { Web3Wallet.getListOfActiveSessions() }.getOrDefault(emptyList())

    private fun postSessions() {
        if (!initialized) return
        val active = sessions()
        main.post { listener?.onSessionsChanged(active) }
    }

    private fun fail(message: String) {
        main.post { listener?.onStatus(Status.ERROR, message) }
    }

    private const val MAX_INIT_ATTEMPTS = 12
    private const val INIT_RETRY_DELAY_MS = 500L

    private val SUPPORTED_CHAINS = setOf(
        "eip155:1", "eip155:10", "eip155:56", "eip155:137", "eip155:250",
        "eip155:324", "eip155:8453", "eip155:42161", "eip155:43114",
        "eip155:59144", "eip155:534352", "eip155:5000", "eip155:81457"
    )

    private val SUPPORTED_METHODS = listOf(
        "eth_sendTransaction",
        "eth_signTransaction",
        "personal_sign",
        "eth_signTypedData",
        "eth_signTypedData_v3",
        "eth_signTypedData_v4"
    )

    private val SUPPORTED_EVENTS = listOf("chainChanged", "accountsChanged")
}
