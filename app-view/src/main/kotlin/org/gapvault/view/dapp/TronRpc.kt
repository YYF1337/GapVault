package org.gapvault.view.dapp

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes
import org.gapvault.core.tron.TronRawTransaction
import org.gapvault.view.R
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL

/** 观察端 TRON HTTP API（TronGrid 兼容）；冷端不联网。 */
object TronRpc {

    /** 冷端扫码签名往返预留的有效期。 */
    private const val EXTENDED_EXPIRATION_SECONDS = 600L

    /** 可选 TronGrid API Key；配置后显著降低公共节点限流。 */
    @Volatile
    var apiKey: String = ""

    private fun headers(): Map<String, String> =
        if (apiKey.isBlank()) emptyMap() else mapOf("TRON-PRO-API-KEY" to apiKey)

    fun hexAddress(base58: String): String {
        val payload = Base58.decodeCheck(base58)
        require(payload.size == 21 && payload[0] == 0x41.toByte()) { rpcString(R.string.wvm_tron_invalid_address) }
        return Hashes.bytesToHex(payload)
    }

    fun base58Address(hex: String): String {
        val bytes = Hashes.hexToBytes(hex)
        require(bytes.size == 21 && bytes[0] == 0x41.toByte()) { rpcString(R.string.wvm_tron_invalid_hex_address) }
        return Base58.encodeCheck(bytes)
    }

    fun account(api: String, address: String): JSONObject =
        post("$api/wallet/getaccount", JSONObject().put("address", hexAddress(address))
            .put("visible", false))

    fun nowBlock(api: String): JSONObject = post("$api/wallet/getnowblock", JSONObject())

    /** TRX 转账，返回待签交易 JSON。 */
    fun createTrxTransfer(
        api: String,
        owner: String,
        to: String,
        amountSun: Long
    ): JSONObject = signed(
        post(
            "$api/wallet/createtransaction",
            JSONObject()
                .put("owner_address", hexAddress(owner))
                .put("to_address", hexAddress(to))
                .put("amount", amountSun)
                .put("visible", false)
        )
    )

    /** TRC-20 转账，返回待签交易 JSON。 */
    fun createTrc20Transfer(
        api: String,
        owner: String,
        contract: String,
        to: String,
        amount: BigInteger,
        feeLimitSun: Long
    ): JSONObject {
        val parameter = addressWord(to) + uintWord(amount)
        val response = post(
            "$api/wallet/triggersmartcontract",
            JSONObject()
                .put("owner_address", hexAddress(owner))
                .put("contract_address", hexAddress(contract))
                .put("function_selector", "transfer(address,uint256)")
                .put("parameter", parameter)
                .put("fee_limit", feeLimitSun)
                .put("call_value", 0)
                .put("visible", false)
        )
        response.optJSONObject("transaction")?.let { return extendExpiration(it) }
        error(response.optString("Error").ifBlank { rpcString(R.string.wvm_tron_trc20_build_failed) })
    }

    /** Stake 2.0：质押 TRX 获取资源。 */
    fun freezeBalanceV2(
        api: String,
        owner: String,
        amountSun: Long,
        resource: String
    ): JSONObject = signed(
        post(
            "$api/wallet/freezebalancev2",
            stakeBody(owner)
                .put("frozen_balance", amountSun)
                .put("resource", resource)
        )
    )

    /** Stake 2.0：申请解除质押，约 14 天后可提取。 */
    fun unfreezeBalanceV2(
        api: String,
        owner: String,
        amountSun: Long,
        resource: String
    ): JSONObject = signed(
        post(
            "$api/wallet/unfreezebalancev2",
            stakeBody(owner)
                .put("unfreeze_balance", amountSun)
                .put("resource", resource)
        )
    )

    /** Stake 2.0：提取已到期的解质本金。 */
    fun withdrawExpireUnfreeze(api: String, owner: String): JSONObject = signed(
        post("$api/wallet/withdrawexpireunfreeze", stakeBody(owner))
    )

    /** Stake 2.0：取消全部未到期的解质申请。 */
    fun cancelAllUnfreezeV2(api: String, owner: String): JSONObject = signed(
        post("$api/wallet/cancelallunfreezev2", stakeBody(owner))
    )

    /** 领取投票奖励（WithdrawBalance）。 */
    fun withdrawBalance(api: String, owner: String): JSONObject = signed(
        post("$api/wallet/withdrawbalance", stakeBody(owner))
    )

    /** 账户资源与质押状态。 */
    fun accountResource(api: String, address: String): JSONObject =
        post(
            "$api/wallet/getaccountresource",
            JSONObject().put("address", hexAddress(address)).put("visible", false)
        )

    /** 资源代理：向其他账户出借能量或带宽。 */
    fun delegateResource(
        api: String,
        owner: String,
        receiver: String,
        amountSun: Long,
        resource: String,
        lock: Boolean,
        lockPeriod: Long
    ): JSONObject = signed(
        post(
            "$api/wallet/delegateresource",
            stakeBody(owner)
                .put("receiver_address", hexAddress(receiver))
                .put("balance", amountSun)
                .put("resource", resource)
                .put("lock", lock)
                .put("lock_period", lockPeriod)
        )
    )

    /** 收回已代理的资源。 */
    fun unDelegateResource(
        api: String,
        owner: String,
        receiver: String,
        amountSun: Long,
        resource: String
    ): JSONObject = signed(
        post(
            "$api/wallet/undelegateresource",
            stakeBody(owner)
                .put("receiver_address", hexAddress(receiver))
                .put("balance", amountSun)
                .put("resource", resource)
        )
    )

    /** 为超级代表投票；票数为 Tron Power 单位。 */
    fun voteWitness(
        api: String,
        owner: String,
        votes: Map<String, Long>
    ): JSONObject {
        val voteArray = JSONArray()
        votes.forEach { (address, count) ->
            voteArray.put(
                JSONObject()
                    .put("vote_address", hexAddress(address))
                    .put("vote_count", count)
            )
        }
        return signed(
            post(
                "$api/wallet/votewitnessaccount",
                stakeBody(owner).put("votes", voteArray)
            )
        )
    }

    /**
     * 账户权限变更：提交完整 owner 与 active 权限结构。
     *
     * witness 权限由超级代表账户维护，普通账户不提交，节点保持原值。
     */
    fun accountPermissionUpdate(
        api: String,
        owner: String,
        ownerPermission: JSONObject,
        actives: JSONArray
    ): JSONObject = signed(
        post(
            "$api/wallet/accountpermissionupdate",
            stakeBody(owner)
                .put("owner", ownerPermission)
                .put("actives", actives)
        )
    )

    private fun stakeBody(owner: String): JSONObject =
        JSONObject().put("owner_address", hexAddress(owner)).put("visible", false)

    /** 系统合约 API 直接返回交易对象；带外层包装时取 transaction 字段。 */
    private fun signed(response: JSONObject): JSONObject {
        response.optJSONObject("transaction")?.let { return extendExpiration(it) }
        if (response.has("txID")) return extendExpiration(response)
        error(response.optString("Error").ifBlank { rpcString(R.string.wvm_tron_trc20_build_failed) })
    }

    /**
     * 节点默认 expiration 约 60 秒，冷端扫码核对往返不足。
     * 延长到 10 分钟后重写 raw_data_hex 并重算 txID，冷端校验仍一致。
     */
    private fun extendExpiration(tx: JSONObject): JSONObject {
        val hex = tx.optString("raw_data_hex")
        if (hex.isBlank()) return tx
        val raw = Hashes.hexToBytes(hex)
        val expiration = System.currentTimeMillis() / 1000 + EXTENDED_EXPIRATION_SECONDS
        val rewritten = TronRawTransaction.rewriteExpiration(raw, expiration)
        val newHex = Hashes.bytesToHex(rewritten)
        tx.put("raw_data_hex", newHex)
        tx.optJSONObject("raw_data")?.put("expiration", expiration)
        val txId = Hashes.bytesToHex(
            java.security.MessageDigest.getInstance("SHA-256").digest(rewritten)
        )
        if (tx.has("txID")) tx.put("txID", txId)
        if (tx.has("tx_id")) tx.put("tx_id", txId)
        return tx
    }

    /** 读取 TRC-20 余额最小单位。 */
    fun trc20Balance(api: String, owner: String, contract: String): BigInteger {
        val response = post(
            "$api/wallet/triggerconstantcontract",
            JSONObject()
                .put("owner_address", hexAddress(owner))
                .put("contract_address", hexAddress(contract))
                .put("function_selector", "balanceOf(address)")
                .put("parameter", addressWord(owner))
                .put("visible", false)
        )
        val value = response.optJSONArray("constant_result")?.optString(0).orEmpty()
        return if (value.isBlank()) BigInteger.ZERO else BigInteger(value, 16)
    }

    fun broadcast(api: String, signed: JSONObject): JSONObject =
        post("$api/wallet/broadcasttransaction", signed)

    /** 按 txID 读取链上交易，含已有签名数组。 */
    fun transactionById(api: String, txId: String): JSONObject =
        post(
            "$api/wallet/gettransactionbyid",
            JSONObject().put("value", txId.removePrefix("0x").lowercase())
        )

    /** 查询多签交易当前签名权重；节点会返回阈值与已批准地址。 */
    fun signWeight(api: String, transaction: JSONObject): JSONObject =
        post("$api/wallet/getsignweight", transaction)

    /** 超级代表列表，含票数、佣金与出块统计。 */
    fun listWitnesses(api: String): JSONObject =
        post("$api/wallet/listwitnesses", JSONObject())

    /** TronScan 见证人名称；失败时由调用方回退到 url 域名或短地址。 */
    fun witnessNames(): Map<String, String> {
        val text = RpcHttp.getText(WITNESS_NAMES_URL)
        val array = JSONArray(text)
        val names = mutableMapOf<String, String>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val address = item.optString("address").trim()
            val name = item.optString("name").trim()
            if (address.isNotBlank() && name.isNotBlank()) names[address] = name
        }
        return names
    }

    /** 本账户代理出去的接收方列表。 */
    fun delegatedResourceIndexV2(api: String, owner: String): JSONObject =
        post(
            "$api/wallet/getdelegatedresourceaccountindexv2",
            JSONObject().put("value", hexAddress(owner)).put("visible", false)
        )

    /** 本账户对指定接收方的代理明细。 */
    fun delegatedResourceV2(api: String, owner: String, receiver: String): JSONObject =
        post(
            "$api/wallet/getdelegatedresourcev2",
            JSONObject()
                .put("fromAddress", hexAddress(owner))
                .put("toAddress", normalizeHex(receiver))
                .put("visible", false)
        )

    /** 待打包交易 txID 列表；该节点接口仅支持 GET。 */
    fun pendingTransactionIds(api: String): List<String> {
        val text = RpcHttp.getText("$api/wallet/gettransactionlistfrompending", headers())
        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        val array = json.optJSONArray("txId") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf(String::isNotBlank)
        }
    }

    /** 当前地址的待打包交易：账户接口一次取回，必要时与待打包池 txID 求交。 */
    fun pendingTransactions(api: String, address: String): List<JSONObject> {
        val pendingIds = runCatching { pendingTransactionIds(api) }
            .getOrNull()?.toHashSet()
        val text = RpcHttp.getText(
            "$api/v1/accounts/$address/transactions?only_confirmed=false&limit=200",
            headers()
        )
        val data = runCatching { JSONObject(text) }.getOrNull()
            ?.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val tx = data.optJSONObject(index) ?: return@mapNotNull null
            val pending = when {
                pendingIds == null -> tx.optLong("blockNumber", 0L) == 0L
                pendingIds.isEmpty() -> false
                else -> pendingIds.contains(tx.optString("txID"))
            }
            tx.takeIf { pending }
        }
    }

    /** 地址既可能是 Base58，也可能是节点返回的 hex。 */
    fun normalizeHex(address: String): String =
        if (address.startsWith("T")) hexAddress(address) else address.removePrefix("0x").lowercase()

    /** 32 字节地址参数。 */
    fun addressWord(address: String): String =
        "0".repeat(24) + hexAddress(address).substring(2)

    fun uintWord(value: BigInteger): String =
        value.toString(16).padStart(64, '0')

    fun formatSun(value: BigInteger): String =
        java.math.BigDecimal(value, 6).stripTrailingZeros().toPlainString()

    fun parseSun(value: String): BigInteger? = runCatching {
        java.math.BigDecimal(value.trim()).movePointRight(6).toBigIntegerExact()
    }.getOrNull()

    /** 节点或第三方接口返回的地址统一为 Base58。 */
    fun normalizeBase58(address: String): String =
        if (address.startsWith("T")) address else base58Address(normalizeHex(address))

    private const val WITNESS_NAMES_URL =
        "https://apilist.tronscanapi.com/api/witness?sort=-votes&limit=100"

    private fun post(url: String, body: JSONObject): JSONObject {
        var attempt = 0
        while (true) {
            try {
                return postOnce(url, body)
            } catch (failure: Exception) {
                val text = failure.message.orEmpty()
                val throttled = text.contains("credit rate exceeded", ignoreCase = true) ||
                    text.contains("suspended", ignoreCase = true) ||
                    text.contains("SERVER_BUSY", ignoreCase = true)
                if (!throttled || attempt >= 1) throw failure
                attempt += 1
                Thread.sleep(5_500)
            }
        }
    }

    private fun postOnce(url: String, body: JSONObject): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            headers().forEach { (name, value) -> setRequestProperty(name, value) }
        }
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val raw = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = raw?.let { input ->
            val decoded = if (connection.contentEncoding?.contains("gzip", ignoreCase = true) == true) {
                java.util.zip.GZIPInputStream(input)
            } else {
                input
            }
            decoded.bufferedReader().use { it.readText() }
        }.orEmpty()
        if (text.isBlank()) error(rpcString(R.string.wvm_tron_no_response))
        val json = JSONObject(text)
        if (json.has("Error")) error(json.optString("Error"))
        return json
    }
}
