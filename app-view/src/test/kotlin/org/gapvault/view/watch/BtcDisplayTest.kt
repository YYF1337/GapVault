package org.gapvault.view.watch

import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BtcDisplayTest {
    @Test
    fun aFreshDatabaseDoesNotProveZeroBalance() {
        assertNull(knownBtcBalance(0, hasHistory = false, synced = false))
        assertEquals(0L, knownBtcBalance(0, hasHistory = false, synced = true))
        assertEquals(0L, knownBtcBalance(0, hasHistory = true, synced = false))
        assertEquals(123L, knownBtcBalance(123, hasHistory = true, synced = false))
    }

    @Test
    fun manualFeesMustMatchExactly() {
        assertEquals(1L, BtcFeeRate.parse("1"))
        assertEquals(1000L, BtcFeeRate.parse(" 1000 "))
        for (text in listOf("", "0", "-1", "+5", "1e2", "1.5", "1001", "90000")) {
            assertNull(BtcFeeRate.parse(text))
        }
    }

    @Test
    fun estimatesAreRoundedUpWithoutInventingFallbacks() {
        assertNull(BtcFeeRate.estimate(JSONObject()))
        assertNull(BtcFeeRate.estimate(JSONObject("""{"2":1000.01}""")))
        assertEquals(2L, BtcFeeRate.estimate(JSONObject("""{"2":1.01,"3":1}""")))
        assertEquals(4L, BtcFeeRate.estimate(JSONObject("""{"2":0,"6":4}""")))
    }
}
