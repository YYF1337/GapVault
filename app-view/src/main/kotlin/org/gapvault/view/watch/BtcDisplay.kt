package org.gapvault.view.watch

import org.json.JSONObject
import kotlin.math.ceil

/** 新建的描述符钱包在首次查询前也会返回 0，不把该值当作链上余额。 */
internal fun knownBtcBalance(sat: Long, hasHistory: Boolean, synced: Boolean): Long? =
    sat.takeIf { synced || hasHistory || it != 0L }

internal object BtcFeeRate {
    private val range = 1L..1000L

    fun parse(text: String): Long? {
        val digits = text.trim()
        if (digits.length !in 1..4 || digits.any { it !in '0'..'9' }) return null
        return digits.toLong().takeIf { it in range }
    }

    fun estimate(response: JSONObject): Long? {
        for (target in listOf("2", "3", "6", "1", "12", "144")) {
            val value = response.optDouble(target, Double.NaN)
            if (value.isFinite() && value > 0) {
                return ceil(value).toLong().takeIf { it in range }
            }
        }
        return null
    }
}
