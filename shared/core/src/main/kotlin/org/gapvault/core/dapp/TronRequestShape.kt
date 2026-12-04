package org.gapvault.core.dapp

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * 兼容 TronLink 扫码请求与 WalletConnect TRON 命名空间的参数形态。
 *
 * WalletConnect 的 `tron_signTransaction` 参数可能为：
 * `{ address, transaction }`、`{ address, transaction: { transaction } }`
 * 或 TronWeb 直接给出的交易对象。
 */
internal object TronRequestShape {

    fun transaction(root: JsonObject): JsonObject? {
        val request = root.obj("request") ?: root
        val first = when (val params = request.get("params")) {
            null -> null
            else -> when {
                params.isJsonArray -> params.asJsonArray.firstObject()
                params.isJsonObject -> params.asJsonObject
                else -> null
            }
        }
        var tx = first
            ?: request.obj("transaction")
            ?: request.obj("rawTransaction")
            ?: request.obj("payload")?.obj("transaction")
            ?: request
        var depth = 0
        while (depth < 3) {
            val nested = tx.obj("transaction") ?: break
            tx = nested
            depth += 1
        }
        return tx.takeIf {
            it.has("raw_data") || it.has("raw_data_hex") || it.has("txID")
        }
    }

    private fun JsonArray.firstObject(): JsonObject? =
        firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.obj(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject
}
