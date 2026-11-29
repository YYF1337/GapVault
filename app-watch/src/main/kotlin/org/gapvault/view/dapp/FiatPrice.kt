package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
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
        Chain.XMR to "monero"
    )

    private const val REFRESH_MILLIS = 5 * 60_000L

    private var cache: Map<Chain, Double> = emptyMap()
    private var fetchedAt = 0L
    private var tokenCache: Map<String, Double> = emptyMap()
    private var tokenFetchedAt = 0L

    /** CoinGecko 平台标识；观察端 EVM 固定为以太坊主网。 */
    fun platformOf(chain: Chain): String? = when (chain) {
        Chain.EVM -> "ethereum"
        Chain.TRON -> "tron"
        else -> null
    }

    /** 代币价格缓存查询；[chain] 与 [contract] 共同定位。 */
    fun tokenCached(chain: Chain, contract: String): Double? {
        val platform = platformOf(chain) ?: return null
        return tokenCache["$platform:${contract.lowercase()}"]
    }

    /** 刷新代币价格；同一平台批量查询，五分钟缓存。 */
    fun refreshTokens(chain: Chain, contracts: Set<String>) {
        val platform = platformOf(chain) ?: return
        val now = System.currentTimeMillis()
        if (now - tokenFetchedAt < REFRESH_MILLIS && tokenCache.isNotEmpty()) return
        val list = contracts.map { it.lowercase() }.filter { it.isNotBlank() }.distinct().take(50)
        if (list.isEmpty()) return
        val text = runCatching {
            RpcHttp.getText(
                "https://api.coingecko.com/api/v3/simple/token_price/$platform" +
                    "?contract_addresses=${list.joinToString(",")}&vs_currencies=usd"
            )
        }.getOrNull() ?: return
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        val next = tokenCache.toMutableMap()
        root.keys().forEach { key ->
            val usd = root.optJSONObject(key)?.optDouble("usd")?.takeIf { !it.isNaN() }
                ?: return@forEach
            next["$platform:${key.lowercase()}"] = usd
        }
        tokenCache = next
        tokenFetchedAt = now
    }

    /** 返回缓存价格；缺失的链为 null。 */
    fun cached(chain: Chain): Double? = cache[chain]

    fun refresh(chains: Set<Chain>) {
        val now = System.currentTimeMillis()
        if (now - fetchedAt < REFRESH_MILLIS && cache.isNotEmpty()) return
        val ids = chains.mapNotNull { IDS[it] }.distinct()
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
            IDS.filterValues { it == key }.keys.forEach { chain ->
                next[chain] = usd
            }
        }
        cache = next
        fetchedAt = now
    }
}
