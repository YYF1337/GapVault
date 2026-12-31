package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/** 单地址和网络汇总使用同一节点、精度和余额读取逻辑。 */
object AccountChainRpcSupport {
    private data class Source(
        val endpoint: String,
        val decimals: Int,
        val balance: (String, String) -> BigInteger
    )

    private val sources = mapOf(
        Chain.NEAR to Source("https://rpc.mainnet.near.org", 24, ::near),
        Chain.SUI to Source("https://graphql.mainnet.sui.io/graphql", 9, ::sui),
        Chain.APTOS to Source("https://fullnode.mainnet.aptoslabs.com/v1", 8, ::aptos),
        Chain.XLM to Source("https://horizon.stellar.org", 7, ::stellar),
        Chain.FILECOIN to Source("https://api.node.glif.io/rpc/v1", 18, ::filecoin),
        Chain.HBAR to Source("https://mainnet-public.mirrornode.hedera.com/api/v1", 8, ::hedera)
    )
    val chains: Set<Chain> = sources.keys
    fun decimals(chain: Chain): Int = sources[chain]?.decimals ?: 0
    fun endpoint(chain: Chain): String = sources.getValue(chain).endpoint

    fun balance(chain: Chain, address: String): BigInteger {
        val source = sources.getValue(chain)
        return source.balance(source.endpoint, address)
    }

    private val nextId = AtomicLong(1)
    private val hexAddress = Regex("0x[0-9a-fA-F]{1,64}")
    private val stroops = Regex("[0-9]{1,12}(?:[.][0-9]{1,7})?")

    private fun invalid(): Nothing = error(rpcString(R.string.wvm_chain_node_error))

    fun parseAmount(raw: String?): BigInteger {
        val text = raw.orEmpty().trim()
        if (text.length !in 1..78 || text.any { it !in '0'..'9' }) invalid()
        return text.toBigInteger()
    }

    private fun rpc(endpoint: String, method: String, params: Any): JSONObject {
        val id = nextId.getAndIncrement()
        val body = JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("method", method).put("params", params)
        val response = RpcHttp.post(endpoint, body)
        if (response.optString("id") != id.toString()) invalid()
        return response
    }

    private fun near(endpoint: String, account: String): BigInteger {
        val params = JSONObject().put("request_type", "view_account")
            .put("finality", "final").put("account_id", account)
        val response = rpc(endpoint, "query", params)
        response.optJSONObject("error")?.let {
            if (it.optJSONObject("cause")?.optString("name") == "UNKNOWN_ACCOUNT") return BigInteger.ZERO
            invalid()
        }
        return parseAmount(response.optJSONObject("result")?.optString("amount"))
    }

    private fun sui(endpoint: String, address: String): BigInteger {
        if (!hexAddress.matches(address)) invalid()
        val query = """query { address(address: "$address") {
            balance(coinType: "0x2::sui::SUI") { totalBalance } } }"""
        val response = RpcHttp.post(endpoint, JSONObject().put("query", query))
        if (response.has("errors")) invalid()
        return parseAmount(response.optJSONObject("data")?.optJSONObject("address")
            ?.optJSONObject("balance")?.optString("totalBalance"))
    }

    /** coin::balance 同时涵盖旧 CoinStore 与迁移后的 Fungible Asset 余额。 */
    private fun aptos(endpoint: String, address: String): BigInteger {
        if (!hexAddress.matches(address)) invalid()
        val request = JSONObject()
            .put("function", "0x1::coin::balance")
            .put("type_arguments", JSONArray().put("0x1::aptos_coin::AptosCoin"))
            .put("arguments", JSONArray().put(address))
        val values = JSONArray(RpcHttp.postText("$endpoint/view", request.toString(), "application/json"))
        if (values.length() != 1) invalid()
        return parseAmount(values.optString(0))
    }

    private fun stellar(endpoint: String, address: String): BigInteger {
        if (!ChainAddresses.isStellarAccount(address)) invalid()
        val response = try {
            RpcHttp.get("$endpoint/accounts/$address")
        } catch (failure: RpcHttp.StatusException) {
            if (failure.status == 404 && failure.type == "https://stellar.org/horizon-errors/not_found") {
                return BigInteger.ZERO
            }
            throw failure
        }
        return stellarAmount(response, address)
    }

    internal fun stellarAmount(response: JSONObject, address: String): BigInteger {
        if (response.optString("account_id") != address) invalid()
        val balances = response.optJSONArray("balances") ?: invalid()
        val native = (0 until balances.length()).map { balances.getJSONObject(it) }
            .singleOrNull { it.optString("asset_type") == "native" } ?: invalid()
        val raw = native.optString("balance")
        if (!stroops.matches(raw)) invalid()
        return raw.toBigDecimal().movePointRight(7).toBigIntegerExact()
    }

    private fun filecoin(endpoint: String, address: String): BigInteger {
        if (!address.startsWith('f') || !ChainAddresses.isFilecoinAddress(address)) invalid()
        return filecoinAmount(rpc(endpoint, "Filecoin.WalletBalance", JSONArray().put(address)))
    }

    internal fun filecoinAmount(response: JSONObject): BigInteger {
        if (response.has("error")) invalid()
        return parseAmount(response.optString("result"))
    }

    private fun hedera(endpoint: String, address: String): BigInteger {
        if (!address.matches(Regex("0[.]0[.][0-9]{1,10}"))) invalid()
        return hederaAmount(RpcHttp.get("$endpoint/accounts/$address"), address)
    }

    internal fun hederaAmount(response: JSONObject, address: String): BigInteger {
        if (response.optString("account") != address) invalid()
        return parseAmount(response.optJSONObject("balance")?.optString("balance"))
    }
}
