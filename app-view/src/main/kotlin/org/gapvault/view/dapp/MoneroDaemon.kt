package org.gapvault.view.dapp

import org.json.JSONObject

/** monerod JSON-RPC 的最小封装；仅用于广播冷端签名后的原始交易。 */
internal object MoneroDaemon {

    fun broadcast(nodeUrl: String, rawHex: String): String {
        require(rawHex.isNotBlank() && rawHex.length % 2 == 0) { "原始交易格式非法" }
        val body = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", "0")
            put("method", "send_raw_transaction")
            put("params", JSONObject().put("tx_as_hex", rawHex))
        }
        val response = RpcHttp.post(nodeUrl.trimEnd('/') + "/json_rpc", body)
        response.optJSONObject("error")?.let {
            error(it.optString("message", "monerod 返回错误"))
        }
        val result = response.getJSONObject("result")
        check(result.optString("status") == "OK") {
            result.optString("reason", "monerod 拒绝该交易")
        }
        return result.optString("tx_hash")
    }
}
