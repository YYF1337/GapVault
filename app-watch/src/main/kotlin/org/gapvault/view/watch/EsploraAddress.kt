package org.gapvault.view.watch

import org.gapvault.core.btc.AddressPsbtBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 单地址只读查询；用于粘贴地址导入的观察钱包。 */
internal object EsploraAddress {

    fun utxos(esploraUrl: String, address: String): List<AddressPsbtBuilder.Utxo> {
        val array = JSONArray(get(esploraUrl, "/address/${encode(address)}/utxo"))
        return (0 until array.length()).mapNotNull { index ->
            runCatching {
                val item = array.getJSONObject(index)
                AddressPsbtBuilder.Utxo(
                    txid = item.getString("txid"),
                    vout = item.getInt("vout"),
                    valueSat = item.getLong("value")
                )
            }.getOrNull()
        }
    }

    fun transactionHex(esploraUrl: String, txid: String): ByteArray =
        hexToBytes(getText(esploraUrl, "/tx/${encode(txid)}/hex").trim())

    fun feeRateSatPerVb(esploraUrl: String): Long? {
        val json = JSONObject(get(esploraUrl, "/fee-estimates"))
        return listOf("2", "3", "6", "1")
            .firstNotNullOfOrNull { target -> json.optDouble(target, -1.0).takeIf { it > 0 } }
            ?.let { kotlin.math.ceil(it).toLong().coerceIn(1L, 1000L) }
    }

    fun broadcast(esploraUrl: String, txHex: String): String =
        postText(esploraUrl, "/tx", txHex)

    fun balanceSat(esploraUrl: String, address: String): Long {
        val json = JSONObject(get(esploraUrl, "/address/${encode(address)}"))
        val chain = json.optJSONObject("chain_stats")
        val mempool = json.optJSONObject("mempool_stats")
        return stats(chain) + stats(mempool)
    }

    fun transactions(esploraUrl: String, address: String): List<WatchTx> {
        val array = JSONArray(get(esploraUrl, "/address/${encode(address)}/txs"))
        return (0 until array.length()).mapNotNull { index ->
            runCatching { parseTx(array.getJSONObject(index), address) }.getOrNull()
        }
    }

    private fun stats(json: JSONObject?): Long {
        if (json == null) return 0L
        return json.optLong("funded_txo_sum") - json.optLong("spent_txo_sum")
    }

    private fun parseTx(tx: JSONObject, address: String): WatchTx {
        var sent = 0L
        var received = 0L
        val inputs = tx.optJSONArray("vin") ?: JSONArray()
        for (index in 0 until inputs.length()) {
            val prevout = inputs.optJSONObject(index)?.optJSONObject("prevout") ?: continue
            if (prevout.optString("scriptpubkey_address") == address) {
                sent += prevout.optLong("value")
            }
        }
        val outputs = tx.optJSONArray("vout") ?: JSONArray()
        for (index in 0 until outputs.length()) {
            val out = outputs.optJSONObject(index) ?: continue
            if (out.optString("scriptpubkey_address") == address) {
                received += out.optLong("value")
            }
        }
        val status = tx.optJSONObject("status")
        val confirmed = status?.optBoolean("confirmed") == true
        val height = if (confirmed) status?.optInt("block_height") else null
        val timestamp = status?.optLong("block_time", 0L)?.takeIf { it > 0L }?.times(1000L)
        return WatchTx(tx.getString("txid"), sent, received, height, timestamp)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun get(esploraUrl: String, path: String): String =
        read(connect(esploraUrl, path, "GET"))

    private fun getText(esploraUrl: String, path: String): String =
        read(connect(esploraUrl, path, "GET"))

    private fun postText(esploraUrl: String, path: String, body: String): String {
        val connection = connect(esploraUrl, path, "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "text/plain")
        }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return read(connection)
    }

    private fun connect(esploraUrl: String, path: String, method: String): HttpURLConnection =
        (URL(esploraUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Accept", "application/json")
        }

    private fun read(connection: HttpURLConnection): String {
        val code = connection.responseCode
        val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("HTTP $code")
        return text
    }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0 && hex.isNotEmpty()) { "交易数据为空" }
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
