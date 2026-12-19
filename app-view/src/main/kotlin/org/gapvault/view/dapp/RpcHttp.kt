package org.gapvault.view.dapp

import android.content.Context
import org.gapvault.view.R
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.zip.GZIPInputStream
import java.net.URL

/** 进程级 Application Context，供无 Context 的 Rpc 对象读取字符串资源。 */
internal object RpcStrings {
    @Volatile
    internal var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }
}

internal fun rpcString(id: Int, vararg args: Any): String =
    RpcStrings.appContext?.getString(id, *args).orEmpty()

/** 观察端 JSON HTTP 传输；冷端不包含此类实现。 */
internal object RpcHttp {

    internal class StatusException(val status: Int, val type: String?, message: String) :
        IllegalStateException(message)

    fun post(url: String, body: JSONObject, headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(postText(url, body.toString(), "application/json", headers))

    fun get(url: String): JSONObject = JSONObject(getText(url))

    fun getText(url: String, headers: Map<String, String> = emptyMap()): String = network {
        withRetry {
            val connection = open(url, headers).apply { requestMethod = "GET" }
            read(connection)
        }
    }

    fun postText(
        url: String,
        body: String,
        contentType: String = "text/plain",
        headers: Map<String, String> = emptyMap()
    ): String = network {
        val payload = body.toByteArray(Charsets.UTF_8)
        val connection = open(url, headers).apply {
            requestMethod = "POST"
            setFixedLengthStreamingMode(payload.size)
            doOutput = true
            setRequestProperty("Content-Type", contentType)
        }
        connection.outputStream.use { it.write(payload) }
        read(connection)
    }

    fun postForm(url: String, body: String): String =
        postText(url, body, "application/x-www-form-urlencoded")

    /**
     * 不调用 disconnect：HttpURLConnection 会按主机复用连接与 TLS 会话，
     * 批量请求（如待签交易扫描）可省去重复握手。
     */
    private fun open(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }

    /** 把底层网络异常转换为带排查建议的本地化提示。 */
    private inline fun <T> network(block: () -> T): T = try {
        block()
    } catch (timeout: java.net.SocketTimeoutException) {
        error(rpcString(R.string.wvm_node_timeout))
    } catch (unresolved: java.net.UnknownHostException) {
        error(rpcString(R.string.wvm_node_unreachable, unresolved.message.orEmpty()))
    } catch (io: java.io.IOException) {
        error(rpcString(R.string.wvm_node_unreachable, io.message.orEmpty()))
    }

    /** 只重试确实收到 HTTP 429 的 GET 请求，交易提交不自动重发。 */
    private inline fun withRetry(block: () -> String): String = try {
        block()
    } catch (failure: StatusException) {
        if (failure.status != 429) throw failure
        Thread.sleep(5_500)
        block()
    }

    private fun read(connection: HttpURLConnection): String {
        val code = connection.responseCode
        val success = code in 200..299
        val stream = if (success) connection.inputStream else connection.errorStream
        val text = stream?.let {
            readBody(it, connection.contentEncoding.equals("gzip", ignoreCase = true))
        }.orEmpty()
        if (!success) {
            val json = runCatching { JSONObject(text) }.getOrNull()
            val detail = json?.optJSONObject("error")?.optString("message")
                ?: json?.optString("error")?.ifBlank { json.optString("Error") }
            throw StatusException(code, json?.optString("type"),
                detail?.takeIf { it.isNotBlank() }?.take(300)
                    ?: rpcString(R.string.wvm_node_http_error, code))
        }
        if (text.isBlank()) error(rpcString(R.string.wvm_node_no_response_http, code))
        return text
    }

    /** 限制解压后的实际字节数，兼容没有 Content-Length 的分块响应。 */
    internal fun readBody(input: InputStream, gzip: Boolean, limit: Int = 8 * 1024 * 1024): String =
        input.use { raw ->
            val decoded = if (gzip) GZIPInputStream(raw) else raw
            decoded.use {
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val size = it.read(buffer)
                    if (size < 0) break
                    check(size <= limit - output.size()) { rpcString(R.string.wvm_chain_node_error) }
                    output.write(buffer, 0, size)
                }
                output.toString("UTF-8")
            }
        }
}
