package org.gapvault.core.tron

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class TronWitnessTest {

    private val poloniex = "TJvaAeFb8Lykt9RQcVyyTFN2iDvGMuyD4M"
    private val tronInc = "TGydWLsWzUnYG6fPvrVeMSs1UJBTTFgXY3"
    private val alliance = "TTW663tQYJTTCtHh6DWKAfexRhPMf2DxQ1"

    @Test
    fun parsesWitnessesAndRanksByApy() {
        val response = """
            {"witnesses":[
              {"address":"${hex(poloniex)}","voteCount":20000000000,"url":"https://www.example.com/path","brokerage":0,"totalProduced":10,"totalMissed":1},
              {"address":"${hex(tronInc)}","voteCount":20000000000,"url":"","brokerage":10,"totalProduced":20,"totalMissed":0},
              {"address":"${hex(alliance)}","voteCount":10000000000,"url":"https://tronalliance.org","brokerage":20,"totalProduced":30,"totalMissed":2}
            ]}
        """.trimIndent()

        val parsed = TronWitnesses.parse(response)
        assertEquals(3, parsed.size)
        val byAddress = parsed.associateBy { it.address }
        assertEquals(BigDecimal("2.69"), byAddress.getValue(poloniex).apy)
        assertEquals(BigDecimal("2.42"), byAddress.getValue(tronInc).apy)
        assertEquals(BigDecimal("2.15"), byAddress.getValue(alliance).apy)
        assertEquals("example.com", byAddress.getValue(poloniex).name)
        assertEquals("TGydWL…gXY3", byAddress.getValue(tronInc).name)
        assertEquals("tronalliance.org", byAddress.getValue(alliance).name)

        assertEquals(
            listOf(poloniex, tronInc, alliance),
            TronWitnesses.topByApy(parsed).map { it.address }
        )
    }

    @Test
    fun appliesTronScanNames() {
        val parsed = TronWitnesses.parse(
            """{"witnesses":[{"address":"${hex(tronInc)}","voteCount":1000,"url":"","brokerage":5}]}"""
        )
        val named = TronWitnesses.applyNames(parsed, mapOf(tronInc to "Tron Inc."))
        assertEquals("Tron Inc.", named.single().name)
    }

    @Test
    fun ignoresInvalidPayload() {
        assertEquals(emptyList(), TronWitnesses.parse("{}"))
        assertEquals(emptyList(), TronWitnesses.parse("not json"))
        assertEquals(BigDecimal.ZERO, TronWitnesses.apyPercent(0, 100, 0))
    }

    private fun hex(address: String): String =
        Hashes.bytesToHex(Base58.decodeCheck(address))
}
