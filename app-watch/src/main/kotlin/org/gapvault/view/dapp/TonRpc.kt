package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.net.URLEncoder

/** 观察端 TON HTTP API（toncenter v2 兼容）。 */
object TonRpc {

    data class WalletState(val balance: BigInteger, val seqno: Long, val deployed: Boolean)

    fun wallet(endpoint: String, address: String): WalletState {
        val encoded = URLEncoder.encode(address, "UTF-8")
        val info = RpcHttp.get("$endpoint/getAddressInformation?address=$encoded")
        if (!info.optBoolean("ok", true)) {
            error(info.optString("error").ifBlank { rpcString(R.string.wvm_ton_node_error) })
        }
        val state = info.optJSONObject("result") ?: error(rpcString(R.string.wvm_ton_no_account_state))
        val balance = state.optString("balance").toBigIntegerOrNull() ?: BigInteger.ZERO
        if (state.optString("state") != "active") {
            return WalletState(balance, 0, deployed = false)
        }
        val wallet = RpcHttp.get("$endpoint/getWalletInformation?address=$encoded")
        val result = wallet.optJSONObject("result") ?: return WalletState(balance, 0, true)
        val seqno = result.optString("seqno").toLongOrNull() ?: 0L
        return WalletState(balance, seqno, deployed = true)
    }

    /** 查询 owner 与 mint 对应的 Jetton 钱包地址（tonapi v2 端点）。 */
    fun jettonWalletAddress(
        endpoint: String,
        ownerAddress: String,
        jettonMaster: String
    ): String {
        val owner = URLEncoder.encode(ownerAddress, "UTF-8")
        val master = URLEncoder.encode(jettonMaster, "UTF-8")
        val response = RpcHttp.get(
            "$endpoint/v2/jettons/wallet?owner_address=$owner&jetton_address=$master"
        )
        return response.optString("address").takeIf { it.isNotBlank() }
            ?: error(rpcString(R.string.wvm_ton_node_error))
    }

    /** 提交 BOC，返回交易哈希。 */
    fun sendBoc(endpoint: String, bocBase64: String): String {
        val response = RpcHttp.post(
            "$endpoint/sendBocReturnHash",
            JSONObject().put("boc", bocBase64)
        )
        if (!response.optBoolean("ok", true)) {
            error(response.optString("error").ifBlank { rpcString(R.string.wvm_ton_broadcast_failed) })
        }
        return response.optJSONObject("result")?.optString("hash")?.takeIf { it.isNotBlank() }
            ?: rpcString(R.string.wvm_ton_submitted)
    }

    /** 账户持有的 Jetton 列表（tonapi v2）。 */
    data class JettonHolding(
        val master: String,
        val symbol: String,
        val name: String,
        val balance: String,
        val decimals: Int
    )

    fun jettonHoldings(endpoint: String, account: String): List<JettonHolding> {
        val encoded = URLEncoder.encode(account, "UTF-8")
        val response = RpcHttp.get("$endpoint/v2/accounts/$encoded/jettons")
        val array = response.optJSONArray("balances") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val jetton = item.optJSONObject("jetton") ?: continue
                val address = jetton.optString("address")
                if (address.isBlank()) continue
                val balance = item.optString("balance").ifBlank { "0" }
                if (balance.toBigIntegerOrNull()?.signum() != 1) continue
                add(
                    JettonHolding(
                        master = address,
                        symbol = jetton.optString("symbol").ifBlank { "Jetton" },
                        name = jetton.optString("name").ifBlank { address.take(12) },
                        balance = balance,
                        decimals = jetton.optInt("decimals", 9)
                    )
                )
            }
        }
    }

    /** 账户持有的 NFT；优先使用 tonapi.io 的元数据，toncenter 端点回退到公共实例。 */
    data class NftItem(
        val address: String,
        val name: String,
        val collection: String?,
        val image: String?
    )

    fun nftItems(endpoint: String, account: String): List<NftItem> {
        val encoded = URLEncoder.encode(account, "UTF-8")
        val base = endpoint.trimEnd('/')
        val apiBase = if (base.contains("tonapi.io")) base.substringBefore("/v2") else "https://tonapi.io"
        val response = RpcHttp.get(
            "$apiBase/v2/accounts/$encoded/nfts?limit=100&indirect_ownership=false"
        )
        val array = response.optJSONArray("nft_items") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val address = item.optString("address")
                if (address.isBlank()) continue
                val metadata = item.optJSONObject("metadata")
                val name = metadata?.optString("name")?.takeIf { it.isNotBlank() }
                    ?: item.optString("index").takeIf { it.isNotBlank() }
                    ?: "NFT ${address.take(6)}"
                val collection = item.optJSONObject("collection")
                    ?.optString("name")
                    ?.takeIf { it.isNotBlank() }
                val image = metadata?.optString("image")?.takeIf { it.isNotBlank() }
                add(NftItem(address, name, collection, image))
            }
        }
    }

    fun formatUnits(value: BigInteger, decimals: Int = 9): String =
        BigDecimal(value, decimals).stripTrailingZeros().toPlainString()    fun parseUnits(text: String, decimals: Int = 9): BigInteger? = runCatching {
        BigDecimal(text.trim()).movePointRight(decimals).toBigIntegerExact()
    }.getOrNull()
}
