package org.gapvault.core.dapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.math.BigInteger
import java.math.BigDecimal
import java.math.MathContext
import java.nio.charset.CodingErrorAction
import org.gapvault.core.tron.TronPermission
import org.gapvault.core.tron.TronRawTransaction

/**
 * 将常见 dApp 协议的请求解析为统一模型。
 *
 * 只做解析与风险标记；无法完整解码的调用标记为禁止签名，不猜测字段含义。
 */
object DappDecoder {

    private val ADDRESS = Regex("^0x[0-9a-fA-F]{40}$")

    fun decode(input: String): DappRequest {
        var raw = input.trim()
        if (raw.isEmpty()) throw DappDecodeException("请求为空")
        if (raw.startsWith("wc:", ignoreCase = true)) return decodePairing(raw)

        if (DappEnvelope.isEnvelope(raw)) {
            raw = DappEnvelope.decode(raw).raw
        }

        val root = parseObject(raw)
        val origin = originOf(root)
        val chainHint = root.text("chainId") ?: root.text("chain_id")

        root.obj("request")?.takeIf { it.text("method") != null }?.let { request ->
            return decodeJsonRpc(request, origin, chainHint, raw)
        }

        val method = root.text("method")
        val action = root.text("action")
        if (method == "tron_signMessage") {
            return decodeTronMessage(root, method, chainHint, origin, raw)
        }
        if (method?.startsWith("tron_") == true || action in setOf("sendTransaction", "sign")) {
            return decodeTron(root, method ?: action, chainHint, origin, raw)
        }

        if (root.has("messages") || root.text("event") == "connect") {
            return decodeTon(root, origin, raw)
        }

        if (root.has("raw_data") || root.obj("transaction")?.has("raw_data") == true) {
            return decodeTron(root, method, chainHint, origin, raw)
        }

        if (method != null) {
            return decodeJsonRpc(root, origin, chainHint, raw)
        }

        if (root.has("recipient") && root.has("amount") && root.has("fee")) {
            return decodeKeeper(root, raw)
        }

        throw DappDecodeException("无法识别 dApp 请求格式")
    }

    // ---- WalletConnect ----

    private fun decodePairing(raw: String): DappRequest {
        val body = raw.removePrefix("wc:")
        val topic = body.substringBefore('@')
        val query = body.substringAfter('?', "")
        val relay = query.split('&')
            .firstOrNull { it.startsWith("relay-protocol=") }
            ?.substringAfter('=')
            ?.ifBlank { null }
        return DappRequest(
            protocol = DappProtocol.WALLETCONNECT,
            method = DappMethod.CONNECT,
            rawMethod = "session_proposal",
            chainName = "WalletConnect",
            chainId = null,
            origin = null,
            from = null,
            to = null,
            amount = null,
            fields = listOf(
                DappField("版本", "WalletConnect v2"),
                DappField("会话主题", topic, mono = true),
                DappField("中继", relay ?: "默认", mono = true)
            ),
            risks = emptyList(),
            signable = false,
            raw = raw
        )
    }

    private fun decodeJsonRpc(
        request: JsonObject,
        origin: String?,
        chainHint: String?,
        raw: String
    ): DappRequest {
        val method = request.text("method") ?: throw DappDecodeException("缺少 method")
        val params = request.paramArray()
        return when (method) {
            "eth_sendTransaction", "eth_signTransaction" -> {
                val tx = params.firstObject()
                    ?: throw DappDecodeException("交易参数缺失")
                decodeEvmTransaction(tx, method, chainHint, origin, raw)
            }
            "personal_sign", "eth_sign" -> decodePersonalSign(method, params, chainHint, origin, raw)
            "eth_signTypedData", "eth_signTypedData_v3", "eth_signTypedData_v4" ->
                decodeTypedData(params, chainHint, origin, raw)
            "tron_signTransaction", "tron_sendTransaction", "tron_sign" ->
                decodeTron(request, method, chainHint, origin, raw)
            "tron_signMessage" -> decodeTronMessage(request, method, chainHint, origin, raw)
            "solana_signTransaction", "cosmos_signTransaction",
            "xrp_signTransaction", "ton_signTransaction", "utxo_signTransaction" ->
                decodeNativeTransfer(method, params, origin, raw)
            else -> unknown(method, origin, chainHint, raw)
        }
    }

    // ---- EVM ----

    private fun decodeEvmTransaction(
        tx: JsonObject,
        rawMethod: String,
        chainHint: String?,
        origin: String?,
        raw: String
    ): DappRequest {
        val chainId = EvmChains.chainId(tx.text("chainId") ?: chainHint)
        val from = tx.text("from")
        val to = tx.text("to")?.takeIf { it.isNotBlank() && it != "0x" }
        val value = Eip155.parseQuantity(tx.text("value")) ?: BigInteger.ZERO
        val dataText = tx.text("data") ?: tx.text("input") ?: "0x"
        val data = runCatching { Eip155.hexToBytes(dataText) }.getOrNull()
        val risks = mutableListOf<DappRisk>()
        val fields = mutableListOf<DappField>()

        fields += DappField("网络", EvmChains.name(chainId))
        from?.let { fields += DappField("发送方", it, mono = true) }
        if (to == null) {
            fields += DappField("接收方", "空（部署合约）")
            risks += DappRisk.CONTRACT_CREATION
        } else {
            fields += DappField("接收方", to, mono = true)
        }
        if (value > BigInteger.ZERO) {
            fields += DappField("原生币金额", Eip155.formatNative(value, symbolOf(chainId)))
            if (value > EIP155_STANDARD_ETH) risks += DappRisk.HIGH_VALUE
        }
        tx.text("nonce")?.let { fields += DappField("Nonce", Eip155.parseQuantity(it).toString()) }
        tx.text("gas")?.let { fields += DappField("Gas 上限", Eip155.parseQuantity(it).toString()) }
        (tx.text("maxFeePerGas") ?: tx.text("gasPrice"))?.let {
            Eip155.parseQuantity(it)?.let { fee ->
                fields += DappField("单 Gas 费用", Eip155.formatNative(fee, symbolOf(chainId)))
            }
        }

        var recognition = DappRecognition.KNOWN
        if (data == null) {
            risks += DappRisk.MALFORMED_PAYLOAD
        } else if (data.isNotEmpty()) {
            if (!decodeCall(data, to, fields, risks)) {
                recognition = DappRecognition.UNKNOWN
            }
        }

        if (EvmChains.isTestnet(chainId)) risks += DappRisk.TESTNET

        val canDecode = risks.none { it.blocking }
        return DappRequest(
            protocol = DappProtocol.WALLETCONNECT,
            method = if (rawMethod == "eth_signTransaction") {
                DappMethod.SIGN_TRANSACTION
            } else {
                DappMethod.SEND_TRANSACTION
            },
            rawMethod = rawMethod,
            chainName = EvmChains.name(chainId),
            chainId = chainId,
            origin = origin,
            from = from,
            to = to,
            amount = if (value > BigInteger.ZERO) {
                Eip155.formatNative(value, symbolOf(chainId))
            } else {
                null
            },
            fields = fields,
            risks = risks.distinct(),
            signable = canDecode,
            raw = raw,
            recognition = recognition,
            rawData = dataText
        )
    }

    /** 返回是否完整识别调用；未知选择器只标记风险，由界面展示原始数据并要求确认。 */
    private fun decodeCall(
        data: ByteArray,
        token: String?,
        fields: MutableList<DappField>,
        risks: MutableList<DappRisk>
    ): Boolean {
        return when (val call = EvmCall.decode(data)) {
            is EvmCall.Transfer -> {
                fields += DappField("操作", "代币转账")
                token?.let { fields += DappField("代币合约", it, mono = true) }
                fields += DappField("收款地址", call.recipient, mono = true)
                fields += DappField("数量", call.amount.toString())
                true
            }
            is EvmCall.Approve -> {
                fields += DappField(
                    "操作",
                    if (call.selector == "0x39509351") "增加代币授权" else "代币授权"
                )
                token?.let { fields += DappField("代币合约", it, mono = true) }
                fields += DappField("授权地址", call.spender, mono = true)
                fields += DappField("授权额度", call.amount.toString())
                if (Eip155.isInfiniteAmount(call.amount)) risks += DappRisk.UNLIMITED_APPROVAL
                true
            }
            is EvmCall.TransferFrom -> {
                fields += DappField("操作", "代币划转")
                token?.let { fields += DappField("代币合约", it, mono = true) }
                fields += DappField("付款地址", call.from, mono = true)
                fields += DappField("收款地址", call.recipient, mono = true)
                fields += DappField("数量", call.amount.toString())
                true
            }
            is EvmCall.SetApprovalForAll -> {
                fields += DappField("操作", "NFT 全部授权")
                token?.let { fields += DappField("NFT 合约", it, mono = true) }
                fields += DappField("操作方", call.operator, mono = true)
                fields += DappField("状态", if (call.approved) "开启" else "关闭")
                if (call.approved) risks += DappRisk.APPROVAL_FOR_ALL
                true
            }
            is EvmCall.NftTransfer -> {
                fields += DappField("操作", "NFT 转账")
                token?.let { fields += DappField("NFT 合约", it, mono = true) }
                fields += DappField("付款地址", call.from, mono = true)
                fields += DappField("收款地址", call.recipient, mono = true)
                fields += DappField("Token ID", call.tokenId.toString())
                true
            }
            is EvmCall.Erc1155Transfer -> {
                fields += DappField("操作", "ERC-1155 转账")
                token?.let { fields += DappField("代币合约", it, mono = true) }
                fields += DappField("付款地址", call.from, mono = true)
                fields += DappField("收款地址", call.recipient, mono = true)
                fields += DappField("Token ID", call.tokenId.toString())
                fields += DappField("数量", call.amount.toString())
                true
            }
            is EvmCall.Delegate -> {
                fields += DappField("操作", "委托治理投票权")
                fields += DappField("受托地址", call.delegatee, mono = true)
                true
            }
            is EvmCall.GovernorVote -> {
                fields += DappField("操作", "治理提案投票")
                fields += DappField("提案编号", call.proposalId.toString())
                fields += DappField(
                    "选项",
                    when (call.support) {
                        0 -> "反对"
                        1 -> "赞成"
                        2 -> "弃权"
                        3 -> "反对并否决"
                        else -> "未知 ${call.support}"
                    }
                )
                true
            }
            is EvmCall.Eth2Deposit -> {
                fields += DappField("操作", "信标链质押存款")
                fields += DappField("存款金额", Eip155.formatNative(call.valueWei, "ETH"))
                if (call.validatorKeyHex.isNotEmpty()) {
                    fields += DappField("验证者公钥", call.validatorKeyHex, mono = true)
                }
                if (call.valueWei >= BigInteger("32000000000000000000")) {
                    fields += DappField("提示", "满额 32 ETH 才能激活验证者")
                }
                true
            }
            is EvmCall.SafeExec -> {
                fields += DappField("操作", "Safe 多签执行")
                fields += DappField("目标合约", call.to, mono = true)
                if (call.valueWei > BigInteger.ZERO) {
                    fields += DappField("附带金额", Eip155.formatNative(call.valueWei, "ETH"))
                }
                fields += DappField("调用数据长度", "${call.dataBytes} 字节")
                if (call.delegateCall) {
                    fields += DappField("执行方式", "delegatecall（高危，借用目标合约上下文执行）")
                    risks += DappRisk.APPROVAL_FOR_ALL
                }
                true
            }
            is EvmCall.HandleOps -> {
                fields += DappField("操作", "ERC-4337 批量执行")
                fields += DappField("操作条目", call.entries.toString())
                fields += DappField("手续费接收方", call.beneficiary, mono = true)
                true
            }
            is EvmCall.Permit2Permit -> {
                fields += DappField("操作", "Permit2 批量授权")
                fields += DappField("数据长度", "${call.dataBytes} 字节")
                fields += DappField("风险", "授权结构与额度需完整核对原始数据")
                risks += DappRisk.APPROVAL_FOR_ALL
                false
            }
            is EvmCall.Unknown -> {
                fields += DappField("调用数据", call.selector.ifEmpty { "无" }, mono = true)
                fields += DappField("数据长度", "${data.size} 字节")
                risks += DappRisk.UNDECODED_CALL
                false
            }
        }
    }

    private fun decodePersonalSign(
        rawMethod: String,
        params: JsonArray,
        chainHint: String?,
        origin: String?,
        raw: String
    ): DappRequest {
        val parsed = PersonalSignParams.parse(rawMethod, params)
        val address = parsed.address
        val bytes = parsed.bytes
        val text = decodeText(bytes)
        val chainId = EvmChains.chainId(chainHint)
        val risks = mutableListOf<DappRisk>()
        if (rawMethod == "eth_sign") risks += DappRisk.BLIND_SIGNING

        return DappRequest(
            protocol = DappProtocol.WALLETCONNECT,
            method = DappMethod.PERSONAL_SIGN,
            rawMethod = rawMethod,
            chainName = EvmChains.name(chainId),
            chainId = chainId,
            origin = origin,
            from = address,
            to = null,
            amount = null,
            fields = listOfNotNull(
                address?.let { DappField("签名地址", it, mono = true) },
                DappField(
                    if (text != null) "消息内容" else "消息十六进制",
                    text ?: ("0x" + Eip155.bytesToHex(bytes)),
                    mono = text == null
                ),
                DappField("字节数", "${bytes.size}")
            ),
            risks = risks,
            signable = rawMethod != "eth_sign",
            raw = raw
        )
    }

    private fun decodeTypedData(
        params: JsonArray,
        chainHint: String?,
        origin: String?,
        raw: String
    ): DappRequest {
        val address = params.mapNotNull { it.asStringOrNull() }.firstOrNull {
            ADDRESS.matches(it)
        }
        val typed = params.mapNotNull { element ->
            when {
                element.isJsonObject -> element.asJsonObject
                element.asStringOrNull()?.trim()?.startsWith("{") == true ->
                    runCatching {
                        JsonParser.parseString(element.asJsonPrimitive.asString).asJsonObject
                    }.getOrNull()
                else -> null
            }
        }.firstOrNull() ?: throw DappDecodeException("结构化签名数据缺失")

        val domain = typed.obj("domain")
        val message = typed.obj("message")
        val primaryType = typed.text("primaryType")
        val types = typed.obj("types")
        val risks = mutableListOf<DappRisk>()
        if (types == null || message == null || primaryType == null) {
            risks += DappRisk.BLIND_SIGNING
        }
        val chainId = EvmChains.chainId(domain?.text("chainId") ?: chainHint)
        val fields = mutableListOf<DappField>()
        address?.let { fields += DappField("签名地址", it, mono = true) }
        domain?.text("name")?.let { fields += DappField("域名", it) }
        domain?.text("version")?.let { fields += DappField("版本", it) }
        chainId?.let { fields += DappField("链 ID", it) }
        domain?.text("verifyingContract")?.let {
            fields += DappField("验证合约", it, mono = true)
        }
        primaryType?.let { fields += DappField("主类型", it) }

        message?.entrySet()?.take(30)?.forEach { (key, value) ->
            fields += DappField(key, render(value), mono = value.isJsonObject || value.isJsonArray)
        }
        val hidden = (message?.size() ?: 0) - 30
        if (hidden > 0) fields += DappField("其余字段", "$hidden 项")

        return DappRequest(
            protocol = DappProtocol.WALLETCONNECT,
            method = DappMethod.SIGN_TYPED_DATA,
            rawMethod = "eth_signTypedData_v4",
            chainName = EvmChains.name(chainId),
            chainId = chainId,
            origin = origin,
            from = address,
            to = domain?.text("verifyingContract"),
            amount = null,
            fields = fields,
            risks = risks,
            signable = risks.none { it.blocking },
            raw = raw
        )
    }

    // ---- TON Connect ----

    private fun decodeTon(root: JsonObject, origin: String?, raw: String): DappRequest {
        if (root.text("event") == "connect") {
            val items = root.obj("payload")?.get("items")
            val names = buildList {
                if (items is JsonArray) {
                    items.forEach { item ->
                        item.asJsonObjectOrNull()?.text("name")?.let { add(it) }
                    }
                }
            }
            return DappRequest(
                protocol = DappProtocol.TON_CONNECT,
                method = DappMethod.CONNECT,
                rawMethod = "connect",
                chainName = "TON",
                chainId = "ton:mainnet",
                origin = origin,
                from = null,
                to = null,
                amount = null,
                fields = buildList {
                    add(DappField("协议", "TON Connect"))
                    add(DappField("请求权限", names.joinToString("、").ifBlank { "连接" }))
                },
                risks = emptyList(),
                signable = false,
                raw = raw
            )
        }

        val messages = root.array("messages")
            ?: throw DappDecodeException("TON 交易消息缺失")
        if (messages.size() == 0) throw DappDecodeException("TON 交易消息为空")
        val network = root.text("network")
        val testnet = network in setOf("-3", "3", "testnet")
        val risks = mutableListOf<DappRisk>()
        if (testnet) risks += DappRisk.TESTNET
        val fields = mutableListOf<DappField>()
        fields += DappField("网络", if (testnet) "TON 测试网" else "TON 主网")
        root.text("from")?.let { fields += DappField("发送方", it, mono = true) }
        root.text("validUntil")?.let { fields += DappField("有效期至", it) }
        var total = BigInteger.ZERO

        messages.forEachIndexed { index, element ->
            val message = element.asJsonObjectOrNull()
                ?: throw DappDecodeException("TON 消息格式非法")
            val address = message.text("address")
                ?: throw DappDecodeException("TON 接收地址缺失")
            val amount = Eip155.parseQuantity(message.text("amount"))
                ?: throw DappDecodeException("TON 金额非法")
            total += amount
            fields += DappField("消息 ${index + 1} 接收方", address, mono = true)
            fields += DappField("消息 ${index + 1} 数量", formatTon(amount))
            if (!message.text("payload").isNullOrBlank() || !message.text("stateInit").isNullOrBlank()) {
                fields += DappField("消息 ${index + 1} 附带数据", "已附带，需冷端解码")
                risks += DappRisk.PAYLOAD_PRESENT
            }
        }

        fields += DappField("签名支持", "TON Connect 尚未接入，仅展示")
        return DappRequest(
            protocol = DappProtocol.TON_CONNECT,
            method = DappMethod.SEND_TRANSACTION,
            rawMethod = "sendTransaction",
            chainName = if (testnet) "TON Testnet" else "TON",
            chainId = if (testnet) "ton:testnet" else "ton:mainnet",
            origin = origin,
            from = root.text("from"),
            to = messages[0].asJsonObjectOrNull()?.text("address"),
            amount = formatTon(total),
            fields = fields,
            risks = risks.distinct(),
            signable = false,
            raw = raw,
            recognition = DappRecognition.UNKNOWN
        )
    }

    // ---- TRON ----

    private fun decodeTron(
        root: JsonObject,
        rawMethod: String?,
        chainHint: String?,
        origin: String?,
        raw: String
    ): DappRequest {
        val tx = TronRequestShape.transaction(root)
            ?: throw DappDecodeException("TRON 交易数据缺失")
        val rawData = tx.obj("raw_data")
            ?: throw DappDecodeException("TRON 交易数据缺失")
        val contract = rawData.array("contract")?.firstOrNull()?.asJsonObjectOrNull()
            ?: throw DappDecodeException("TRON 合约调用缺失")
        val type = contract.text("type") ?: "Unknown"
        val value = contract.obj("parameter")?.obj("value") ?: JsonObject()
        val testnet = chainHint?.contains("test", ignoreCase = true) == true
        val risks = mutableListOf<DappRisk>()
        if (testnet) risks += DappRisk.TESTNET
        val fields = mutableListOf<DappField>()
        fields += DappField("网络", if (testnet) "TRON 测试网" else "TRON 主网")
        fields += DappField("合约类型", type)
        value.text("owner_address")?.let { fields += DappField("调用方", it, mono = true) }
        var to: String? = null
        var amount: String? = null
        var recognition = DappRecognition.KNOWN

        when (type) {
            "TransferContract" -> {
                to = value.text("to_address")
                val sun = Eip155.parseQuantity(value.text("amount")) ?: BigInteger.ZERO
                amount = formatTron(sun)
                fields += DappField("接收方", to.orEmpty(), mono = true)
                fields += DappField("金额", amount)
            }
            "TriggerSmartContract" -> {
                val contractAddress = value.text("contract_address")
                to = contractAddress
                fields += DappField("合约地址", contractAddress.orEmpty(), mono = true)
                val dataText = value.text("data")
                val data = dataText?.let { runCatching { Eip155.hexToBytes(it) }.getOrNull() }
                if (data == null || data.isEmpty()) {
                    risks += DappRisk.UNDECODED_CALL
                    recognition = DappRecognition.UNKNOWN
                } else if (!decodeCall(data, contractAddress, fields, risks)) {
                    recognition = DappRecognition.UNKNOWN
                }
            }
            "FreezeBalanceV2Contract" -> {
                to = null
                val sun = Eip155.parseQuantity(value.text("frozen_balance")) ?: BigInteger.ZERO
                amount = formatTron(sun)
                fields += DappField("操作", "质押 TRX 获取资源")
                fields += DappField("质押金额", amount)
                fields += DappField("资源类型", value.text("resource") ?: "BANDWIDTH")
                fields += DappField("锁定", "解除质押后需等待约 14 天可提取")
                fields += DappField("本金去向", "锁定在本账户，不转移给他人")
            }
            "UnfreezeBalanceV2Contract" -> {
                to = null
                val sun = Eip155.parseQuantity(value.text("unfreeze_balance")) ?: BigInteger.ZERO
                amount = formatTron(sun)
                fields += DappField("操作", "申请解除质押")
                fields += DappField("解除金额", amount)
                fields += DappField("资源类型", value.text("resource") ?: "BANDWIDTH")
                fields += DappField("提取等待", "约 14 天后需再发起提取交易")
            }
            "WithdrawExpireUnfreezeContract" -> {
                to = null
                fields += DappField("操作", "提取已到期的解质本金")
            }
            "CancelAllUnfreezeV2Contract" -> {
                to = null
                fields += DappField("操作", "取消全部未到期的解质申请")
                fields += DappField("影响", "解除质押进度重新计时")
            }
            "DelegateResourceContract" -> {
                to = value.text("receiver_address")
                val sun = Eip155.parseQuantity(value.text("balance")) ?: BigInteger.ZERO
                amount = formatTron(sun)
                fields += DappField("操作", "向其他账户代理资源")
                fields += DappField("接收方", to.orEmpty(), mono = true)
                fields += DappField("代理金额", amount)
                fields += DappField("资源类型", value.text("resource") ?: "BANDWIDTH")
                val lockPeriod = value.text("lock_period")?.toLongOrNull() ?: 0L
                if (value.text("lock")?.toBooleanStrictOrNull() == true || lockPeriod > 0) {
                    fields += DappField("锁定期", "$lockPeriod 个区块后可收回")
                    risks += DappRisk.UNDECODED_CALL
                    recognition = DappRecognition.UNKNOWN
                }
            }
            "UnDelegateResourceContract" -> {
                to = value.text("receiver_address")
                val sun = Eip155.parseQuantity(value.text("balance")) ?: BigInteger.ZERO
                amount = formatTron(sun)
                fields += DappField("操作", "收回已代理的资源")
                fields += DappField("接收方", to.orEmpty(), mono = true)
                fields += DappField("收回金额", amount)
                fields += DappField("资源类型", value.text("resource") ?: "BANDWIDTH")
            }
            "VoteWitnessContract" -> {
                to = null
                fields += DappField("操作", "为超级代表投票")
                val votes = value.get("votes") as? JsonArray
                if (votes == null || votes.size() == 0) {
                    risks += DappRisk.UNDECODED_CALL
                    recognition = DappRecognition.UNKNOWN
                } else {
                    var total = BigInteger.ZERO
                    votes.forEachIndexed { index, element ->
                        val vote = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEachIndexed
                        val address = vote.text("vote_address").orEmpty()
                        val count = Eip155.parseQuantity(vote.text("vote_count")) ?: BigInteger.ZERO
                        total += count
                        fields += DappField("代表 ${index + 1}", address, mono = true)
                        fields += DappField("票数 ${index + 1}", count.toString())
                    }
                    fields += DappField("总票数", total.toString())
                }
            }
            "AccountPermissionUpdateContract" -> {
                to = null
                fields += DappField("操作", "账户权限变更（最高危）")
                val ownerPermission = value.get("owner")?.asJsonObjectOrNull()
                if (ownerPermission == null) {
                    risks += DappRisk.MALFORMED_PAYLOAD
                } else {
                    fields += permissionFields("Owner 权限", ownerPermission)
                }
                value.get("witness")?.asJsonObjectOrNull()?.let {
                    if (it.entrySet().isNotEmpty()) fields += permissionFields("Witness 权限", it)
                }
                val actives = value.get("actives")?.asJsonArray
                if (actives == null || actives.size() == 0) {
                    fields += DappField("Active 权限", "无，账户将只剩 Owner 权限")
                } else {
                    actives.forEachIndexed { index, element ->
                        element.asJsonObjectOrNull()?.let {
                            fields += permissionFields("Active 权限 ${index + 1}", it)
                        }
                    }
                }
                risks += DappRisk.PERMISSION_CHANGE
                recognition = DappRecognition.UNKNOWN
            }
            else -> {
                risks += DappRisk.UNDECODED_CALL
                recognition = DappRecognition.UNKNOWN
            }
        }

        tx.text("txID")?.let { fields += DappField("交易 ID", it, mono = true) }
        rawData.text("fee_limit")?.let {
            fields += DappField("手续费上限", formatTron(Eip155.parseQuantity(it) ?: BigInteger.ZERO))
        }
        rawData.text("expiration")?.let { fields += DappField("过期时间", it) }

        // 展示白名单与签名层 TronRawTransaction 保持一致；
        // 权限变更需完整核对并显式确认风险后签名。
        val signableType = TronRawTransaction.SUPPORTED_TYPE_NAMES.contains(type)
        return DappRequest(
            protocol = DappProtocol.TRONLINK,
            method = if (type == "TransferContract" || type == "TriggerSmartContract") {
                DappMethod.SEND_TRANSACTION
            } else {
                DappMethod.SIGN_TRANSACTION
            },
            rawMethod = rawMethod ?: "tron_signTransaction",
            chainName = if (testnet) "TRON Testnet" else "TRON",
            chainId = if (testnet) "tron:testnet" else "tron:mainnet",
            origin = origin,
            from = value.text("owner_address"),
            to = to,
            amount = amount,
            fields = fields,
            risks = risks.distinct(),
            // 白名单类型经核对后可签名；权限变更额外要求确认风险。
            signable = signableType,
            raw = raw,
            recognition = recognition,
            rawData = tx.text("raw_data_hex") ?: root.text("raw_data_hex")
        )
    }

    private fun decodeTronMessage(
        root: JsonObject,
        rawMethod: String?,
        chainHint: String?,
        origin: String?,
        raw: String
    ): DappRequest {
        val request = root.obj("request") ?: root
        val params = request.get("params")
        val param = when {
            params == null -> request
            params.isJsonArray -> params.asJsonArray.firstObject() ?: request
            params.isJsonObject -> params.asJsonObject
            else -> request
        }
        val address = param.text("address") ?: root.text("address")
        val message = param.text("message") ?: root.text("message")
            ?: throw DappDecodeException("TRON 消息缺失")
        val testnet = chainHint?.contains("test", ignoreCase = true) == true
        val fields = buildList {
            add(DappField("网络", if (testnet) "TRON 测试网" else "TRON 主网"))
            address?.let { add(DappField("签名账户", it, mono = true)) }
            add(DappField("消息", message))
        }
        return DappRequest(
            protocol = DappProtocol.TRONLINK,
            method = DappMethod.PERSONAL_SIGN,
            rawMethod = rawMethod ?: "tron_signMessage",
            chainName = if (testnet) "TRON Testnet" else "TRON",
            chainId = if (testnet) "tron:testnet" else "tron:mainnet",
            origin = origin,
            from = address,
            to = null,
            amount = null,
            fields = fields,
            risks = if (testnet) listOf(DappRisk.TESTNET) else emptyList(),
            signable = address != null,
            raw = raw,
            recognition = DappRecognition.KNOWN,
            rawData = message
        )
    }

    /** 权限结构展示字段：名称、ID、阈值、操作位图、密钥与权重。 */
    private fun permissionFields(label: String, permission: JsonObject): List<DappField> {
        val fields = mutableListOf<DappField>()
        fields += DappField("$label 名称", permission.text("permission_name").orEmpty())
        permission.text("id")?.let { fields += DappField("$label ID", it) }
        permission.text("parent_id")?.let { fields += DappField("$label 父权限", it) }
        val threshold = Eip155.parseQuantity(permission.text("threshold"))
        fields += DappField("$label 阈值", threshold?.toString() ?: "未知")
        val operations = permission.text("operations").orEmpty()
        if (TronPermission.isAllOperations(operations)) {
            fields += DappField("$label 操作", "全部")
        } else {
            val allowed = TronPermission.allowedOperationCount(operations)
            fields += DappField("$label 操作", "允许 $allowed 类合约")
            val names = TronPermission.operationLabels(operations)
            if (names.isNotEmpty()) {
                fields += DappField("$label 允许操作", names.joinToString("、"))
            }
            fields += DappField("$label 操作位图", operations, mono = true)
            if (TronPermission.hasOperation(
                    operations,
                    TronPermission.PERMISSION_UPDATE_CONTRACT_TYPE
                )
            ) {
                fields += DappField("$label 高危", "包含权限变更操作")
            }
        }
        val keys = permission.get("keys") as? JsonArray
        keys?.forEachIndexed { index, element ->
            val key = element.asJsonObjectOrNull() ?: return@forEachIndexed
            fields += DappField(
                "$label 密钥 ${index + 1}",
                "${key.text("address").orEmpty()} · 权重 ${key.text("weight").orEmpty()}",
                mono = true
            )
        }
        return fields
    }

    // ---- Solana / Cosmos / XRP / TON ----

    private fun decodeNativeTransfer(
        method: String,
        params: JsonArray,
        origin: String?,
        raw: String
    ): DappRequest {
        val rebuilt = JsonObject().apply {
            addProperty("method", method)
            add("params", params)
        }
        val payload = DappSignPayload.parse(rebuilt.toString())
        val fields = mutableListOf<DappField>()
        val risks = mutableListOf<DappRisk>()
        var chainName: String
        var chainId: String
        var from: String?
        var to: String?
        var amount: String?
        when (payload) {
            is DappSignPayload.SolanaTransfer -> {
                val review = payload.review
                chainName = "Solana"
                chainId = "solana:mainnet"
                from = review.feePayer
                to = when (review.kind) {
                    "system_transfer" -> review.to
                    "stake_delegate" -> review.validator
                    "stake_withdraw" -> review.withdrawTo
                    else -> review.destination.ifEmpty { review.stakeAccount }
                }
                fields += DappField("网络", "Solana 主网")
                fields += DappField("发送方", review.feePayer, mono = true)
                fields += DappField("区块哈希", review.recentBlockhash, mono = true)
                fields += DappField("手续费", "${formatUnits(review.feeLamports, 9)} SOL")
                when (review.kind) {
                    "system_transfer" -> {
                        amount = "${formatUnits(review.lamports, 9)} SOL"
                        fields += DappField("接收方", review.to, mono = true)
                        fields += DappField("金额", amount)
                        fields += DappField("指令", "System Program 原生转账")
                        if (review.lamports > 1_000_000_000L) risks += DappRisk.HIGH_VALUE
                    }
                    "spl_transfer" -> {
                        amount = "${review.tokenAmount}（最小单位）"
                        fields += DappField("操作", "SPL 代币转账")
                        fields += DappField("来源代币账户", review.source, mono = true)
                        fields += DappField("目标代币账户", review.destination, mono = true)
                        fields += DappField("数量", amount)
                    }
                    "spl_transfer_checked" -> {
                        amount = formatUnits(review.tokenAmount, review.decimals)
                        fields += DappField("操作", "SPL 代币转账（校验精度）")
                        fields += DappField("代币 Mint", review.mint, mono = true)
                        fields += DappField("来源代币账户", review.source, mono = true)
                        fields += DappField("目标代币账户", review.destination, mono = true)
                        fields += DappField("数量", amount)
                    }
                    "ata_create" -> {
                        amount = null
                        fields += DappField("操作", "创建关联代币账户（幂等）")
                    }
                    "stake_delegate" -> {
                        amount = null
                        fields += DappField("操作", "质押委托")
                        fields += DappField("质押账户", review.stakeAccount, mono = true)
                        fields += DappField("验证人投票账户", review.validator, mono = true)
                        fields += DappField("解绑", "停用后需等待一个 epoch 方可提取")
                    }
                    "stake_deactivate" -> {
                        amount = null
                        fields += DappField("操作", "停用质押")
                        fields += DappField("质押账户", review.stakeAccount, mono = true)
                        fields += DappField("等待期", "停用后需等待一个 epoch 方可提取")
                    }
                    "stake_withdraw" -> {
                        amount = "${formatUnits(review.lamports, 9)} SOL"
                        fields += DappField("操作", "提取质押本金")
                        fields += DappField("质押账户", review.stakeAccount, mono = true)
                        fields += DappField("提款目标", review.withdrawTo, mono = true)
                        fields += DappField("金额", amount)
                    }
                    "stake_create" -> {
                        amount = "${formatUnits(review.lamports, 9)} SOL"
                        fields += DappField("操作", "创建并初始化质押账户")
                        fields += DappField("质押账户", review.stakeAccount, mono = true)
                        fields += DappField("租金", amount)
                        fields += DappField("下一步", "创建后需另行发起委托交易")
                    }
                    else -> amount = null
                }
            }
            is DappSignPayload.CosmosBankSend -> {
                val review = payload.review
                chainName = "Cosmos"
                chainId = "cosmos:${review.chainId}"
                from = review.from
                to = review.to
                when (review.messageKind) {
                    "delegate" -> {
                        amount = "${review.amount} ${review.denom}"
                        to = review.validator
                        fields += DappField("操作", "质押委托")
                        fields += DappField("验证人", review.validator, mono = true)
                        fields += DappField("金额", amount)
                        fields += DappField("解绑", "解除委托后约 21 天方可提取")
                    }
                    "undelegate" -> {
                        amount = "${review.amount} ${review.denom}"
                        to = review.validator
                        fields += DappField("操作", "解除质押委托")
                        fields += DappField("验证人", review.validator, mono = true)
                        fields += DappField("金额", amount)
                        fields += DappField("等待期", "约 21 天后需另发交易提取本金")
                    }
                    "redelegate" -> {
                        amount = "${review.amount} ${review.denom}"
                        to = review.validator
                        fields += DappField("操作", "转委托")
                        fields += DappField("源验证人", review.srcValidator, mono = true)
                        fields += DappField("目标验证人", review.validator, mono = true)
                        fields += DappField("金额", amount)
                    }
                    "withdraw_reward" -> {
                        amount = null
                        to = review.validator
                        fields += DappField("操作", "领取委托奖励")
                        fields += DappField("验证人", review.validator, mono = true)
                        fields += DappField("金额", "以实际结算为准")
                    }
                    "vote" -> {
                        amount = null
                        fields += DappField("操作", "治理投票")
                        fields += DappField("提案编号", review.proposalId.toString())
                        fields += DappField("投票选项", review.voteOption)
                    }
                    "deposit" -> {
                        amount = "${review.amount} ${review.denom}"
                        fields += DappField("操作", "治理提案押金")
                        fields += DappField("提案编号", review.proposalId.toString())
                        fields += DappField("金额", amount)
                    }
                    "ibc_transfer" -> {
                        amount = "${review.amount} ${review.denom}"
                        to = review.to
                        fields += DappField("操作", "IBC 跨链转账")
                        fields += DappField("接收方", review.to, mono = true)
                        fields += DappField("金额", amount)
                        fields += DappField("端口 / 通道", "${review.sourcePort} / ${review.sourceChannel}")
                        fields += DappField("超时时间戳", review.timeoutTimestamp.toString())
                    }
                    else -> {
                        amount = "${review.amount} ${review.denom}"
                        fields += DappField("接收方", review.to, mono = true)
                        fields += DappField("金额", amount)
                    }
                }
                fields += DappField("发送方", review.from, mono = true)
                fields += DappField("手续费", "${review.feeAmount} ${review.feeDenom}")
                fields += DappField("Gas 上限", review.gasLimit.toString())
                fields += DappField("Sequence", review.sequence.toString())
                fields += DappField("账户编号", review.accountNumber.toString())
                if (review.memo.isNotBlank()) fields += DappField("Memo", review.memo)
                if (review.timeoutHeight > 0) {
                    fields += DappField("超时高度", review.timeoutHeight.toString())
                }
                if ((review.amount.toLongOrNull() ?: 0L) > 1_000_000L) {
                    risks += DappRisk.HIGH_VALUE
                }
            }
            is DappSignPayload.XrpPaymentRequest -> {
                val review = payload.review
                chainName = "XRP Ledger"
                chainId = "xrpl:mainnet"
                from = review.account
                to = review.destination
                amount = "${formatUnits(review.amountDrops, 6)} XRP"
                fields += DappField("网络", "XRP Ledger 主网")
                fields += DappField("发送方", review.account, mono = true)
                fields += DappField("接收方", review.destination, mono = true)
                fields += DappField("金额", amount)
                fields += DappField("手续费", "${review.feeDrops} drops")
                fields += DappField("Sequence", review.sequence.toString())
                fields += DappField("LastLedgerSequence", review.lastLedgerSequence.toString())
                review.destinationTag?.let { fields += DappField("目的标签", it.toString()) }
                if (review.amountDrops > 1_000_000L) risks += DappRisk.HIGH_VALUE
            }
            is DappSignPayload.XrpPaymentRequest -> {
                val review = payload.review
                chainName = "XRP Ledger"
                chainId = "xrpl:mainnet"
                from = review.account
                to = review.destination
                amount = "${formatUnits(review.amountDrops, 6)} XRP"
                fields += DappField("网络", "XRP Ledger 主网")
                fields += DappField("发送方", review.account, mono = true)
                fields += DappField("接收方", review.destination, mono = true)
                fields += DappField("金额", amount)
                fields += DappField("手续费", "${review.feeDrops} drops")
                fields += DappField("Sequence", review.sequence.toString())
                fields += DappField("LastLedgerSequence", review.lastLedgerSequence.toString())
                review.destinationTag?.let { fields += DappField("目的标签", it.toString()) }
                if (review.amountDrops > 1_000_000L) risks += DappRisk.HIGH_VALUE
            }
            is DappSignPayload.XrpTxRequestPayload -> {
                val review = payload.review
                chainName = "XRP Ledger"
                chainId = "xrpl:mainnet"
                from = review.account
                to = review.destination
                fields += DappField("网络", "XRP Ledger 主网")
                fields += DappField("发送方", review.account, mono = true)
                when (review.type) {
                    "TrustSet" -> {
                        to = null
                        amount = review.limitValue
                        fields += DappField("操作", "设置信任线")
                        fields += DappField("币种", review.limitCurrency.orEmpty())
                        fields += DappField("发行方", review.limitIssuer.orEmpty(), mono = true)
                        fields += DappField("信任上限", review.limitValue.orEmpty())
                        fields += DappField(
                            "风险",
                            "信任线允许发行方在该额度内直接划转你的资产"
                        )
                        (review.limitValue?.toDoubleOrNull() ?: 0.0).let {
                            if (it > 100_000) risks += DappRisk.HIGH_VALUE
                        }
                    }
                    "NFTokenAcceptOffer" -> {
                        to = null
                        amount = null
                        fields += DappField(
                            "操作",
                            if (review.sellOffer) "接受 NFT 出售报价" else "接受 NFT 购买报价"
                        )
                        fields += DappField("报价哈希", review.offerIndex.orEmpty(), mono = true)
                    }
                    "EscrowCreate" -> {
                        amount = "${formatUnits(review.amountDrops ?: 0L, 6)} XRP"
                        to = review.destination
                        fields += DappField("操作", "创建托管")
                        fields += DappField("接收方", review.destination.orEmpty(), mono = true)
                        fields += DappField("金额", amount)
                        fields += DappField("解锁时间", review.finishAfter?.toString() ?: "未设置")
                    }
                    "EscrowFinish" -> {
                        to = null
                        amount = null
                        fields += DappField("操作", "执行托管")
                        fields += DappField("托管所有者", review.escrowOwner.orEmpty(), mono = true)
                        fields += DappField("托管序号", review.escrowSequence?.toString().orEmpty())
                    }
                    "EscrowCancel" -> {
                        to = null
                        amount = null
                        fields += DappField("操作", "取消托管")
                        fields += DappField("托管所有者", review.escrowOwner.orEmpty(), mono = true)
                        fields += DappField("托管序号", review.escrowSequence?.toString().orEmpty())
                    }
                    else -> {
                        to = null
                        amount = null
                        fields += DappField("交易类型", review.type)
                    }
                }
                fields += DappField("手续费", "${formatUnits(review.feeDrops, 6)} XRP")
                fields += DappField("Sequence", review.sequence.toString())
                if (review.lastLedgerSequence > 0) {
                    fields += DappField("最后账本", review.lastLedgerSequence.toString())
                }
            }
            is DappSignPayload.TonTransferRequest -> {
                val transfer = payload.transfer
                chainName = "TON"
                chainId = "ton:mainnet"
                from = payload.from
                to = transfer.destination
                amount = "${formatUnits(transfer.amountNano, 9)} TON"
                fields += DappField("网络", "TON 主网")
                fields += DappField("发送方", payload.from, mono = true)
                fields += DappField("接收方", transfer.destination, mono = true)
                fields += DappField("金额", amount)
                fields += DappField("seqno", transfer.seqno.toString())
                fields += DappField(
                    "有效期",
                    if (transfer.seqno == 0L) "首次部署（全 1）" else transfer.validUntil.toString()
                )
                fields += DappField(
                    "钱包状态",
                    if (transfer.includeStateInit) "未激活，附带 StateInit" else "已激活"
                )
                if (transfer.amountNano > 1_000_000_000L) risks += DappRisk.HIGH_VALUE
            }
            is DappSignPayload.TonJettonTransferRequest -> {
                val jetton = payload.jetton
                chainName = "TON"
                chainId = "ton:mainnet"
                from = payload.from
                to = jetton.destination
                amount = "${jetton.jettonAmount}（Jetton 最小单位）"
                fields += DappField("网络", "TON 主网")
                fields += DappField("操作", "Jetton 代币转账")
                fields += DappField("发送方", payload.from, mono = true)
                fields += DappField("接收方", jetton.destination, mono = true)
                fields += DappField("代币数量", amount)
                fields += DappField("代币钱包", jetton.jettonWallet, mono = true)
                fields += DappField("通知金额", "${formatUnits(jetton.forwardTonNano, 9)} TON")
                fields += DappField("附带 TON", "${formatUnits(jetton.amountNano, 9)} TON")
                fields += DappField("seqno", jetton.seqno.toString())
                if (jetton.forwardTonNano > 1_000_000_000L) risks += DappRisk.HIGH_VALUE
            }
            is DappSignPayload.TonNftTransferRequest -> {
                val nft = payload.nft
                chainName = "TON"
                chainId = "ton:mainnet"
                from = payload.from
                to = nft.destination
                amount = "${formatUnits(nft.amountNano, 9)} TON"
                fields += DappField("网络", "TON 主网")
                fields += DappField("操作", "NFT 转账")
                fields += DappField("发送方", payload.from, mono = true)
                fields += DappField("NFT 合约", nft.nftAddress, mono = true)
                fields += DappField("新所有者", nft.destination, mono = true)
                fields += DappField("附带 TON", amount)
                fields += DappField("通知金额", "${formatUnits(nft.forwardTonNano, 9)} TON")
                fields += DappField("seqno", nft.seqno.toString())
                if (nft.amountNano > 1_000_000_000L) risks += DappRisk.HIGH_VALUE
            }
            is DappSignPayload.UtxoTransfer -> {
                val plan = payload.plan
                chainName = plan.chain.displayName
                chainId = "utxo:${plan.chain.id.lowercase()}"
                from = plan.inputs.first().address
                to = plan.outputs.firstOrNull()?.address
                amount = "${formatUnits(plan.totalOutputSat, 8)} ${plan.chain.symbol}"
                fields += DappField("网络", plan.chain.displayName)
                fields += DappField("发送方", from, mono = true)
                plan.outputs.forEachIndexed { index, output ->
                    fields += DappField(
                        if (index == 0) "接收方" else "输出 #${index + 1}",
                        "${output.address} · ${formatUnits(output.valueSat, 8)} ${plan.chain.symbol}",
                        mono = true
                    )
                }
                fields += DappField(
                    "手续费",
                    "${formatUnits(plan.feeSat, 8)} ${plan.chain.symbol}"
                )
                fields += DappField("输入数量", plan.inputs.size.toString())
                if (plan.outputs.any { it.valueSat > 100_000_000L }) {
                    risks += DappRisk.HIGH_VALUE
                }
            }
            else -> throw DappDecodeException("不支持的链上转账载荷")
        }
        return DappRequest(
            protocol = DappProtocol.GENERIC,
            method = DappMethod.SIGN_TRANSACTION,
            rawMethod = method,
            chainName = chainName,
            chainId = chainId,
            origin = origin,
            from = from,
            to = to,
            amount = amount,
            fields = fields,
            risks = risks,
            signable = true,
            raw = raw,
            rawData = when (payload) {
                is DappSignPayload.SolanaTransfer -> params.firstObject()?.text("message")
                is DappSignPayload.CosmosBankSend -> params.firstObject()?.text("body")
                else -> params.firstObject()?.toString()
            }
        )
    }

    private fun formatUnits(value: Long, decimals: Int): String =
        BigDecimal.valueOf(value).movePointLeft(decimals)
            .round(MathContext(16)).stripTrailingZeros().toPlainString()

    // ---- Keeper / Waves ----

    private fun decodeKeeper(root: JsonObject, raw: String): DappRequest {
        val type = Eip155.parseQuantity(root.text("type"))?.toInt() ?: -1
        val amount = Eip155.parseQuantity(root.text("amount")) ?: BigInteger.ZERO
        val fee = Eip155.parseQuantity(root.text("fee")) ?: BigInteger.ZERO
        val fields = mutableListOf<DappField>()
        val risks = mutableListOf<DappRisk>()
        fields += DappField("网络", "Waves")
        fields += DappField("交易类型", if (type == 4) "转账" else "类型 $type")
        root.text("recipient")?.let { fields += DappField("接收方", it, mono = true) }
        fields += DappField("金额", formatWaves(amount))
        fields += DappField("手续费", formatWaves(fee))
        root.text("attachment")?.takeIf { it.isNotBlank() }?.let {
            fields += DappField("附言", it)
        }
        if (type != 4) {
            risks += DappRisk.UNDECODED_CALL
        }
        return DappRequest(
            protocol = DappProtocol.KEEPER,
            method = DappMethod.SEND_TRANSACTION,
            rawMethod = "waves_transfer",
            chainName = "Waves",
            chainId = "waves:mainnet",
            origin = null,
            from = root.text("senderPublicKey"),
            to = root.text("recipient"),
            amount = formatWaves(amount),
            fields = fields,
            risks = risks,
            signable = type == 4,
            raw = raw,
            recognition = if (type == 4) DappRecognition.KNOWN else DappRecognition.UNKNOWN
        )
    }

    // ---- 通用 ----

    private fun unknown(
        method: String,
        origin: String?,
        chainHint: String?,
        raw: String
    ): DappRequest {
        val chainId = EvmChains.chainId(chainHint)
        return DappRequest(
            protocol = DappProtocol.GENERIC,
            method = DappMethod.UNKNOWN,
            rawMethod = method,
            chainName = EvmChains.name(chainId),
            chainId = chainId,
            origin = origin,
            from = null,
            to = null,
            amount = null,
            fields = listOf(DappField("方法", method, mono = true)),
            risks = listOf(DappRisk.UNKNOWN_METHOD),
            signable = false,
            raw = raw,
            recognition = DappRecognition.UNKNOWN
        )
    }

    private fun symbolOf(chainId: String?): String = when (chainId) {
        "56" -> "BNB"
        "137" -> "POL"
        "43114" -> "AVAX"
        "250" -> "FTM"
        else -> "ETH"
    }

    private fun formatTon(nano: BigInteger): String =
        Eip155.formatUnits(nano, 9) + " TON"

    private fun formatTron(sun: BigInteger): String =
        Eip155.formatUnits(sun, 6) + " TRX"

    private fun formatWaves(wavelets: BigInteger): String =
        Eip155.formatUnits(wavelets, 8) + " WAVES"

    private fun decodeText(bytes: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
            .takeIf { text -> text.all { it == '\n' || it == '\r' || it == '\t' || !it.isISOControl() } }
    }.getOrNull()

    private fun parseObject(raw: String): JsonObject =
        runCatching { JsonParser.parseString(raw).asJsonObject }
            .getOrElse { throw DappDecodeException("无法解析 JSON 请求") }

    private fun originOf(root: JsonObject): String? =
        root.text("origin")
            ?: root.text("domain")
            ?: root.obj("verifyContext")?.text("origin")

    private fun render(value: JsonElement): String = when {
        value.isJsonNull -> "null"
        value.isJsonPrimitive -> value.asString
        else -> value.toString()
    }

    private val EIP155_STANDARD_ETH: BigInteger = BigInteger.TEN.pow(18)
}

private fun JsonObject.text(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.obj(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.array(name: String): JsonArray? =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray

private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
    takeIf { it.isJsonObject }?.asJsonObject

private fun JsonElement.asStringOrNull(): String? =
    takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

private fun JsonObject.paramArray(): JsonArray {
    val params = get("params") ?: return JsonArray()
    return when {
        params.isJsonArray -> params.asJsonArray
        params.isJsonObject -> JsonArray().apply { add(params) }
        else -> JsonArray()
    }
}

private fun JsonArray.firstObject(): JsonObject? =
    firstOrNull()?.asJsonObjectOrNull()
