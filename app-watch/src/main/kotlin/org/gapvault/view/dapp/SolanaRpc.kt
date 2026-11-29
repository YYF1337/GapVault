package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/** 观察端 Solana JSON-RPC；仅构造与广播，不接触私钥。 */
object SolanaRpc {

    private val nextId = AtomicLong(1)

    fun balance(endpoint: String, address: String): BigInteger {
        val result = rpc(endpoint, "getBalance", JSONArray().put(address)).getJSONObject("result")
        return BigInteger.valueOf(result.optLong("value", 0L))
    }

    fun latestBlockhash(endpoint: String): String {
        val params = JSONArray().put(JSONObject().put("commitment", "confirmed"))
        val result = rpc(endpoint, "getLatestBlockhash", params)
            .getJSONObject("result").getJSONObject("value")
        return result.optString("blockhash").ifBlank { error(rpcString(R.string.wvm_solana_no_blockhash)) }
    }

    /** 广播已签名交易，返回交易签名。 */
    fun sendTransaction(endpoint: String, signedBase64: String): String {
        val config = JSONObject()
            .put("encoding", "base64")
            .put("preflightCommitment", "confirmed")
        val response = rpc(endpoint, "sendTransaction", JSONArray().put(signedBase64).put(config))
        return response.optString("result").ifBlank { error(rpcString(R.string.wvm_solana_no_signature)) }
    }

    /** 账户是否存在；用于判断目标 ATA 是否需先创建。 */
    fun accountExists(endpoint: String, address: String): Boolean {
        val params = JSONArray().put(address).put(JSONObject().put("encoding", "base64"))
        val result = rpc(endpoint, "getAccountInfo", params).optJSONObject("result") ?: return false
        return result.optJSONObject("value") != null
    }

    fun formatUnits(value: BigInteger, decimals: Int): String =
        BigDecimal(value, decimals).stripTrailingZeros().toPlainString()

    fun parseUnits(text: String, decimals: Int): BigInteger? = runCatching {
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
            error(it.optString("message").ifBlank { rpcString(R.string.wvm_solana_node_error) })
        }
        return response
    }
}
