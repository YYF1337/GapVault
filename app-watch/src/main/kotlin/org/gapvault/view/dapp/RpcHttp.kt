package org.gapvault.view.dapp

import android.content.Context
import org.gapvault.view.R
import org.json.JSONObject
import java.net.HttpURLConnection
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

    fun post(url: String, body: JSONObject): JSONObject = network {
        val connection = open(url).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        JSONObject(read(connection))
    }

    fun get(url: String): JSONObject = network {
        val connection = open(url).apply { requestMethod = "GET" }
        JSONObject(read(connection))
    }

    fun getText(url: String, headers: Map<String, String> = emptyMap()): String = network {
        withRetry {
            val connection = open(url, headers).apply { requestMethod = "GET" }
            read(connection)
        }
    }

    fun postText(
        url: String,
        body: String,
        contentType: String = "text/plain"
    ): String = network {
        val connection = open(url).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", contentType)
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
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

    /** 公共节点常按 IP 限流，遇到 429 短暂退避后重试。 */
    private inline fun withRetry(block: () -> String): String {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (failure: Exception) {
                val text = failure.message.orEmpty()
                val throttled = text.contains("429") ||
                    text.contains("too many", ignoreCase = true) ||
                    text.contains("rate limit", ignoreCase = true)
                if (!throttled || attempt >= 1) throw failure
                attempt += 1
                Thread.sleep(5_500)
            }
        }
    }

    private fun read(connection: HttpURLConnection): String {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.let { input ->
            val decoded = if (connection.contentEncoding?.contains("gzip", ignoreCase = true) == true) {
                java.util.zip.GZIPInputStream(input)
            } else {
                input
            }
            decoded.bufferedReader().use { it.readText() }
        }.orEmpty()
        if (text.isBlank()) error(rpcString(R.string.wvm_node_no_response_http, code))
        if (code !in 200..299) {
            val detail = runCatching { JSONObject(text).optString("error") }.getOrNull()
            error(detail?.takeIf { it.isNotBlank() } ?: rpcString(R.string.wvm_node_http_error, code))
        }
        return text
    }
}
