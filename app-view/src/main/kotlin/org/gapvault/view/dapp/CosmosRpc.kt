package org.gapvault.view.dapp

import org.gapvault.view.R
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/** 观察端 Cosmos REST；固定原生 denom `uatom` 与 cosmos1 前缀。 */
object CosmosRpc {

    const val DENOM = "uatom"
    const val DEFAULT_CHAIN_ID = "cosmoshub-4"
    const val DEFAULT_FEE = "5000"
    const val DEFAULT_GAS = 200_000L

    data class AccountInfo(val accountNumber: Long, val sequence: Long)

    fun balance(endpoint: String, address: String): BigInteger {
        val response = RpcHttp.get("$endpoint/cosmos/bank/v1beta1/balances/$address")
        val balances = response.optJSONArray("balances") ?: return BigInteger.ZERO
        for (index in 0 until balances.length()) {
            val coin = balances.optJSONObject(index) ?: continue
            if (coin.optString("denom") == DENOM) {
                return coin.optString("amount").toBigIntegerOrNull() ?: BigInteger.ZERO
            }
        }
        return BigInteger.ZERO
    }

    fun account(endpoint: String, address: String): AccountInfo {
        val response = RpcHttp.get("$endpoint/cosmos/auth/v1beta1/accounts/$address")
        val account = response.optJSONObject("account") ?: error(rpcString(R.string.wvm_cosmos_no_account_info))
        val base = account.optJSONObject("base_account") ?: account
        val number = base.optString("account_number").toLongOrNull()
            ?: error(rpcString(R.string.wvm_cosmos_missing_account_number))
        val sequence = base.optString("sequence").toLongOrNull()
            ?: error(rpcString(R.string.wvm_cosmos_missing_sequence))
        return AccountInfo(number, sequence)
    }

    fun chainId(endpoint: String): String {
        val response = runCatching {
            RpcHttp.get("$endpoint/cosmos/base/tendermint/v1beta1/node_info")
        }.getOrNull() ?: return DEFAULT_CHAIN_ID
        val node = response.optJSONObject("default_node_info")
            ?: response.optJSONObject("node_info")
        return node?.optString("network")?.takeIf { it.isNotBlank() } ?: DEFAULT_CHAIN_ID
    }

    /** 广播 TxRaw，返回交易哈希。 */
    fun broadcast(endpoint: String, txBytesBase64: String): String {
        val body = JSONObject()
            .put("tx_bytes", txBytesBase64)
            .put("mode", "BROADCAST_MODE_SYNC")
        val response = RpcHttp.post("$endpoint/cosmos/tx/v1beta1/txs", body)
        val tx = response.optJSONObject("tx_response") ?: response
        val code = tx.optInt("code", 0)
        if (code != 0) {
            error(tx.optString("raw_log").ifBlank { rpcString(R.string.wvm_cosmos_broadcast_failed_code, code) })
        }
        return tx.optString("txhash").ifBlank { error(rpcString(R.string.wvm_cosmos_no_txhash)) }
    }

    /** 活跃验证人；按委托量排序后返回前 [limit] 个。 */
    data class ValidatorInfo(
        val operatorAddress: String,
        val moniker: String,
        val tokens: String
    )

    fun validators(endpoint: String, limit: Int = 100): List<ValidatorInfo> {
        val response = RpcHttp.get(
            "$endpoint/cosmos/staking/v1beta1/validators" +
                "?status=BOND_STATUS_BONDED&pagination.limit=$limit"
        )
        val array = response.optJSONArray("validators") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val address = item.optString("operator_address")
                if (address.isBlank()) continue
                add(
                    ValidatorInfo(
                        operatorAddress = address,
                        moniker = item.optJSONObject("description")
                            ?.optString("moniker")
                            ?.ifBlank { null }
                            ?: address.take(18),
                        tokens = item.optString("tokens")
                    )
                )
            }
        }.sortedByDescending { it.tokens.toBigIntegerOrNull() ?: BigInteger.ZERO }
    }

    /** 我的委托列表；用于一键填入解绑/领奖目标。 */
    data class DelegationInfo(val validator: String, val amount: String)

    fun delegations(endpoint: String, delegator: String): List<DelegationInfo> {
        val response = RpcHttp.get(
            "$endpoint/cosmos/staking/v1beta1/delegations/$delegator"
        )
        val array = response.optJSONArray("delegation_responses") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val validator = item.optJSONObject("delegation")
                    ?.optString("validator_address")
                    ?.takeIf { it.isNotBlank() } ?: continue
                val amount = item.optJSONObject("balance")?.optString("amount").orEmpty()
                add(DelegationInfo(validator, amount))
            }
        }
    }

    /** 投票中的治理提案。 */
    data class ProposalInfo(val id: Long, val title: String)

    fun votingProposals(endpoint: String, limit: Int = 30): List<ProposalInfo> {
        val response = RpcHttp.get(
            "$endpoint/cosmos/gov/v1beta1/proposals?proposal_status=2&pagination.limit=$limit"
        )
        val array = response.optJSONArray("proposals") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("proposal_id").toLongOrNull() ?: continue
                val title = item.optJSONObject("content")?.optString("title")
                    ?.ifBlank { null }
                    ?: item.optString("title").ifBlank { "#$id" }
                add(ProposalInfo(id, title))
            }
        }.sortedByDescending { it.id }
    }

    fun formatUnits(value: BigInteger, decimals: Int = 6): String =
        BigDecimal(value, decimals).stripTrailingZeros().toPlainString()

    fun parseUnits(text: String, decimals: Int = 6): BigInteger? = runCatching {
        BigDecimal(text.trim()).movePointRight(decimals).toBigIntegerExact()
    }.getOrNull()
}
