package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONObject
import java.math.BigInteger

/**
 * Monero 轻钱包服务（monero-lws / MyMonero 兼容 REST API）客户端。
 *
 * 只读：仅发送 address 与 view key 查询余额与交易历史，不构造、不签名交易。
 * view key 交给节点即可看到该钱包全部收支，属明确的信任边界，UI 必须提示。
 */
object MoneroLws {

    data class AddressInfo(
        val totalReceived: BigInteger,
        val totalSent: BigInteger,
        val lockedFunds: BigInteger,
        val scannedHeight: Long,
        val blockchainHeight: Long
    ) {
        /** 可用余额 = 已收 - 已花(候选) - 锁定；watch-only 无法精确判断花费，可能偏低。 */
        val balance: BigInteger
            get() = (totalReceived - totalSent - lockedFunds).coerceAtLeast(BigInteger.ZERO)
    }

    data class Tx(
        val hash: String,
        val height: Long,
        val timestamp: Long,
        val totalReceived: BigInteger,
        val totalSent: BigInteger,
        val mempool: Boolean
    )

    /** 服务版本探测；用于设置页「测试连接」。 */
    fun version(endpoint: String): String {
        val response = RpcHttp.get(endpoint.trimEnd('/') + "/get_version")
        return response.optString("version").ifBlank { response.optString("status") }
    }

    fun addressInfo(endpoint: String, address: String, viewKey: String): AddressInfo {
        login(endpoint, address, viewKey)
        val response = post(endpoint, "/get_address_info", address, viewKey)
        return AddressInfo(
            totalReceived = parseAmount(response.optString("total_received")),
            totalSent = parseAmount(response.optString("total_sent")),
            lockedFunds = parseAmount(response.optString("locked_funds")),
            scannedHeight = response.optLong("scanned_height", 0L),
            blockchainHeight = response.optLong("blockchain_height", 0L)
        )
    }

    fun addressTxs(endpoint: String, address: String, viewKey: String): List<Tx> {
        val response = post(endpoint, "/get_address_txs", address, viewKey)
        val array = response.optJSONArray("transactions") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val hash = item.optString("hash")
            if (hash.length != 64) return@mapNotNull null
            Tx(
                hash = hash,
                height = item.optLong("height", 0L),
                timestamp = item.optLong("timestamp", 0L),
                totalReceived = parseAmount(item.optString("total_received")),
                totalSent = parseAmount(item.optString("total_sent")),
                mempool = item.optBoolean("mempool", false)
            )
        }.sortedByDescending { if (it.mempool) Long.MAX_VALUE else it.height }
    }

    /**
     * 先登录，让服务端建立/激活该 view key 的扫描账户。
     * 公共 LWS 常禁用自动开户（501），此时忽略错误直接查询，由后续 403 给出提示。
     */
    private fun login(endpoint: String, address: String, viewKey: String) {
        runCatching {
            val body = JSONObject()
                .put("address", address)
                .put("view_key", viewKey)
                .put("create_account", true)
                .put("generated_locally", false)
            RpcHttp.post(endpoint.trimEnd('/') + "/login", body)
        }
    }

    private fun post(endpoint: String, path: String, address: String, viewKey: String): JSONObject {
        val body = JSONObject()
            .put("address", address)
            .put("view_key", viewKey)
        val response = runCatching {
            RpcHttp.post(endpoint.trimEnd('/') + path, body)
        }.getOrElse { failure ->
            val text = failure.message.orEmpty()
            error(
                when {
                    text.contains("403") -> rpcString(R.string.wvm_monero_lws_forbidden)
                    text.contains("503") -> rpcString(R.string.wvm_monero_lws_busy)
                    else -> rpcString(R.string.wvm_monero_lws_failed, text)
                }
            )
        }
        response.optString("status").takeIf { it.isNotBlank() && it != "OK" && it != "success" }?.let {
            error(rpcString(R.string.wvm_monero_lws_failed, it))
        }
        return response
    }

    internal fun parseAmount(text: String): BigInteger =
        text.trim().takeIf { it.matches(Regex("\\d+")) }?.let { BigInteger(it) } ?: BigInteger.ZERO
}
