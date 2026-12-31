package org.gapvault.view.dapp

import org.gapvault.core.chain.Chain
import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.MathContext
import java.net.URLEncoder

/** 观察端 UTXO 查询与广播；覆盖 Litecoin、Dogecoin、Bitcoin Cash、Zcash 透明地址。 */
object UtxoRpc {

    data class UtxoRef(
        val txid: String,
        val vout: Int,
        val valueSat: Long
    )

    fun utxos(chain: Chain, address: String): List<UtxoRef> = when (chain) {
        Chain.LTC -> litecoinUtxos(address)
        Chain.DOGE -> dogecoinUtxos(address)
        Chain.BCH -> bitcoinCashUtxos(address)
        Chain.ZEC -> zcashUtxos(address)
        else -> error(rpcString(R.string.wvm_utxo_chain_unsupported, chain.displayName))
    }

    fun broadcast(chain: Chain, rawHex: String): String = when (chain) {
        Chain.LTC -> litecoinBroadcast(rawHex)
        Chain.DOGE -> dogecoinBroadcast(rawHex)
        Chain.BCH -> blockchairBroadcast("bitcoin-cash", rawHex)
        Chain.ZEC -> blockchairBroadcast("zcash", rawHex)
        else -> error(rpcString(R.string.wvm_utxo_chain_unsupported, chain.displayName))
    }

    /**
     * 本地手续费估算。
     *
     * Zcash 按 ZIP-317 惯例费用：每个逻辑动作 5000 zats，最少 2 个动作；
     * 其余链按 P2PKH 输入 148 字节、输出 68 字节与 10 sat/vB 估算。
     */
    fun estimatedFee(chain: Chain, inputCount: Int, outputCount: Int): Long = when (chain) {
        Chain.ZEC -> 5000L * maxOf(2, inputCount, outputCount)
        else -> (10L + inputCount * 148L + outputCount * 68L) * 10L
    }

    fun formatUnits(valueSat: Long, decimals: Int = 8): String =
        BigDecimal.valueOf(valueSat).movePointLeft(decimals)
            .round(MathContext(16)).stripTrailingZeros().toPlainString()

    fun parseUnits(text: String, decimals: Int = 8): Long? = runCatching {
        val raw = text.trim()
        if (raw.length !in 1..64 || raw.any { it !in '0'..'9' && it != '.' }) return null
        val value = BigDecimal(raw)
        if (value.signum() < 0) return null
        val units = value.movePointRight(decimals).toBigIntegerExact()
        if (units.bitLength() > 62) return null
        units.toLong()
    }.getOrNull()

    private fun litecoinUtxos(address: String): List<UtxoRef> {
        val endpoint = "https://litecoinspace.org/api/address/$address/utxo"
        val array = runCatching { JSONArray(RpcHttp.getText(endpoint)) }.getOrElse {
            error(rpcString(R.string.wvm_utxo_query_failed, it.message ?: ""))
        }
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            UtxoRef(
                txid = item.optString("txid"),
                vout = item.optInt("vout"),
                valueSat = item.optLong("value")
            ).takeIf { it.txid.length == 64 && it.valueSat > 0 }
        }
    }

    private fun litecoinBroadcast(rawHex: String): String {
        val result = runCatching {
            RpcHttp.postText(
                "https://litecoinspace.org/api/tx",
                rawHex,
                "text/plain"
            ).trim()
        }.getOrElse {
            error(rpcString(R.string.wvm_utxo_broadcast_failed, it.message ?: ""))
        }
        require(result.matches(Regex("[0-9a-fA-F]{64}"))) {
            rpcString(R.string.wvm_utxo_broadcast_failed, result)
        }
        return result
    }

    private fun dogecoinUtxos(address: String): List<UtxoRef> {
        val endpoint = "https://api.blockcypher.com/v1/doge/main/addrs/" +
            "$address?unspentOnly=true"
        val root = runCatching { RpcHttp.get(endpoint) }.getOrElse {
            error(rpcString(R.string.wvm_utxo_query_failed, it.message ?: ""))
        }
        val refs = root.optJSONArray("txrefs") ?: JSONArray()
        return (0 until refs.length()).mapNotNull { index ->
            val item = refs.optJSONObject(index) ?: return@mapNotNull null
            UtxoRef(
                txid = item.optString("tx_hash"),
                vout = item.optInt("tx_output_n"),
                valueSat = item.optLong("value")
            ).takeIf { it.txid.length == 64 && it.valueSat > 0 }
        }
    }

    private fun dogecoinBroadcast(rawHex: String): String {
        val root = runCatching {
            RpcHttp.post(
                "https://api.blockcypher.com/v1/doge/main/txs/push",
                JSONObject().put("tx", rawHex)
            )
        }.getOrElse {
            error(rpcString(R.string.wvm_utxo_broadcast_failed, it.message ?: ""))
        }
        val hash = root.optString("hash")
        require(hash.matches(Regex("[0-9a-fA-F]{64}"))) {
            rpcString(R.string.wvm_utxo_broadcast_failed, root.toString())
        }
        return hash
    }

    private fun bitcoinCashUtxos(address: String): List<UtxoRef> {
        val endpoint = "https://api.blockchair.com/bitcoin-cash/dashboards/address/$address"
        val root = runCatching { RpcHttp.get(endpoint) }.getOrElse {
            error(rpcString(R.string.wvm_utxo_query_failed, it.message ?: ""))
        }
        val data = root.optJSONObject("data") ?: error(
            rpcString(R.string.wvm_utxo_query_failed, "missing data")
        )
        val entry = data.optJSONObject(address) ?: error(
            rpcString(R.string.wvm_utxo_query_failed, "missing address")
        )
        val utxo = entry.optJSONArray("utxo") ?: JSONArray()
        return (0 until utxo.length()).mapNotNull { index ->
            val item = utxo.optJSONObject(index) ?: return@mapNotNull null
            UtxoRef(
                txid = item.optString("transaction_hash"),
                vout = item.optInt("index"),
                valueSat = item.optLong("value")
            ).takeIf { it.txid.length == 64 && it.valueSat > 0 }
        }
    }

    private fun zcashUtxos(address: String): List<UtxoRef> {
        val endpoint = "https://api.blockchair.com/zcash/dashboards/address/$address?limit=100"
        val root = runCatching { RpcHttp.get(endpoint) }.getOrElse {
            error(rpcString(R.string.wvm_utxo_query_failed, it.message ?: ""))
        }
        val data = root.optJSONObject("data") ?: error(
            rpcString(R.string.wvm_utxo_query_failed, "missing data")
        )
        val entry = data.optJSONObject(address) ?: error(
            rpcString(R.string.wvm_utxo_query_failed, "missing address")
        )
        val utxo = entry.optJSONArray("utxo") ?: JSONArray()
        return (0 until utxo.length()).mapNotNull { index ->
            val item = utxo.optJSONObject(index) ?: return@mapNotNull null
            UtxoRef(
                txid = item.optString("transaction_hash"),
                vout = item.optInt("index"),
                valueSat = item.optLong("value")
            ).takeIf { it.txid.length == 64 && it.valueSat > 0 }
        }
    }

    private fun blockchairBroadcast(path: String, rawHex: String): String {
        val body = "data=" + URLEncoder.encode(rawHex, "UTF-8")
        val root = runCatching {
            JSONObject(
                RpcHttp.postForm(
                    "https://api.blockchair.com/$path/push/transaction",
                    body
                )
            )
        }.getOrElse {
            error(rpcString(R.string.wvm_utxo_broadcast_failed, it.message ?: ""))
        }
        val hash = root.optJSONObject("data")?.optString("transaction_hash").orEmpty()
        require(hash.matches(Regex("[0-9a-fA-F]{64}"))) {
            rpcString(R.string.wvm_utxo_broadcast_failed, root.toString())
        }
        return hash
    }
}
