package org.gapvault.core.ton.connect

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLDecoder

/** TON Connect 连接项。 */
sealed class TonConnectItem {
    data class Address(val network: String?) : TonConnectItem()
    data class Proof(val payload: String) : TonConnectItem()
}

/** TON Connect 连接深链（`tc://`、`tonconnect://` 或钱包通用链接）。 */
data class TonConnectLink(
    val clientId: String,
    val manifestUrl: String,
    val items: List<TonConnectItem>,
    val traceId: String?,
    val returnStrategy: String?,
    val raw: String,
    /**
     * dApp 指定的 bridge 地址（`ConnectRequest.bridgeUrl`）。
     *
     * 协议要求钱包与 dApp 使用同一 bridge：忽略该字段会让双方落在不同
     * 队列上，连接事件永远无法送达。为空时才回退到默认 bridge。
     */
    val bridgeUrl: String? = null
) {
    val requestsProof: Boolean
        get() = items.any { it is TonConnectItem.Proof }

    val requestedNetwork: String?
        get() = items.filterIsInstance<TonConnectItem.Address>().firstOrNull()?.network
}

/** dApp manifest 中钱包需要展示的字段。 */
data class TonConnectManifest(
    val url: String,
    val name: String,
    val iconUrl: String
) {
    /** 主域名，用于核对 dApp 身份。 */
    val host: String
        get() = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
}

class TonConnectLinkException(message: String) : IllegalArgumentException(message)

/**
 * TON Connect 深链解析。
 *
 * 参数与格式以 `ton-connect/spec/deeplinks.md` 为准：`v`、`id`、`r` 必填，
 * `r` 为 URL 编码后的 `ConnectRequest` JSON。
 */
object TonConnectLinks {

    private const val PROTOCOL_VERSION = "2"
    private val CLIENT_ID = Regex("^[0-9a-fA-F]{64}$")

    /** 是否为 TON Connect 连接链接。 */
    fun isTonConnect(text: String): Boolean {
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        if (lower.startsWith("tc:") || lower.startsWith("tonconnect:")) return true
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val path = runCatching { URI(trimmed).path.orEmpty() }.getOrDefault("")
        return path.contains("ton-connect") && query(trimmed)["r"] != null
    }

    fun parse(text: String): TonConnectLink {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw TonConnectLinkException("连接链接为空")
        val lower = trimmed.lowercase()
        val supportedScheme = lower.startsWith("tc:") ||
            lower.startsWith("tonconnect:") ||
            (lower.startsWith("https://") && runCatching { URI(trimmed).path.orEmpty() }
                .getOrDefault("").contains("ton-connect"))
        if (!supportedScheme) throw TonConnectLinkException("不是 TON Connect 连接链接")

        val params = query(trimmed)
        val version = params["v"]
        if (version != PROTOCOL_VERSION) {
            throw TonConnectLinkException("不支持的 TON Connect 版本: ${version ?: "缺失"}")
        }
        val clientId = params["id"].orEmpty()
        if (!CLIENT_ID.matches(clientId)) throw TonConnectLinkException("dApp client_id 非法")
        val rawRequest = params["r"] ?: throw TonConnectLinkException("缺少连接请求参数")

        val request = runCatching { JsonParser.parseString(rawRequest).asJsonObject }
            .getOrElse { throw TonConnectLinkException("连接请求 JSON 非法") }
        val manifestUrl = request.string("manifestUrl")
            ?: throw TonConnectLinkException("manifestUrl 缺失")
        if (!manifestUrl.startsWith("https://")) {
            throw TonConnectLinkException("manifestUrl 必须为 https")
        }

        val items = mutableListOf<TonConnectItem>()
        request.getAsJsonArray("items")?.forEach { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            when (item.string("name")) {
                "ton_addr" -> items += TonConnectItem.Address(item.string("network"))
                "ton_proof" -> items += TonConnectItem.Proof(item.string("payload").orEmpty())
                else -> Unit
            }
        }
        if (items.none { it is TonConnectItem.Address }) {
            throw TonConnectLinkException("dApp 未请求 ton_addr")
        }

        return TonConnectLink(
            clientId = clientId.lowercase(),
            manifestUrl = manifestUrl,
            items = items,
            traceId = params["trace_id"],
            returnStrategy = params["ret"],
            raw = trimmed,
            bridgeUrl = request.string("bridgeUrl")
                ?.trim()
                ?.trimEnd('/')
                ?.takeIf { it.isNotEmpty() }
                ?.also {
                    if (!it.startsWith("https://")) {
                        throw TonConnectLinkException("bridgeUrl 必须为 https")
                    }
                }
        )
    }

    /** 解析 dApp 返回的 manifest JSON。 */
    fun parseManifest(text: String): TonConnectManifest {
        val root = runCatching { JsonParser.parseString(text).asJsonObject }
            .getOrElse { throw TonConnectLinkException("manifest JSON 非法") }
        val url = root.string("url") ?: throw TonConnectLinkException("manifest 缺少 url")
        val name = root.string("name") ?: throw TonConnectLinkException("manifest 缺少 name")
        val iconUrl = root.string("iconUrl")
            ?: throw TonConnectLinkException("manifest 缺少 iconUrl")
        if (!url.startsWith("https://")) throw TonConnectLinkException("manifest url 必须为 https")
        return TonConnectManifest(url, name, iconUrl)
    }

    /** 解析查询参数；不依赖 URI 对空 authority 的处理。 */
    private fun query(text: String): Map<String, String> {
        val index = text.indexOf('?')
        if (index < 0) return emptyMap()
        val rawQuery = text.substring(index + 1).substringBefore('#')
        val result = mutableMapOf<String, String>()
        rawQuery.split('&').filter { it.isNotEmpty() }.forEach { pair ->
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedValue = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            result[decodedKey] = decodedValue
        }
        return result
    }

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString
}
