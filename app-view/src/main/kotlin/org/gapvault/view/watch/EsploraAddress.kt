package org.gapvault.view.watch

import org.gapvault.core.btc.AddressPsbtBuilder
import org.gapvault.view.dapp.RpcHttp
import org.json.JSONArray
import org.json.JSONObject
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
        hexToBytes(get(esploraUrl, "/tx/${encode(txid)}/hex").trim())

    fun feeRateSatPerVb(esploraUrl: String): Long? =
        BtcFeeRate.estimate(JSONObject(get(esploraUrl, "/fee-estimates")))

    fun broadcast(esploraUrl: String, txHex: String): String =
        RpcHttp.postText(esploraUrl.trimEnd('/') + "/tx", txHex)

    fun balanceSat(esploraUrl: String, address: String): Long {
        val json = JSONObject(get(esploraUrl, "/address/${encode(address)}"))
        return parseBalance(json)
    }

    fun transactions(esploraUrl: String, address: String): List<WatchTx> {
        val array = JSONArray(get(esploraUrl, "/address/${encode(address)}/txs"))
        return (0 until array.length()).mapNotNull { index ->
            runCatching { parseTx(array.getJSONObject(index), address) }.getOrNull()
        }
    }

    internal fun parseBalance(json: JSONObject): Long {
        fun sum(stats: JSONObject, field: String): Long =
            stats.get(field).toString().toLong().also { require(it >= 0) }
        fun net(stats: JSONObject) = sum(stats, "funded_txo_sum") - sum(stats, "spent_txo_sum")
        val balance = Math.addExact(net(json.getJSONObject("chain_stats")), net(json.getJSONObject("mempool_stats")))
        require(balance in 0..2_100_000_000_000_000L)
        return balance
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
        RpcHttp.getText(esploraUrl.trimEnd('/') + path)

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0 && hex.isNotEmpty()) { "交易数据为空" }
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
