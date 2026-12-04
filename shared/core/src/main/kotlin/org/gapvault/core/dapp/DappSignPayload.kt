package org.gapvault.core.dapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.gapvault.core.chain.Chain
import org.gapvault.core.cosmos.CosmosReview
import org.gapvault.core.cosmos.CosmosTransaction
import org.gapvault.core.solana.SolanaReview
import org.gapvault.core.solana.SolanaTransaction
import org.gapvault.core.ton.TonAddress
import org.gapvault.core.ton.TonJettonTransfer
import org.gapvault.core.ton.TonNftTransfer
import org.gapvault.core.ton.TonTransfer
import org.gapvault.core.tron.TronRawTransaction
import org.gapvault.core.utxo.UtxoInput
import org.gapvault.core.utxo.UtxoOutput
import org.gapvault.core.utxo.UtxoPlan
import org.gapvault.core.util.Base64Codec
import org.gapvault.core.xrp.XrpPayment
import org.gapvault.core.xrp.XrpReview
import org.gapvault.core.xrp.XrpTransaction
import org.gapvault.core.xrp.XrpTxRequest
import org.gapvault.core.xrp.XrpTxReview
import java.math.BigInteger

/** 冷端可签名的结构化载荷；只接受已完整解码的请求。 */
sealed interface DappSignPayload {

    data class EvmTransaction(
        val chainId: Long,
        val nonce: BigInteger,
        val gasLimit: BigInteger,
        val gasPrice: BigInteger?,
        val maxPriorityFeePerGas: BigInteger?,
        val maxFeePerGas: BigInteger?,
        val to: String?,
        val value: BigInteger,
        val data: ByteArray
    ) : DappSignPayload

    data class EvmMessage(
        val address: String?,
        val message: ByteArray
    ) : DappSignPayload

    data class EvmTypedData(
        val address: String?,
        val json: String
    ) : DappSignPayload

    data class TronTransaction(
        val rawData: ByteArray,
        val txId: String?
    ) : DappSignPayload

    /** TIP-191 TRON 消息签名。 */
    data class TronMessage(
        val address: String?,
        val message: ByteArray
    ) : DappSignPayload

    /** Solana legacy 转账消息与完整解码结果。 */
    data class SolanaTransfer(
        val message: ByteArray,
        val review: SolanaReview
    ) : DappSignPayload

    /** Cosmos MsgSend：TxBody 与 AuthInfo 均已在冷端解码。 */
    data class CosmosBankSend(
        val chainId: String,
        val accountNumber: Long,
        val body: ByteArray,
        val authInfo: ByteArray,
        val review: CosmosReview
    ) : DappSignPayload

    /** XRP Payment 字段。 */
    data class XrpPaymentRequest(
        val payment: XrpPayment,
        val review: XrpReview
    ) : DappSignPayload

    /** XRP 通用交易（TrustSet / NFTokenAcceptOffer / Escrow 系列）。 */
    data class XrpTxRequestPayload(
        val request: XrpTxRequest,
        val review: XrpTxReview
    ) : DappSignPayload

    /** TON V4R2 原生转账。 */
    data class TonTransferRequest(
        val from: String,
        val transfer: TonTransfer
    ) : DappSignPayload

    /** TON V4R2 Jetton 代币转账。 */
    data class TonJettonTransferRequest(
        val from: String,
        val jetton: TonJettonTransfer
    ) : DappSignPayload

    /** TON NFT 转账请求；[nftAddress] 为 NFT 合约地址。 */
    data class TonNftTransferRequest(
        val from: String,
        val nft: TonNftTransfer
    ) : DappSignPayload

    /** UTXO 原生转账计划；输入与输出均由观察端提供。 */
    data class UtxoTransfer(
        val plan: UtxoPlan
    ) : DappSignPayload

    companion object {

        /** 从原始请求提取签名参数；缺少 nonce、gas 或费用字段时拒绝。 */
        fun parse(input: String): DappSignPayload {
            val raw = if (DappEnvelope.isEnvelope(input.trim())) {
                DappEnvelope.decode(input.trim()).raw
            } else {
                input.trim()
            }
            val root = runCatching { JsonParser.parseString(raw).asJsonObject }
                .getOrElse { throw DappDecodeException("无法解析签名请求") }
            val request = root.obj("request") ?: root
            val method = request.text("method") ?: throw DappDecodeException("缺少方法")
            val params = request.paramArray()
            return when (method) {
                "eth_sendTransaction", "eth_signTransaction" -> {
                    val tx = params.firstObject() ?: throw DappDecodeException("交易参数缺失")
                    parseTransaction(tx, root)
                }
                "personal_sign" -> parseMessage(params)
                "eth_signTypedData", "eth_signTypedData_v3", "eth_signTypedData_v4" ->
                    parseTypedData(params)
                "tron_signTransaction", "tron_sendTransaction", "tron_sign" ->
                    parseTron(request, root)
                "tron_signMessage" -> parseTronMessage(request)
                "solana_signTransaction" -> parseSolana(params)
                "cosmos_signTransaction" -> parseCosmos(params)
                "xrp_signTransaction" -> parseXrp(params)
                "ton_signTransaction" -> parseTon(params)
                "utxo_signTransaction" -> parseUtxo(params)
                else -> throw DappDecodeException("不支持签名的方法: $method")
            }
        }

        private fun parseTransaction(tx: JsonObject, root: JsonObject): EvmTransaction {
            val chainId = EvmChains.chainId(tx.text("chainId") ?: root.text("chainId"))
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?: throw DappDecodeException("缺少有效 chainId，禁止签名")
            val nonce = Eip155.parseQuantity(tx.text("nonce"))
                ?: throw DappDecodeException("缺少 nonce，禁止签名")
            val gasLimit = Eip155.parseQuantity(tx.text("gas") ?: tx.text("gasLimit"))
                ?: throw DappDecodeException("缺少 gas，禁止签名")
            val gasPrice = Eip155.parseQuantity(tx.text("gasPrice"))
            val maxFee = Eip155.parseQuantity(tx.text("maxFeePerGas"))
            val maxPriority = Eip155.parseQuantity(tx.text("maxPriorityFeePerGas"))
            if (maxFee == null && gasPrice == null) {
                throw DappDecodeException("缺少手续费字段，禁止签名")
            }
            val to = tx.text("to")?.takeIf { it.isNotBlank() && it != "0x" }
            val value = Eip155.parseQuantity(tx.text("value")) ?: BigInteger.ZERO
            val dataText = tx.text("data") ?: tx.text("input") ?: "0x"
            val bytes = runCatching { Eip155.hexToBytes(dataText) }
                .getOrElse { throw DappDecodeException("交易数据编码非法") }
            return EvmTransaction(
                chainId = chainId,
                nonce = nonce,
                gasLimit = gasLimit,
                gasPrice = gasPrice,
                maxPriorityFeePerGas = maxPriority ?: maxFee,
                maxFeePerGas = maxFee,
                to = to,
                value = value,
                data = bytes
            )
        }

        private fun parseTron(request: JsonObject, root: JsonObject): TronTransaction {
            val tx = TronRequestShape.transaction(root)
                ?: TronRequestShape.transaction(request)
                ?: throw DappDecodeException("TRON 交易数据缺失，禁止签名")
            val rawHex = tx.text("raw_data_hex")
                ?: request.text("raw_data_hex")
                ?: root.text("raw_data_hex")
                ?: throw DappDecodeException("TRON 缺少 raw_data_hex，禁止签名")
            val rawData = runCatching { Eip155.hexToBytes(rawHex) }
                .getOrElse { throw DappDecodeException("TRON 原始数据编码非法") }
            if (rawData.isEmpty()) throw DappDecodeException("TRON 原始数据为空")
            val displayed = tx.obj("raw_data") ?: root.obj("raw_data") ?: request.obj("raw_data")
                ?: throw DappDecodeException("TRON 交易数据缺失，禁止签名")
            TronRawTransaction.verify(rawData, displayed)
            val txId = tx.text("txID") ?: request.text("txID") ?: root.text("txID")
                ?: throw DappDecodeException("TRON 缺少 txID，无法核对原始数据")
            return TronTransaction(rawData, txId)
        }

        private fun parseTronMessage(request: JsonObject): TronMessage {
            val params = request.get("params")
            val param = when {
                params == null -> request
                params.isJsonArray -> params.asJsonArray.firstObject() ?: request
                params.isJsonObject -> params.asJsonObject
                else -> request
            }
            val address = param.text("address") ?: request.text("address")
            val message = param.text("message") ?: request.text("message")
                ?: throw DappDecodeException("TRON 消息缺失")
            return TronMessage(address, message.toByteArray(Charsets.UTF_8))
        }

        private fun parseMessage(params: JsonArray): EvmMessage {
            val parsed = PersonalSignParams.parse("personal_sign", params)
            return EvmMessage(parsed.address, parsed.bytes)
        }

        private fun parseTypedData(params: JsonArray): EvmTypedData {
            val address = params.mapNotNull { element ->
                element.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            }.firstOrNull { ADDRESS.matches(it) }
            val json = params.mapNotNull { element ->
                when {
                    element.isJsonObject -> element.toString()
                    element.isJsonPrimitive && element.asJsonPrimitive.isString &&
                        element.asJsonPrimitive.asString.trim().startsWith("{") ->
                        element.asJsonPrimitive.asString
                    else -> null
                }
            }.firstOrNull() ?: throw DappDecodeException("结构化签名数据缺失")
            return EvmTypedData(address, json)
        }

        private fun parseSolana(params: JsonArray): SolanaTransfer {
            val tx = params.firstObject() ?: throw DappDecodeException("Solana 参数缺失")
            val encoded = tx.text("message")
                ?: throw DappDecodeException("Solana 缺少交易消息，禁止签名")
            val message = runCatching { SolanaTransaction.decodeMessage(encoded) }.getOrElse {
                throw DappDecodeException("Solana 交易消息编码非法")
            }
            val review = runCatching { SolanaTransaction.review(message) }.getOrElse {
                throw DappDecodeException(it.message ?: "Solana 交易无法完整解码")
            }
            tx.text("from")?.let {
                if (it != review.feePayer) throw DappDecodeException("Solana 发送方与交易不一致")
            }
            return SolanaTransfer(message, review)
        }

        private fun parseCosmos(params: JsonArray): CosmosBankSend {
            val tx = params.firstObject() ?: throw DappDecodeException("Cosmos 参数缺失")
            val chainId = tx.text("chainId")
                ?: throw DappDecodeException("Cosmos 缺少 chainId")
            val accountNumber = parseUnsigned(tx.text("accountNumber"), "账户编号")
            val body = decodeBase64(tx.text("body"), "Cosmos TxBody")
            val authInfo = decodeBase64(tx.text("authInfo"), "Cosmos AuthInfo")
            val review = runCatching {
                CosmosTransaction.inspect(body, authInfo, chainId, accountNumber)
            }.getOrElse {
                throw DappDecodeException(it.message ?: "Cosmos 交易无法完整解码")
            }
            tx.text("from")?.let {
                if (it != review.from) throw DappDecodeException("Cosmos 发送方与交易不一致")
            }
            return CosmosBankSend(chainId, accountNumber, body, authInfo, review)
        }

        private fun parseXrp(params: JsonArray): DappSignPayload {
            val tx = params.firstObject() ?: throw DappDecodeException("XRP 参数缺失")
            val type = tx.text("type")?.trim().orEmpty()
            if (type.isNotEmpty() && type != "Payment") {
                val request = XrpTxRequest(
                    type = type,
                    account = tx.text("account") ?: throw DappDecodeException("XRP 缺少发送方"),
                    feeDrops = parseUnsigned(tx.text("feeDrops"), "XRP 手续费"),
                    sequence = parseUnsigned(tx.text("sequence"), "XRP Sequence"),
                    lastLedgerSequence = parseUnsigned(
                        tx.text("lastLedgerSequence"),
                        "XRP LastLedgerSequence"
                    ),
                    destination = tx.text("destination"),
                    amountDrops = tx.text("amountDrops")?.toLongOrNull(),
                    destinationTag = tx.text("destinationTag")?.toLongOrNull(),
                    limitCurrency = tx.text("limitCurrency"),
                    limitIssuer = tx.text("limitIssuer"),
                    limitValue = tx.text("limitValue"),
                    offerIndex = tx.text("offerIndex"),
                    sellOffer = tx.text("sellOffer")?.toBooleanStrictOrNull() ?: false,
                    escrowOwner = tx.text("escrowOwner"),
                    escrowSequence = tx.text("escrowSequence")?.toLongOrNull(),
                    finishAfter = tx.text("finishAfter")?.toLongOrNull()
                )
                val review = runCatching { XrpTransaction.review(request) }.getOrElse {
                    throw DappDecodeException(it.message ?: "XRP 交易字段非法")
                }
                return XrpTxRequestPayload(request, review)
            }
            val payment = XrpPayment(
                account = tx.text("account") ?: throw DappDecodeException("XRP 缺少发送方"),
                destination = tx.text("destination")
                    ?: throw DappDecodeException("XRP 缺少接收方"),
                amountDrops = parseUnsigned(tx.text("amountDrops"), "XRP 金额"),
                feeDrops = parseUnsigned(tx.text("feeDrops"), "XRP 手续费"),
                sequence = parseUnsigned(tx.text("sequence"), "XRP Sequence"),
                lastLedgerSequence = parseUnsigned(
                    tx.text("lastLedgerSequence"),
                    "XRP LastLedgerSequence"
                ),
                destinationTag = tx.text("destinationTag")?.let {
                    parseUnsigned(it, "XRP 目的标签")
                }
            )
            val review = runCatching { XrpTransaction.review(payment) }.getOrElse {
                throw DappDecodeException(it.message ?: "XRP 交易字段非法")
            }
            return XrpPaymentRequest(payment, review)
        }

        private fun parseTon(params: JsonArray): DappSignPayload {
            val tx = params.firstObject() ?: throw DappDecodeException("TON 参数缺失")
            if (tx.text("kind") == "jetton_transfer") return parseTonJetton(tx)
            if (tx.text("kind") == "nft_transfer") return parseTonNft(tx)
            val from = tx.text("from") ?: throw DappDecodeException("TON 缺少发送方")
            val to = tx.text("to") ?: throw DappDecodeException("TON 缺少接收方")
            val amount = parseUnsigned(tx.text("amountNano"), "TON 金额")
            val seqno = parseUnsigned(tx.text("seqno"), "TON seqno")
            val validUntil = parseUnsigned(tx.text("validUntil"), "TON 有效期")
            val includeStateInit = tx.get("stateInit")?.takeIf { it.isJsonPrimitive }
                ?.asJsonPrimitive?.let {
                    if (it.isBoolean) it.asBoolean else it.asString.toBooleanStrictOrNull()
                } ?: false
            val source = runCatching { TonAddress.parse(from) }.getOrElse {
                throw DappDecodeException("TON 发送方地址非法")
            }
            val destination = runCatching { TonAddress.parse(to) }.getOrElse {
                throw DappDecodeException("TON 接收方地址非法")
            }
            if (source.workchain != 0 || destination.workchain != 0) {
                throw DappDecodeException("TON 仅支持 workchain 0")
            }
            if (source == destination) throw DappDecodeException("TON 发送方与接收方不能相同")
            if (amount <= 0) throw DappDecodeException("TON 金额必须大于零")
            if (seqno !in 0..0xFFFFFFFFL) throw DappDecodeException("TON seqno 超出范围")
            if (validUntil !in 1..0xFFFFFFFFL) throw DappDecodeException("TON 有效期超出范围")
            if (seqno == 0L && validUntil != 0xFFFFFFFFL) {
                throw DappDecodeException("TON 首次部署有效期必须为 0xFFFFFFFF")
            }
            return TonTransferRequest(
                from = from,
                transfer = TonTransfer(
                    destination = to,
                    amountNano = amount,
                    seqno = seqno,
                    validUntil = validUntil,
                    includeStateInit = includeStateInit
                )
            )
        }

        /** 解析 Jetton 转账载荷；代币金额为十进制字符串，可能超出 Long。 */
        private fun parseTonJetton(tx: JsonObject): DappSignPayload {
            val from = tx.text("from") ?: throw DappDecodeException("TON 缺少发送方")
            val jettonWallet = tx.text("jettonWallet")
                ?: throw DappDecodeException("TON Jetton 钱包缺失，禁止签名")
            val amountText = tx.text("jettonAmount")
                ?: throw DappDecodeException("TON Jetton 金额缺失")
            val jettonAmount = amountText.toBigIntegerOrNull()?.takeIf { it.signum() > 0 }
                ?: throw DappDecodeException("TON Jetton 金额非法")
            val destinationText = tx.text("to") ?: throw DappDecodeException("TON 缺少接收方")
            val responseDestination = tx.text("responseDestination") ?: from
            val forwardTonNano = tx.text("forwardTonNano")?.toLongOrNull() ?: 0L
            val amountNano = tx.text("amountNano")?.toLongOrNull() ?: 0L
            val seqno = parseUnsigned(tx.text("seqno"), "TON seqno")
            val validUntil = parseUnsigned(tx.text("validUntil"), "TON 有效期")
            val source = runCatching { TonAddress.parse(from) }.getOrElse {
                throw DappDecodeException("TON 发送方地址非法")
            }
            val wallet = runCatching { TonAddress.parse(jettonWallet) }.getOrElse {
                throw DappDecodeException("TON Jetton 钱包地址非法")
            }
            val destination = runCatching { TonAddress.parse(destinationText) }
                .getOrElse { throw DappDecodeException("TON 接收方地址非法") }
            if (source.workchain != 0 || wallet.workchain != 0 || destination.workchain != 0) {
                throw DappDecodeException("TON 仅支持 workchain 0")
            }
            if (destination == source) throw DappDecodeException("TON 发送方与接收方不能相同")
            if (seqno !in 1..0xFFFFFFFFL) {
                throw DappDecodeException("TON Jetton 转账要求钱包已部署")
            }
            if (validUntil !in 1..0xFFFFFFFFL) throw DappDecodeException("TON 有效期超出范围")
            return TonJettonTransferRequest(
                from = from,
                jetton = TonJettonTransfer(
                    jettonWallet = jettonWallet,
                    jettonAmount = jettonAmount,
                    destination = destinationText,
                    responseDestination = responseDestination,
                    forwardTonNano = forwardTonNano,
                    amountNano = amountNano,
                    seqno = seqno,
                    validUntil = validUntil
                )
            )
        }


        /** 解析 TON NFT 转账；新所有者由观察端填写，冷端核对地址与金额。 */
        private fun parseTonNft(tx: JsonObject): DappSignPayload {
            val from = tx.text("from") ?: throw DappDecodeException("TON 缺少发送方")
            val nftAddress = tx.text("nftAddress")
                ?: throw DappDecodeException("TON NFT 合约地址缺失，禁止签名")
            val destinationText = tx.text("to") ?: throw DappDecodeException("TON 缺少新所有者")
            val responseDestination = tx.text("responseDestination") ?: from
            val forwardTonNano = tx.text("forwardTonNano")?.toLongOrNull() ?: 0L
            val amountNano = tx.text("amountNano")?.toLongOrNull() ?: 0L
            val seqno = parseUnsigned(tx.text("seqno"), "TON seqno")
            val validUntil = parseUnsigned(tx.text("validUntil"), "TON 有效期")
            val source = runCatching { TonAddress.parse(from) }.getOrElse {
                throw DappDecodeException("TON 发送方地址非法")
            }
            val nft = runCatching { TonAddress.parse(nftAddress) }.getOrElse {
                throw DappDecodeException("TON NFT 合约地址非法")
            }
            val destination = runCatching { TonAddress.parse(destinationText) }.getOrElse {
                throw DappDecodeException("TON 新所有者地址非法")
            }
            val response = runCatching { TonAddress.parse(responseDestination) }.getOrElse {
                throw DappDecodeException("TON 回执地址非法")
            }
            if (source.workchain != 0 || nft.workchain != 0 ||
                destination.workchain != 0 || response.workchain != 0
            ) {
                throw DappDecodeException("TON 仅支持 workchain 0")
            }
            if (destination == source) throw DappDecodeException("TON 不能将 NFT 转给自己")
            if (amountNano <= 0) throw DappDecodeException("TON NFT 转账必须附带手续费")
            if (forwardTonNano < 0) throw DappDecodeException("TON 通知金额非法")
            if (seqno !in 1..0xFFFFFFFFL) {
                throw DappDecodeException("TON NFT 转账要求钱包已部署")
            }
            if (validUntil !in 1..0xFFFFFFFFL) throw DappDecodeException("TON 有效期超出范围")
            return TonNftTransferRequest(
                from = from,
                nft = TonNftTransfer(
                    nftAddress = nftAddress,
                    destination = destinationText,
                    responseDestination = responseDestination,
                    forwardTonNano = forwardTonNano,
                    amountNano = amountNano,
                    seqno = seqno,
                    validUntil = validUntil
                )
            )
        }

        private fun parseUtxo(params: JsonArray): UtxoTransfer {
            val tx = params.firstObject() ?: throw DappDecodeException("UTXO 参数缺失")
            val chain = Chain.fromId(tx.text("chain") ?: "")
                ?: throw DappDecodeException("UTXO 链缺失或未知")
            if (chain !in setOf(Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC)) {
                throw DappDecodeException("${chain.displayName} 不是已支持的 UTXO 链")
            }
            val inputArray = tx.get("inputs")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw DappDecodeException("UTXO 输入缺失")
            val inputs = inputArray.mapIndexed { index, element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject
                    ?: throw DappDecodeException("UTXO 输入 #$index 格式非法")
                UtxoInput(
                    txid = item.text("txid")
                        ?: throw DappDecodeException("UTXO 输入 #$index 缺少 txid"),
                    vout = item.text("vout")?.toIntOrNull()
                        ?: throw DappDecodeException("UTXO 输入 #$index 缺少 vout"),
                    valueSat = item.text("valueSat")?.toLongOrNull()
                        ?: throw DappDecodeException("UTXO 输入 #$index 缺少金额"),
                    address = item.text("address")
                        ?: throw DappDecodeException("UTXO 输入 #$index 缺少地址"),
                    sequence = item.text("sequence")?.toLongOrNull() ?: 0xffff_ffffL
                )
            }
            val outputArray = tx.get("outputs")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw DappDecodeException("UTXO 输出缺失")
            val outputs = outputArray.mapIndexed { index, element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject
                    ?: throw DappDecodeException("UTXO 输出 #$index 格式非法")
                UtxoOutput(
                    address = item.text("address")
                        ?: throw DappDecodeException("UTXO 输出 #$index 缺少地址"),
                    valueSat = item.text("valueSat")?.toLongOrNull()
                        ?: throw DappDecodeException("UTXO 输出 #$index 缺少金额")
                )
            }
            val lockTime = tx.text("lockTime")?.toLongOrNull() ?: 0L
            return UtxoTransfer(UtxoPlan(chain, inputs, outputs, lockTime))
        }

        private fun decodeBase64(value: String?, label: String): ByteArray {
            if (value.isNullOrBlank()) throw DappDecodeException("$label 缺失")
            return runCatching { Base64Codec.decode(value) }.getOrElse {
                throw DappDecodeException("$label 编码非法")
            }
        }

        private fun parseUnsigned(value: String?, label: String): Long {
            val parsed = value?.trim()?.toLongOrNull()
                ?: throw DappDecodeException("$label 缺失或格式非法")
            if (parsed < 0) throw DappDecodeException("$label 不能为负")
            return parsed
        }

        private val ADDRESS = Regex("^0x[0-9a-fA-F]{40}$")
    }
}

/**
 * personal_sign / eth_sign 参数位置固定：personal_sign 为 [message, address]，
 * eth_sign 为 [address, message]；不按内容猜测，避免消息与地址互换。
 */
internal class PersonalSignMessage(val address: String, val bytes: ByteArray)

internal object PersonalSignParams {

    private val ADDRESS = Regex("^0x[0-9a-fA-F]{40}$")

    fun parse(rawMethod: String, params: JsonArray): PersonalSignMessage {
        val values = params.mapNotNull { element ->
            element.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        }
        if (values.size < 2) throw DappDecodeException("消息或签名地址缺失")
        val address = if (rawMethod == "eth_sign") values[0] else values[1]
        val message = if (rawMethod == "eth_sign") values[1] else values[0]
        if (!ADDRESS.matches(address)) throw DappDecodeException("签名地址格式非法")
        val bytes = if (Eip155.isHex(message)) {
            runCatching { Eip155.hexToBytes(message) }
                .getOrElse { throw DappDecodeException("消息编码非法") }
        } else {
            message.toByteArray(Charsets.UTF_8)
        }
        return PersonalSignMessage(address, bytes)
    }
}

private fun JsonObject.text(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.obj(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonElement.asJsonObjectOrNull(): JsonObject? =
    takeIf { it.isJsonObject }?.asJsonObject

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
