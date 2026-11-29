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
        Chain.ZEC to "zcash"
    )

    private const val REFRESH_MILLIS = 5 * 60_000L

    private var cache: Map<Chain, Double> = emptyMap()
    private var fetchedAt = 0L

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
