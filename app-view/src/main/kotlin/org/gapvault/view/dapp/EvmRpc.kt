package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL

/** 观察端 EVM JSON-RPC；冷端不联网。 */
object EvmRpc {

    private val ENDPOINTS = mapOf(
        "eip155:1" to "https://ethereum-rpc.publicnode.com",
        "eip155:10" to "https://optimism-rpc.publicnode.com",
        "eip155:25" to "https://evm.cronos.org",
        "eip155:56" to "https://bsc-rpc.publicnode.com",
        "eip155:61" to "https://ethereum-classic-rpc.publicnode.com",
        "eip155:137" to "https://polygon-bor-rpc.publicnode.com",
        "eip155:143" to "https://rpc.monad.xyz",
        "eip155:196" to "https://rpc.xlayer.tech",
        "eip155:204" to "https://opbnb-rpc.publicnode.com",
        "eip155:250" to "https://fantom-rpc.publicnode.com",
        "eip155:324" to "https://zksync-era-rpc.publicnode.com",
        "eip155:999" to "https://rpc.hyperliquid.xyz/evm",
        "eip155:5000" to "https://mantle-rpc.publicnode.com",
        "eip155:8453" to "https://base-rpc.publicnode.com",
        "eip155:9745" to "https://rpc.plasma.to",
        "eip155:42161" to "https://arbitrum-one-rpc.publicnode.com",
        "eip155:43114" to "https://avalanche-c-chain-rpc.publicnode.com",
        "eip155:57073" to "https://rpc-gel.inkonchain.com",
        "eip155:59144" to "https://linea-rpc.publicnode.com",
        "eip155:81457" to "https://blast-rpc.publicnode.com",
        "eip155:534352" to "https://scroll-rpc.publicnode.com"
    )

    fun endpointFor(chain: String): String? = ENDPOINTS[chain]

    /** WalletConnect 回传交易使用默认端点。 */
    fun sendRawTransaction(chain: String?, rawHex: String): String {
        val endpoint = ENDPOINTS[chain] ?: error(rpcString(R.string.wvm_evm_no_endpoint_for_chain))
        return sendRaw(endpoint, rawHex)
    }

    /** 当前 RPC 实际所在的链；自定义测试网节点时用于覆盖目录中的默认 chainId。 */
    fun chainId(endpoint: String): Long =
        quantity(endpoint, "eth_chainId", JSONArray()).toLong()

    fun balance(endpoint: String, address: String): BigInteger =
        quantity(endpoint, "eth_getBalance", JSONArray().put(address).put("latest"))

    fun nonce(endpoint: String, address: String): BigInteger =
        quantity(endpoint, "eth_getTransactionCount", JSONArray().put(address).put("pending"))

    fun gasPrice(endpoint: String): BigInteger =
        quantity(endpoint, "eth_gasPrice", JSONArray())

    fun maxPriorityFee(endpoint: String): BigInteger =
        runCatching {
            quantity(endpoint, "eth_maxPriorityFeePerGas", JSONArray())
        }.getOrDefault(BigInteger.valueOf(1_500_000_000L))

    fun baseFee(endpoint: String): BigInteger =
        runCatching {
            val block = call(endpoint, "eth_getBlockByNumber", JSONArray().put("latest").put(false))
                .optJSONObject("result")
            parseQuantity(block?.optString("baseFeePerGas")) ?: BigInteger.ZERO
        }.getOrDefault(BigInteger.ZERO)

    fun estimateGas(
        endpoint: String,
        from: String,
        to: String,
        value: BigInteger,
        data: String
    ): BigInteger = quantity(
        endpoint,
        "eth_estimateGas",
        JSONArray().put(
            JSONObject()
                .put("from", from)
                .put("to", to)
                .put("value", "0x" + value.toString(16))
                .put("data", data)
        )
    )

    fun call(endpoint: String, to: String, data: String): JSONObject {
        val params = JSONArray().put(JSONObject().put("to", to).put("data", data)).put("latest")
        val result = call(endpoint, "eth_call", params)
        return result
    }

    fun sendRaw(endpoint: String, rawHex: String): String {
        require(rawHex.startsWith("0x")) { rpcString(R.string.wvm_invalid_signed_tx) }
        val result = call(endpoint, "eth_sendRawTransaction", JSONArray().put(rawHex))
        return result.optString("result").takeIf { it.isNotBlank() }
            ?: error(rpcString(R.string.wvm_evm_no_txhash))
    }

    fun receipt(endpoint: String, hash: String): JSONObject? {
        val result = call(endpoint, "eth_getTransactionReceipt", JSONArray().put(hash))
        return result.optJSONObject("result")
    }

    private fun quantity(endpoint: String, method: String, params: JSONArray): BigInteger {
        val result = call(endpoint, method, params)
        val value = result.optString("result")
        return parseQuantity(value) ?: BigInteger.ZERO
    }

    private fun call(endpoint: String, method: String, params: JSONArray): JSONObject {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", method)
            .put("params", params)
            .toString()
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val raw = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = raw?.let { input ->
            val decoded = if (connection.contentEncoding?.contains("gzip", ignoreCase = true) == true) {
                java.util.zip.GZIPInputStream(input)
            } else {
                input
            }
            decoded.bufferedReader().use { it.readText() }
        }.orEmpty()
        if (text.isBlank()) error(rpcString(R.string.wvm_evm_no_response))
        val json = JSONObject(text)
        json.optJSONObject("error")?.let {
            error(it.optString("message").ifBlank { rpcString(R.string.wvm_evm_node_error) })
        }
        return json
    }

    fun blockNumber(endpoint: String): Long =
        quantity(endpoint, "eth_blockNumber", JSONArray()).toLong()

    /** 通过 Transfer 事件发现的代币合约。 */
    data class DiscoveredToken(val contract: String, val symbol: String, val decimals: Int)

    /**
     * 扫描最近 [blocks] 块的 Transfer 事件，发现与地址相关的 ERC-20 合约。
     *
     * 公共节点对 eth_getLogs 范围有限制，默认只扫 2000 块；
     * 结果按出现顺序去重，并补查 symbol / decimals。
     */
    fun discoverTokens(
        endpoint: String,
        address: String,
        blocks: Long = 2_000L,
        limit: Int = 10
    ): List<DiscoveredToken> {
        val latest = blockNumber(endpoint)
        val from = (latest - blocks).coerceAtLeast(0)
        val transferTopic = "0xddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef"
        val padded = "0x" + address.removePrefix("0x").lowercase().padStart(64, '0')
        val contracts = linkedSetOf<String>()
        val topicFilters = listOf(
            JSONArray().put(transferTopic).put(padded).put(JSONObject.NULL),
            JSONArray().put(transferTopic).put(JSONObject.NULL).put(padded)
        )
        for (topics in topicFilters) {
            val filter = JSONObject()
                .put("fromBlock", "0x" + from.toString(16))
                .put("toBlock", "latest")
                .put("topics", topics)
            val response = runCatching {
                call(endpoint, "eth_getLogs", JSONArray().put(filter))
            }.getOrNull() ?: continue
            val logs = response.optJSONArray("result") ?: continue
            for (index in 0 until logs.length()) {
                val contract = logs.optJSONObject(index)?.optString("address").orEmpty()
                if (contract.isNotBlank()) contracts += contract.lowercase()
                if (contracts.size >= limit) break
            }
            if (contracts.size >= limit) break
        }
        return contracts.take(limit).map { contract ->
            DiscoveredToken(
                contract = contract,
                symbol = runCatching { erc20Symbol(endpoint, contract) }.getOrDefault("TOKEN"),
                decimals = runCatching { erc20Decimals(endpoint, contract) }.getOrDefault(18)
            )
        }
    }

    private fun erc20Symbol(endpoint: String, contract: String): String {
        val hex = call(endpoint, contract, "0x95d89b41")
            .optString("result").removePrefix("0x")
        if (hex.length >= 128) {
            val offset = hex.substring(0, 64).toLongOrNull(16) ?: 32L
            val lengthPos = (offset * 2).toInt()
            if (lengthPos + 64 <= hex.length) {
                val length = hex.substring(lengthPos, lengthPos + 64).toLongOrNull(16)?.toInt() ?: 0
                val end = lengthPos + 64 + length * 2
                if (length in 1..32 && end <= hex.length) {
                    val bytes = (0 until length).map { i ->
                        hex.substring(lengthPos + 64 + i * 2, lengthPos + 66 + i * 2)
                            .toInt(16).toByte()
                    }.toByteArray()
                    return String(bytes, Charsets.UTF_8).trim().ifBlank { "TOKEN" }
                }
            }
        }
        val raw = hex.chunked(2).mapNotNull { it.toIntOrNull(16)?.toChar() }
            .joinToString("").trim('\u0000', ' ').trim()
        return raw.ifBlank { "TOKEN" }
    }

    private fun erc20Decimals(endpoint: String, contract: String): Int {
        val hex = call(endpoint, contract, "0x313ce567").optString("result").removePrefix("0x")
        return hex.toIntOrNull(16)?.takeIf { it in 0..36 } ?: 18
    }

    fun parseQuantity(value: String?): BigInteger? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching {
            if (text.startsWith("0x", ignoreCase = true)) {
                if (text.length == 2) BigInteger.ZERO else BigInteger(text.substring(2), 16)
            } else {
                BigInteger(text)
            }
        }.getOrNull()
    }

    fun parseUnits(value: String, decimals: Int): BigInteger? = runCatching {
        val amount = java.math.BigDecimal(value.trim())
        amount.movePointRight(decimals).toBigIntegerExact()
    }.getOrNull()

    fun formatUnits(value: BigInteger, decimals: Int): String =
        java.math.BigDecimal(value, decimals).stripTrailingZeros().toPlainString()
}
