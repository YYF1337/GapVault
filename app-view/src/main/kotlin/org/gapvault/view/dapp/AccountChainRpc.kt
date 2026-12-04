package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
import org.gapvault.view.R
import org.json.JSONObject
import java.math.BigInteger
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong

/**
 * 只读账户链的余额查询（NEAR / Sui / Aptos）。
 *
 * 仅读取链上状态用于展示，不构造交易、不接触私钥；
 * 转账与冷端签名仍未开放，避免半接入的签名通道。
 */

/** 只读余额查询链的共享元数据与解析工具；观察端 UI 与 ViewModel 共用。 */
object AccountChainRpcSupport {

    val chains: Set<Chain> = setOf(Chain.NEAR, Chain.SUI, Chain.APTOS)

    /** 主币种最小单位精度；不支持的链返回 0。 */
    fun decimals(chain: Chain): Int = when (chain) {
        Chain.NEAR -> 24
        Chain.SUI -> 9
        Chain.APTOS -> 8
        else -> 0
    }

    /**
     * 把节点返回的十进制余额字符串解析为最小单位整数。
     *
     * 空值或非数字（节点异常、字段改名）直接报错，避免把未知状态展示成 0。
     */
    fun parseAmount(raw: String?): BigInteger {
        val text = raw.orEmpty().trim()
        if (text.isEmpty()) error(rpcString(R.string.wvm_chain_node_error))
        return text.toBigIntegerOrNull() ?: error(rpcString(R.string.wvm_chain_node_error))
    }
}

/** NEAR JSON-RPC `query/view_account`；余额单位为 yoctoNEAR（24 位精度）。 */
object NearRpc {

    private val nextId = AtomicLong(1)

    fun balance(endpoint: String, accountId: String): BigInteger {
        val params = JSONObject()
            .put("request_type", "view_account")
            .put("finality", "final")
            .put("account_id", accountId)
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", nextId.getAndIncrement())
            .put("method", "query")
            .put("params", params)
        val response = RpcHttp.post(endpoint, body)
        response.optJSONObject("error")?.let {
            val text = it.toString()
            // 派生出的隐式账户在入金前不存在于链上，视为零余额而非查询失败。
            if (text.contains("does not exist") || text.contains("UNKNOWN_ACCOUNT")) {
                return BigInteger.ZERO
            }
            error(it.optString("message").ifBlank { rpcString(R.string.wvm_chain_node_error) })
        }
        return AccountChainRpcSupport.parseAmount(
            response.optJSONObject("result")?.optString("amount")
        )
    }
}

/** Sui GraphQL 余额查询；公共全节点已弃用 JSON-RPC，余额单位为 MIST（9 位精度）。 */
object SuiRpc {

    private const val SUI_COIN_TYPE = "0x2::sui::SUI"

    private val ADDRESS = Regex("^0x[0-9a-fA-F]{1,64}$")

    fun balance(endpoint: String, owner: String): BigInteger {
        // 地址仅允许 0x + 十六进制，直接拼入 GraphQL 查询串前先校验，避免注入。
        if (!ADDRESS.matches(owner)) error(rpcString(R.string.wvm_chain_node_error))
        val query = "query { address(address: \"$owner\") { " +
            "balance(coinType: \"$SUI_COIN_TYPE\") { totalBalance } } }"
        val response = RpcHttp.post(endpoint, JSONObject().put("query", query))
        response.optJSONArray("errors")?.let { errors ->
            error(
                errors.optJSONObject(0)?.optString("message").orEmpty()
                    .ifBlank { rpcString(R.string.wvm_chain_node_error) }
            )
        }
        val data = response.optJSONObject("data")
            ?: error(rpcString(R.string.wvm_chain_node_error))
        val balance = data.optJSONObject("address")?.optJSONObject("balance")
            ?: return BigInteger.ZERO
        return AccountChainRpcSupport.parseAmount(balance.optString("totalBalance"))
    }
}

/** Aptos REST 全节点；读取 CoinStore 资源，余额单位为 Octa（8 位精度）。 */
object AptosRpc {

    private const val APT_COIN_STORE = "0x1::coin::CoinStore<0x1::aptos_coin::AptosCoin>"

    fun balance(endpoint: String, address: String): BigInteger {
        val path = endpoint.trimEnd('/') + "/accounts/" + address +
            "/resource/" + URLEncoder.encode(APT_COIN_STORE, "UTF-8")
        val response = try {
            RpcHttp.get(path)
        } catch (failure: Exception) {
            val text = failure.message.orEmpty()
            // 未入金的账户没有 CoinStore 资源，视为零余额。
            if (text.contains("404") || text.contains("resource_not_found") ||
                text.contains("account_not_found")
            ) {
                return BigInteger.ZERO
            }
            throw failure
        }
        return AccountChainRpcSupport.parseAmount(
            response.optJSONObject("data")?.optJSONObject("coin")?.optString("value")
        )
    }
}
