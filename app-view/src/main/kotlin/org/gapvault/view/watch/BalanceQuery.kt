package org.gapvault.view.watch

import java.math.BigInteger

/** 地址顺序沿用观察列表。节点、网络或地址集变化时不可复用旧结果。 */
internal data class BalanceQuery(
    val network: String,
    val endpoint: String,
    val addresses: List<String>
)

internal data class BalanceResult(val amount: BigInteger, val failed: Int = 0) {
    companion object {
        fun aggregate(values: List<Result<BigInteger>>): BalanceResult {
            val successes = values.mapNotNull { it.getOrNull() }
            if (successes.isEmpty()) throw values.firstNotNullOf { it.exceptionOrNull() }
            return BalanceResult(successes.fold(BigInteger.ZERO, BigInteger::add), values.size - successes.size)
        }
    }
}
