package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
import org.gapvault.core.network.NetworkDescriptor
import org.json.JSONObject

/**
 * 法币价格查询（CoinGecko 简易接口）。
 *
 * 批量查询各链主币种美元价；USDT 与 USD 等值换算。
 * 结果缓存五分钟，失败时静默保持旧值，不影响余额展示。
 */
object FiatPrice {

    private val IDS = mapOf(
        Chain.BTC to "bitcoin",
        Chain.EVM to "ethereum",
        Chain.TRON to "tron",
        Chain.SOLANA to "solana",
        Chain.COSMOS to "cosmos",
        Chain.XRP to "ripple",
        Chain.TON to "the-open-network",
        Chain.LTC to "litecoin",
        Chain.DOGE to "dogecoin",
        Chain.BCH to "bitcoin-cash",
        Chain.ZEC to "zcash",
        Chain.NEAR to "near",
        Chain.SUI to "sui",
        Chain.APTOS to "aptos",
        Chain.XLM to "stellar",
        Chain.FILECOIN to "filecoin",
        Chain.HBAR to "hedera-hashgraph",
        Chain.XMR to "monero"
    )

    private const val REFRESH_MILLIS = 5 * 60_000L

    private val evmIds = mapOf(
        "ETH" to "ethereum", "BNB" to "binancecoin", "POL" to "polygon-ecosystem-token",
        "AVAX" to "avalanche-2", "MNT" to "mantle", "CRO" to "crypto-com-chain",
        "ETC" to "ethereum-classic", "MON" to "monad", "XPL" to "plasma",
        "OKB" to "okb", "HYPE" to "hyperliquid"
    )

    internal fun priceId(network: NetworkDescriptor): String? =
        if (network.isEvm) evmIds[network.symbol] else IDS[network.chain]

    @Volatile private var cache: Map<String, Double> = emptyMap()
    private var fetchedAt = 0L
    private var requestedIds = emptySet<String>()
    @Volatile private var tokenCache: Map<String, Double> = emptyMap()
    private val tokenFetchedAt = mutableMapOf<String, Long>()

    /** CoinGecko 平台标识；观察端 EVM 固定为以太坊主网。 */
    fun platformOf(chain: Chain): String? = when (chain) {
        Chain.EVM -> "ethereum"
        Chain.TRON -> "tron"
        else -> null
    }

    private fun contractId(chain: Chain, contract: String) =
        if (chain == Chain.EVM) contract.lowercase() else contract

    /** 代币价格缓存查询；[chain] 与 [contract] 共同定位。 */
    fun tokenCached(chain: Chain, contract: String): Double? {
        val platform = platformOf(chain) ?: return null
        return tokenCache["$platform:${contractId(chain, contract)}"]
    }

    /** 刷新代币价格；同一平台批量查询，五分钟缓存。 */
    @Synchronized
    fun refreshTokens(chain: Chain, contracts: Set<String>) {
        val platform = platformOf(chain) ?: return
        val now = System.currentTimeMillis()
        val ids = contracts.map { contractId(chain, it) }.distinct().filter { contract ->
            contract.isNotBlank() && now - (tokenFetchedAt["$platform:$contract"] ?: 0L) >= REFRESH_MILLIS
        }
        for (batch in ids.chunked(50)) {
            val query = batch.joinToString(",") { java.net.URLEncoder.encode(it, "UTF-8") }
            val response = runCatching {
                RpcHttp.get(
                    "https://api.coingecko.com/api/v3/simple/token_price/$platform" +
                        "?contract_addresses=$query&vs_currencies=usd"
                )
            }.getOrNull() ?: continue
            val next = tokenCache.toMutableMap()
            batch.forEach { contract ->
                val key = "$platform:$contract"
                tokenFetchedAt[key] = now
                val usd = response.optJSONObject(contract)?.optDouble("usd") ?: return@forEach
                if (usd.isFinite() && usd > 0) next[key] = usd
            }
            tokenCache = next
        }
    }

    /** 返回缓存价格；缺失的链为 null。 */
    fun cached(chain: Chain): Double? = cache[IDS[chain]]
    fun cached(network: NetworkDescriptor): Double? = cache[priceId(network)]

    @Synchronized
    fun refresh(chains: Set<Chain>) {
        val now = System.currentTimeMillis()
        val ids = chains.mapNotNull { IDS[it] }.toSet() +
            if (Chain.EVM in chains) evmIds.values else emptyList()
        if (now - fetchedAt < REFRESH_MILLIS && requestedIds.containsAll(ids)) return
        if (ids.isEmpty()) return
        val text = runCatching {
            RpcHttp.getText(
                "https://api.coingecko.com/api/v3/simple/price?ids=${ids.joinToString(",")}&vs_currencies=usd"
            )
        }.getOrNull() ?: return
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        val next = cache.toMutableMap()
        root.keys().forEach { key ->
            val usd = root.optJSONObject(key)?.optDouble("usd")?.takeIf { !it.isNaN() } ?: return@forEach
            if (key in ids && usd.isFinite() && usd > 0) next[key] = usd
        }
        cache = next
        requestedIds = ids
        fetchedAt = now
    }
}
