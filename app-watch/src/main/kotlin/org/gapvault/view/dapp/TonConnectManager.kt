package org.gapvault.view.dapp

import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.gapvault.core.ton.connect.NaclBox
import org.gapvault.core.ton.connect.TonConnectLink
import org.gapvault.core.ton.connect.TonConnectLinks
import org.gapvault.core.ton.connect.TonConnectManifest
import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * TON Connect 2.0 钱包端会话。
 *
 * 协议实现依据 `ton-connect/spec`：深链携带 `ConnectRequest`，
 * 后续消息经 HTTP bridge 以 NaCl box 端到端加密传输。
 * 私钥仅存在于观察端会话内，冷端不参与连接协商。
 */
object TonConnectManager {

    /**
     * dApp 未在连接请求里指定 bridge 时使用的默认值。
     *
     * TON Connect 默认 bridge 有多个等价部署；这里选用 Cloudflare 前端的
     * `bridge.tonapi.io`，可达性优于仅 AWS 单一区域的 `connect.ton.org`。
     */
    private const val DEFAULT_BRIDGE_URL = "https://bridge.tonapi.io/bridge"
    private const val TTL = "300"
    private const val PROTOCOL_VERSION = 2

    data class Proposal(
        val link: TonConnectLink,
        val manifest: TonConnectManifest
    )

    data class SessionInfo(
        val id: String,
        val name: String,
        val url: String,
        val address: String
    )

    interface Listener {
        fun onProposal(proposal: Proposal)
        fun onRequest(sessionId: String, name: String, requestId: String, method: String, params: String)
        fun onSessionsChanged(sessions: List<SessionInfo>)
        fun onMessage(message: String)
        fun onError(message: String)
    }

    private class Session(
        val dappClientId: String,
        val privateKey: ByteArray,
        val publicKey: String,
        val name: String,
        val url: String,
        val address: String,
        val bridgeUrl: String
    ) {
        @Volatile
        var active = true

        @Volatile
        var connection: HttpURLConnection? = null

        @Volatile
        var worker: Thread? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val sessions = ConcurrentHashMap<String, Session>()

    @Volatile
    var listener: Listener? = null
        set(value) {
            field = value
            if (value != null) postSessions()
        }

    /** 解析深链并拉取 manifest；成功后回调连接确认。 */
    fun propose(raw: String, onResult: (Boolean) -> Unit) {
        thread(name = "ton-connect-propose") {
            runCatching {
                val link = TonConnectLinks.parse(raw)
                val manifest = fetchManifest(link.manifestUrl)
                main.post {
                    listener?.onProposal(Proposal(link, manifest))
                    onResult(true)
                }
            }.onFailure { error ->
                main.post {
                    listener?.onError(error.message ?: rpcString(R.string.wvm_tc_manifest_failed))
                    onResult(false)
                }
            }
        }
    }

    /** 用户确认后生成会话密钥并回传 ConnectEvent。 */
    fun approve(
        proposal: Proposal,
        addressRaw: String,
        publicKeyHex: String,
        walletStateInit: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        thread(name = "ton-connect-approve") {
            runCatching {
                val bridgeUrl = proposal.link.bridgeUrl ?: DEFAULT_BRIDGE_URL
                val (privateKey, publicKey) = NaclBox.generateKeyPair()
                val publicKeyHexOwn = publicKey.toHex()
                val event = buildConnectEvent(
                    proposal,
                    addressRaw,
                    publicKeyHex,
                    walletStateInit
                )
                post(bridgeUrl, proposal.link.clientId, publicKeyHexOwn, privateKey, event, "connect")
                val session = Session(
                    dappClientId = proposal.link.clientId,
                    privateKey = privateKey,
                    publicKey = publicKeyHexOwn,
                    name = proposal.manifest.name,
                    url = proposal.manifest.url,
                    address = addressRaw,
                    bridgeUrl = bridgeUrl
                )
                sessions[session.dappClientId] = session
                listen(session)
                main.post {
                    postSessions()
                    listener?.onMessage(rpcString(R.string.wvm_tc_connected, proposal.manifest.name))
                    onResult(true, null)
                }
            }.onFailure { error ->
                main.post {
                    val detail = error.message ?: rpcString(R.string.wvm_tc_connect_failed)
                    listener?.onError(detail)
                    onResult(false, detail)
                }
            }
        }
    }

    /** 用户拒绝；按协议回传 connect_error。 */
    fun reject(proposal: Proposal, onResult: (Boolean) -> Unit = {}) {
        thread(name = "ton-connect-reject") {
            runCatching {
                val (privateKey, publicKey) = NaclBox.generateKeyPair()
                val event = JSONObject()
                    .put("event", "connect_error")
                    .put("id", 1)
                    .put(
                        "payload",
                        JSONObject()
                            .put("code", 300)
                            .put("message", rpcString(R.string.wvm_tc_declined))
                    )
                post(
                    proposal.link.bridgeUrl ?: DEFAULT_BRIDGE_URL,
                    proposal.link.clientId,
                    publicKey.toHex(),
                    privateKey,
                    event.toString(),
                    "connect"
                )
            }
            main.post { onResult(true) }
        }
    }

    fun respond(
        sessionId: String,
        requestId: String,
        result: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        sendResponse(
            sessionId,
            JSONObject().put("result", result).put("id", requestId),
            onResult
        )
    }

    fun respondError(
        sessionId: String,
        requestId: String,
        code: Int,
        message: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        sendResponse(
            sessionId,
            JSONObject().put(
                "error",
                JSONObject().put("code", code).put("message", message)
            ).put("id", requestId),
            onResult
        )
    }

    private fun sendResponse(
        sessionId: String,
        response: JSONObject,
        onResult: (Boolean, String?) -> Unit
    ) {
        val session = sessions[sessionId]
        if (session == null) {
            main.post { onResult(false, rpcString(R.string.wvm_tc_unknown_session)) }
            return
        }
        thread(name = "ton-connect-respond") {
            runCatching {
                post(
                    session.bridgeUrl,
                    session.dappClientId,
                    session.publicKey,
                    session.privateKey,
                    response.toString(),
                    "response"
                )
            }.onSuccess {
                main.post { onResult(true, null) }
            }.onFailure { error ->
                main.post {
                    onResult(false, error.message ?: rpcString(R.string.wvm_tc_respond_failed))
                }
            }
        }
    }

    fun disconnect(sessionId: String) {
        val session = sessions.remove(sessionId) ?: return
        session.active = false
        runCatching { session.connection?.disconnect() }
        thread(name = "ton-connect-disconnect") {
            runCatching {
                val event = JSONObject()
                    .put(
                        "event",
                        "disconnect"
                    )
                    .put("id", 2)
                    .put("payload", JSONObject())
                post(
                    session.bridgeUrl,
                    session.dappClientId,
                    session.publicKey,
                    session.privateKey,
                    event.toString(),
                    "disconnect"
                )
            }
            session.privateKey.fill(0)
        }
        postSessions()
    }

    fun stop() {
        sessions.values.forEach {
            it.active = false
            runCatching { it.connection?.disconnect() }
            it.privateKey.fill(0)
        }
        sessions.clear()
        postSessions()
    }

    private fun listen(session: Session) {
        val worker = thread(name = "ton-connect-sse") {
            var attempt = 0
            while (session.active) {
                try {
                    val connection = (URL("${session.bridgeUrl}/events?client_id=${session.publicKey}")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 15_000
                        readTimeout = 0
                        setRequestProperty("Accept", "text/event-stream")
                    }
                    session.connection = connection
                    connection.inputStream.bufferedReader().use { reader ->
                        attempt = 0
                        while (session.active) {
                            val line = reader.readLine() ?: return@use
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data.isEmpty() || data == "heartbeat") continue
                            handleBridgeMessage(session, data)
                        }
                    }
                } catch (_: Exception) {
                    // 断线后短暂退避重连；会话被移除时退出。
                } finally {
                    runCatching { session.connection?.disconnect() }
                    session.connection = null
                }
                if (!session.active) break
                attempt++
                Thread.sleep(1_000L * attempt.coerceAtMost(5))
            }
        }
        session.worker = worker
    }

    private fun handleBridgeMessage(session: Session, data: String) {
        val envelope = runCatching { JSONObject(data) }.getOrNull() ?: return
        if (!envelope.optString("from").equals(session.dappClientId, ignoreCase = true)) return
        val encoded = envelope.optString("message")
        if (encoded.isEmpty()) return
        val plain = runCatching {
            NaclBox.open(
                Base64.decode(encoded, Base64.DEFAULT),
                session.dappClientId.hexToBytes(),
                session.privateKey
            )
        }.getOrNull() ?: return
        val request = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull() ?: return
        val method = request.optString("method")
        val id = request.optString("id")
        if (method == "disconnect") {
            sessions.remove(session.dappClientId)
            session.active = false
            runCatching { session.connection?.disconnect() }
            session.privateKey.fill(0)
            main.post { postSessions() }
            return
        }
        if (method.isEmpty() || id.isEmpty()) return
        val params = request.opt("params")?.toString().orEmpty()
        main.post {
            listener?.onRequest(session.dappClientId, session.name, id, method, params)
        }
    }

    private fun buildConnectEvent(
        proposal: Proposal,
        addressRaw: String,
        publicKeyHex: String,
        walletStateInit: String
    ): String {
        val items = JSONArray()
        items.put(
            JSONObject()
                .put("name", "ton_addr")
                .put("address", addressRaw)
                .put("network", "-239")
                .put("publicKey", publicKeyHex)
                .put("walletStateInit", walletStateInit)
        )
        if (proposal.link.requestsProof) {
            items.put(
                JSONObject()
                    .put("name", "ton_proof")
                    .put(
                        "error",
                        JSONObject()
                            .put("code", 400)
                            .put("message", rpcString(R.string.wvm_tc_proof_unsupported))
                    )
            )
        }
        val device = JSONObject()
            .put("platform", "android")
            .put("appName", "gapvault")
            .put("appVersion", "0.1.0")
            .put("maxProtocolVersion", PROTOCOL_VERSION)
            .put(
                "features",
                JSONArray().put(
                    JSONObject()
                        .put("name", "SendTransaction")
                        .put("maxMessages", 1)
                )
            )
        return JSONObject()
            .put("event", "connect")
            .put("id", 1)
            .put("payload", JSONObject().put("items", items).put("device", device))
            .toString()
    }

    private fun fetchManifest(url: String): TonConnectManifest {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) error(rpcString(R.string.wvm_tc_manifest_failed))
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            TonConnectLinks.parseManifest(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun post(
        bridgeUrl: String,
        receiver: String,
        senderPublicKey: String,
        senderPrivateKey: ByteArray,
        payload: String,
        topic: String
    ) {
        val cipher = NaclBox.seal(
            payload.toByteArray(Charsets.UTF_8),
            receiver.hexToBytes(),
            senderPrivateKey
        )
        val body = Base64.encodeToString(cipher, Base64.NO_WRAP)
        val url = "$bridgeUrl/message?client_id=$senderPublicKey&to=$receiver&ttl=$TTL&topic=$topic"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                error(rpcString(R.string.wvm_tc_bridge_failed, code))
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun postSessions() {
        val snapshot = sessions.values.map {
            SessionInfo(it.dappClientId, it.name, it.url, it.address)
        }
        listener?.onSessionsChanged(snapshot)
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { byte -> "%02x".format(byte) }

    private fun String.hexToBytes(): ByteArray =
        ByteArray(length / 2) { index ->
            substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
