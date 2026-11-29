package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/** 观察端 XRP Ledger JSON-RPC。 */
object XrpRpc {

    private val nextId = AtomicLong(1)

    data class AccountState(
        val sequence: Long,
        val currentLedger: Long,
        val balanceDrops: BigInteger
    )

    fun account(endpoint: String, address: String): AccountState {
        val params = JSONArray().put(
            JSONObject()
                .put("account", address)
                .put("ledger_index", "current")
                .put("strict", true)
        )
        val result = rpc(endpoint, "account_info", params).getJSONObject("result")
        val data = result.optJSONObject("account_data") ?: error(rpcString(R.string.wvm_xrp_no_account_data))
        val sequence = data.optString("Sequence").toLongOrNull() ?: error(rpcString(R.string.wvm_xrp_missing_sequence))
        val ledger = result.optLong("ledger_current_index", 0L)
        val balance = data.optString("Balance").toBigIntegerOrNull() ?: BigInteger.ZERO
        return AccountState(sequence, ledger, balance)
    }

    fun feeDrops(endpoint: String): Long {
        val result = rpc(endpoint, "fee", JSONArray()).getJSONObject("result")
        val drops = result.optJSONObject("drops")
        val open = drops?.optString("open_ledger")?.toLongOrNull()
            ?: drops?.optString("open_ledger_fee")?.toLongOrNull()
            ?: drops?.optString("minimum_fee")?.toLongOrNull()
            ?: result.optString("minimum_fee").toLongOrNull()
        return open?.takeIf { it > 0 } ?: error(rpcString(R.string.wvm_xrp_no_fee))
    }

    /** 提交已签名 tx_blob，返回交易哈希。 */
    fun submit(endpoint: String, txBlobHex: String): String {
        val params = JSONArray().put(JSONObject().put("tx_blob", txBlobHex))
        val result = rpc(endpoint, "submit", params).getJSONObject("result")
        val engine = result.optString("engine_result")
        if (engine != "tesSUCCESS" && engine != "terQUEUED") {
            error(result.optString("engine_result_message").ifBlank { rpcString(R.string.wvm_xrp_broadcast_failed, engine) })
        }
        return result.optJSONObject("tx_json")?.optString("hash")?.takeIf { it.isNotBlank() }
            ?: error(rpcString(R.string.wvm_xrp_no_txhash))
    }

    fun formatUnits(value: BigInteger, decimals: Int = 6): String =
        BigDecimal(value, decimals).stripTrailingZeros().toPlainString()

    fun parseUnits(text: String, decimals: Int = 6): BigInteger? = runCatching {
        BigDecimal(text.trim()).movePointRight(decimals).toBigIntegerExact()
    }.getOrNull()

    private fun rpc(endpoint: String, method: String, params: JSONArray): JSONObject {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", nextId.getAndIncrement())
            .put("method", method)
            .put("params", params)
        val response = RpcHttp.post(endpoint, body)
        response.optJSONObject("error")?.let {
            error(it.optString("message").ifBlank { rpcString(R.string.wvm_xrp_node_error) })
        }
        val result = response.optJSONObject("result") ?: error(rpcString(R.string.wvm_xrp_no_result))
        val status = result.optString("status")
        if (status == "error") {
            val detail = result.optJSONObject("error_message")
            error(detail?.optString("error_message")?.ifBlank { null } ?: rpcString(R.string.wvm_xrp_node_error))
        }
        return response
    }
}
