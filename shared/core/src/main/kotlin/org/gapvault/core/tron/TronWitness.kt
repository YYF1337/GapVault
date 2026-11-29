package org.gapvault.core.tron

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes
import java.math.BigDecimal
import java.math.RoundingMode

/** 超级代表及其按官方参数估算的投票年化收益率。 */
data class TronWitness(
    val address: String,
    val name: String,
    val url: String,
    val voteCount: Long,
    val brokerage: Int,
    val produced: Long,
    val missed: Long,
    val apy: BigDecimal
)

/**
 * 超级代表解析与排名。
 *
 * 参数取自 TRON DPoS 公开规则：每区块 128 TRX 投票奖励，每年约 10,512,000 个区块。
 * `APY% = 128 × 10,512,000 ÷ 全网票数(TRX) × (1 − brokerage / 100) × 100`。
 */
object TronWitnesses {

    const val BLOCKS_PER_YEAR = 10_512_000L
    const val REWARD_PER_BLOCK_TRX = 128L

    private val ANNUAL_REWARD = BigDecimal.valueOf(REWARD_PER_BLOCK_TRX * BLOCKS_PER_YEAR)

    /** 解析节点 `listwitnesses` 响应；地址转为 Base58Check。 */
    fun parse(response: String): List<TronWitness> {
        val root = runCatching { JsonParser.parseString(response).asJsonObject }.getOrNull()
            ?: return emptyList()
        val array = root.getAsJsonArray("witnesses") ?: return emptyList()
        val witnesses = array.mapNotNull { element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val address = toBase58(item.string("address") ?: return@mapNotNull null)
                ?: return@mapNotNull null
            val url = item.string("url").orEmpty()
            TronWitness(
                address = address,
                name = nameFromUrl(url, address),
                url = url,
                voteCount = item.long("voteCount"),
                brokerage = item.long("brokerage").toInt(),
                produced = item.long("totalProduced"),
                missed = item.long("totalMissed"),
                apy = BigDecimal.ZERO
            )
        }
        val totalVotes = witnesses.sumOf { it.voteCount }
        return witnesses.map {
            it.copy(apy = apyPercent(it.voteCount, totalVotes, it.brokerage))
        }
    }

    fun apyPercent(voteCount: Long, totalVotes: Long, brokerage: Int): BigDecimal {
        if (voteCount <= 0 || totalVotes <= 0) return BigDecimal.ZERO
        val share = ANNUAL_REWARD.multiply(BigDecimal.valueOf(100L - brokerage.coerceIn(0, 100)))
        return share.divide(BigDecimal.valueOf(totalVotes), 2, RoundingMode.HALF_UP)
    }

    /** 按 APY 降序取前 [limit] 名；APY 相同时票数多者优先。 */
    fun topByApy(witnesses: List<TronWitness>, limit: Int = 10): List<TronWitness> =
        witnesses
            .sortedWith(compareByDescending<TronWitness> { it.apy }.thenByDescending { it.voteCount })
            .take(limit)

    /** 用 TronScan 名称覆盖节点数据；缺失项回退到 url 域名或短地址。 */
    fun applyNames(witnesses: List<TronWitness>, names: Map<String, String>): List<TronWitness> =
        witnesses.map { witness ->
            val name = names[witness.address]?.takeIf { it.isNotBlank() }
                ?: nameFromUrl(witness.url, witness.address)
            witness.copy(name = name)
        }

    fun nameFromUrl(url: String, address: String): String {
        val host = runCatching {
            val normalized = when {
                url.startsWith("http://") || url.startsWith("https://") -> url
                url.isBlank() -> return@runCatching ""
                else -> "https://$url"
            }
            java.net.URI(normalized).host.orEmpty()
        }.getOrDefault("").removePrefix("www.")
        return host.ifBlank { shortAddress(address) }
    }

    fun shortAddress(address: String): String =
        if (address.length <= 12) address else "${address.take(6)}…${address.takeLast(4)}"

    private fun toBase58(hex: String): String? = runCatching {
        val payload = Hashes.hexToBytes(hex.removePrefix("0x"))
        require(payload.size == 21 && payload[0] == 0x41.toByte())
        Base58.encodeCheck(payload)
    }.getOrNull()

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.long(name: String): Long =
        get(name)?.takeIf { it.isJsonPrimitive }?.let {
            runCatching { it.asLong }.getOrDefault(0L)
        } ?: 0L
}
