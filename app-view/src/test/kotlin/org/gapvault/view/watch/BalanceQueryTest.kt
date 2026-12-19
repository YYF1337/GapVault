package org.gapvault.view.watch

import org.json.JSONObject
import java.math.BigInteger
import kotlin.test.assertFails
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BalanceQueryTest {
    @Test
    fun cacheMatchesOnlyTheSameNetworkNodeAndAddresses() {
        val key = BalanceQuery("EVM:1", "endpoint", listOf("first"))
        val cache = mapOf(key to BigInteger.ONE)
        assertEquals(BigInteger.ONE, cache[key.copy()])
        assertNull(cache[key.copy(network = "EVM:56")])
        assertNull(cache[key.copy(endpoint = "other")])
        assertNull(cache[key.copy(addresses = listOf("second"))])
        assertNull(cache[key.copy(addresses = listOf("first", "second"))])
    }

    @Test
    fun esploraRequiresBothStatisticsAndAccountsForPendingSpend() {
        val response = JSONObject("""{
            "chain_stats":{"funded_txo_sum":2000,"spent_txo_sum":300},
            "mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":500}
        }""")
        assertEquals(1200L, EsploraAddress.parseBalance(response))
        response.getJSONObject("mempool_stats").put("spent_txo_sum", 2000)
        assertFails { EsploraAddress.parseBalance(response) }
        response.remove("mempool_stats")
        assertFails { EsploraAddress.parseBalance(response) }
    }

    @Test
    fun incompleteTotalsAndUnfundedAccountsAreDistinct() {
        val failed = Result.failure<BigInteger>(IllegalStateException("offline"))
        val zero = Result.success(BigInteger.ZERO)
        val large = Result.success(BigInteger.ONE.shiftLeft(100))
        assertEquals(BalanceResult(BigInteger.ZERO), BalanceResult.aggregate(listOf(zero)))
        assertEquals(BalanceResult(BigInteger.ONE.shiftLeft(101), 1),
            BalanceResult.aggregate(listOf(large, failed, large)))
        assertFailsWith<IllegalStateException> { BalanceResult.aggregate(listOf(failed)) }
    }
}
