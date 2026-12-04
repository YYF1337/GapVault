package org.gapvault.core.monero

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MoneroJsonTest {

    private val address =
        "44AFFq5kSiGBoZ4NMDwYtN18obc8AemS33DBLWs3H7otXft3XjrpDtQGv7SqSsaBYBb98uNbr2VBBEt7f2wfn3RVGQBEP3A"

    private val reviewJson = """
        {"txs":[{"inputs":2,"ringSize":16,"fee":31000000,"unlockTime":0,"ringct":true,
        "destinations":[
        {"address":"$address","amount":1000000000000,"change":false},
        {"address":"$address","amount":250000000,"change":true}]}]}
    """.trimIndent()

    @Test
    fun `parses review totals`() {
        val review = MoneroJson.parseReview(reviewJson)
        assertEquals(1, review.txs.size)
        val tx = review.txs.single()
        assertEquals(2, tx.inputs)
        assertEquals(16, tx.ringSize)
        assertEquals(31_000_000L, tx.fee)
        assertEquals(1_000_000_000_000L, tx.paymentTotal)
        assertEquals(250_000_000L, tx.changeTotal)
        assertEquals(31_000_000L, review.totalFee)
    }

    private fun txJson(ringSize: Int = 16, fee: Long = 0): String =
        """{"txs":[{"inputs":1,"ringSize":$ringSize,"fee":$fee,"unlockTime":0,"ringct":true,"destinations":[{"address":"$address","amount":1,"change":false}]}]}"""

    @Test
    fun `rejects malformed review`() {
        assertFailsWith<IllegalArgumentException> {
            MoneroJson.parseReview("""{"txs":[]}""")
        }
        assertFailsWith<IllegalArgumentException> {
            MoneroJson.parseReview(txJson(ringSize = 0))
        }
        assertFailsWith<IllegalArgumentException> {
            MoneroJson.parseReview(txJson(fee = -1))
        }
    }

    @Test
    fun `round trips signed result`() {
        val result = MoneroSignedResult(
            txids = listOf("ab".repeat(32)),
            raw = listOf("02000102"),
            fees = listOf(31_000_000L)
        )
        val encoded = MoneroQr.encodeSigned(result)
        assertEquals(result, MoneroQr.decodeSigned(encoded))
        assertNull(MoneroQr.decodeSigned("GVM2:not-json"))
        assertNull(MoneroQr.decodeSigned("GVM1:whatever"))
    }

    @Test
    fun `rejects invalid signed payload`() {
        assertFailsWith<IllegalArgumentException> {
            MoneroJson.parseSigned("""{"txids":["xyz"],"raw":["00"],"fees":[0]}""")
        }
        assertFailsWith<IllegalArgumentException> {
            MoneroJson.parseSigned("""{"txids":["${"ab".repeat(32)}"],"raw":[],"fees":[0]}""")
        }
    }

    @Test
    fun `round trips unsigned envelope`() {
        val payload = "Monero unsigned tx set\u0005payload".toByteArray(Charsets.ISO_8859_1)
        val encoded = MoneroQr.encodeUnsigned(address, payload)
        val decoded = assertNotNull(MoneroQr.decodeUnsigned(encoded))
        assertEquals(address, decoded.first)
        assertEquals(payload.toList(), decoded.second.toList())
        assertNull(MoneroQr.decodeUnsigned("GVM1:not-an-address:AAAA"))
        assertNull(MoneroQr.decodeUnsigned("GVM1:$address:AAAA"))
    }
}
