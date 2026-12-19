package org.gapvault.core.cosmos

import org.gapvault.core.chain.Bech32
import org.gapvault.core.chain.Hashes
import org.gapvault.core.evm.Secp256k1
import org.gapvault.core.util.Base64Codec
import java.io.ByteArrayOutputStream

/** Cosmos 消息语义；kind 决定展示与校验路径。 */
data class CosmosReview(
    val chainId: String,
    val accountNumber: Long,
    val from: String,
    val to: String,
    val denom: String,
    val amount: String,
    val feeDenom: String,
    val feeAmount: String,
    val gasLimit: Long,
    val sequence: Long,
    val memo: String,
    val timeoutHeight: Long,
    val publicKeyHex: String,
    /** 消息类型标识：bank_send、delegate、undelegate、redelegate、withdraw_reward、vote、deposit、ibc_transfer。 */
    val messageKind: String = "bank_send",
    /** staking/distribution 消息的验证人地址。 */
    val validator: String = "",
    /** redelegate 的源验证人地址。 */
    val srcValidator: String = "",
    /** 治理提案编号。 */
    val proposalId: Long = 0,
    /** 投票选项：YES / ABSTAIN / NO / NO_WITH_VETO。 */
    val voteOption: String = "",
    /** IBC 转出的端口与通道。 */
    val sourcePort: String = "",
    val sourceChannel: String = "",
    /** IBC 超时时间戳（纳秒）。 */
    val timeoutTimestamp: Long = 0
)

/** 未签名 Cosmos 交易：TxBody、AuthInfo 与核对结果。 */
data class CosmosUnsigned(
    val body: ByteArray,
    val authInfo: ByteArray,
    val review: CosmosReview
)

/**
 * Cosmos SDK 交易编解码与 secp256k1 签名。
 *
 * 支持转账、质押委托、解除委托、再委托、领取奖励、治理投票与存款、IBC 转账；
 * 仅接受单条消息、单个 secp256k1 签名者、SIGN_MODE_DIRECT；
 * 未知 protobuf 字段一律拒绝，避免签名字节与展示内容分离。
 */
object CosmosTransaction {

    const val MSG_SEND_TYPE = "/cosmos.bank.v1beta1.MsgSend"
    const val MSG_DELEGATE_TYPE = "/cosmos.staking.v1beta1.MsgDelegate"
    const val MSG_UNDELEGATE_TYPE = "/cosmos.staking.v1beta1.MsgUndelegate"
    const val MSG_REDELEGATE_TYPE = "/cosmos.staking.v1beta1.MsgBeginRedelegate"
    const val MSG_WITHDRAW_REWARD_TYPE = "/cosmos.distribution.v1beta1.MsgWithdrawDelegatorReward"
    const val MSG_VOTE_TYPE = "/cosmos.gov.v1beta1.MsgVote"
    const val MSG_DEPOSIT_TYPE = "/cosmos.gov.v1beta1.MsgDeposit"
    const val MSG_IBC_TRANSFER_TYPE = "/ibc.applications.transfer.v1.MsgTransfer"
    const val PUBKEY_TYPE = "/cosmos.crypto.secp256k1.PubKey"
    private const val HRP = "cosmos"
    private const val VALOPER_HRP = "cosmosvaloper"

    /** 类型 URL 到消息类型标识的映射。 */
    private val MESSAGE_KINDS = mapOf(
        MSG_SEND_TYPE to "bank_send",
        MSG_DELEGATE_TYPE to "delegate",
        MSG_UNDELEGATE_TYPE to "undelegate",
        MSG_REDELEGATE_TYPE to "redelegate",
        MSG_WITHDRAW_REWARD_TYPE to "withdraw_reward",
        MSG_VOTE_TYPE to "vote",
        MSG_DEPOSIT_TYPE to "deposit",
        MSG_IBC_TRANSFER_TYPE to "ibc_transfer"
    )

    /** 构造 MsgSend 交易；[publicKey] 为 33 字节压缩公钥。 */
    fun buildTransfer(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        from: String,
        to: String,
        denom: String,
        amount: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val msgSend = Writer().apply {
            string(1, from)
            string(2, to)
            bytes(3, coin(denom, amount))
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_SEND_TYPE, msgSend,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgDelegate；fee 币种通常与质押 denom 一致。 */
    fun buildDelegate(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        delegator: String,
        validator: String,
        denom: String,
        amount: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val message = Writer().apply {
            string(1, delegator)
            string(2, validator)
            bytes(3, coin(denom, amount))
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_DELEGATE_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgUndelegate；解除委托后有 unbonding 期（约 21 天）方可提取。 */
    fun buildUndelegate(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        delegator: String,
        validator: String,
        denom: String,
        amount: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val message = Writer().apply {
            string(1, delegator)
            string(2, validator)
            bytes(3, coin(denom, amount))
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_UNDELEGATE_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgBeginRedelegate；源与目标验证人不得相同。 */
    fun buildRedelegate(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        delegator: String,
        srcValidator: String,
        dstValidator: String,
        denom: String,
        amount: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val message = Writer().apply {
            string(1, delegator)
            string(2, srcValidator)
            string(3, dstValidator)
            bytes(4, coin(denom, amount))
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_REDELEGATE_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgWithdrawDelegatorReward；领取委托奖励，无金额字段。 */
    fun buildWithdrawReward(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        delegator: String,
        validator: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val message = Writer().apply {
            string(1, delegator)
            string(2, validator)
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_WITHDRAW_REWARD_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgVote；[option] 为 YES / ABSTAIN / NO / NO_WITH_VETO。 */
    fun buildVote(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        voter: String,
        proposalId: Long,
        option: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val optionValue = when (option.uppercase()) {
            "YES" -> 1L
            "ABSTAIN" -> 2L
            "NO" -> 3L
            "NO_WITH_VETO" -> 4L
            else -> throw IllegalArgumentException("Cosmos 投票选项非法")
        }
        val message = Writer().apply {
            uint(1, proposalId)
            string(2, voter)
            uint(3, optionValue)
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_VOTE_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 MsgDeposit；向治理提案存入押金。 */
    fun buildDeposit(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        depositor: String,
        proposalId: Long,
        denom: String,
        amount: String,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        val message = Writer().apply {
            uint(1, proposalId)
            string(2, depositor)
            bytes(3, coin(denom, amount))
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_DEPOSIT_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 构造 IBC MsgTransfer；[timeoutTimestampNs] 为纳秒超时时间戳。 */
    fun buildIbcTransfer(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        sourcePort: String,
        sourceChannel: String,
        sender: String,
        receiver: String,
        denom: String,
        amount: String,
        timeoutTimestampNs: Long,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        require(timeoutTimestampNs > 0) { "Cosmos IBC 必须携带超时时间戳" }
        val message = Writer().apply {
            string(1, sourcePort)
            string(2, sourceChannel)
            bytes(3, coin(denom, amount))
            string(4, sender)
            string(5, receiver)
            uint(6, timeoutTimestampNs)
        }.toByteArray()
        return assemble(
            chainId, accountNumber, sequence, MSG_IBC_TRANSFER_TYPE, message,
            feeDenom, feeAmount, gasLimit, memo, publicKey
        )
    }

    /** 组装 TxBody 与 AuthInfo 并执行 inspect 核对。 */
    private fun assemble(
        chainId: String,
        accountNumber: Long,
        sequence: Long,
        messageType: String,
        messageBytes: ByteArray,
        feeDenom: String,
        feeAmount: String,
        gasLimit: Long,
        memo: String,
        publicKey: ByteArray
    ): CosmosUnsigned {
        require(chainId.isNotBlank() && chainId.length <= 64) { "Cosmos chainId 非法" }
        require(accountNumber >= 0) { "Cosmos 账户编号非法" }
        require(sequence >= 0) { "Cosmos sequence 非法" }
        require(gasLimit > 0) { "Cosmos gas 必须大于零" }
        require(feeAmount.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 手续费非法" }
        require(memo.length <= 256) { "Cosmos memo 过长" }
        require(publicKey.size == 33) { "Cosmos 公钥必须为压缩 33 字节" }
        val any = Writer().apply {
            string(1, messageType)
            bytes(2, messageBytes)
        }.toByteArray()
        val body = Writer().apply {
            bytes(1, any)
            if (memo.isNotEmpty()) string(2, memo)
        }.toByteArray()
        val authInfo = Writer().apply {
            bytes(1, signerInfo(sequence, publicKey))
            bytes(2, fee(feeDenom, feeAmount, gasLimit))
        }.toByteArray()
        val review = inspect(body, authInfo, chainId, accountNumber)
        return CosmosUnsigned(body, authInfo, review)
    }

    /** 解码并核对 TxBody 与 AuthInfo；字段缺失、重复或未知即拒绝。 */
    fun inspect(body: ByteArray, authInfo: ByteArray, chainId: String, accountNumber: Long): CosmosReview {
        require(chainId.isNotBlank() && chainId.length <= 64) { "Cosmos chainId 非法" }
        require(accountNumber >= 0) { "Cosmos 账户编号非法" }

        var messages: List<AnyMessage> = emptyList()
        var memo = ""
        var timeoutHeight = 0L
        var bodyMessagesSeen = false
        var bodyMemoSeen = false
        var bodyTimeoutSeen = false
        Reader(body).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && !bodyMessagesSeen) { "Cosmos 消息字段重复" }
                    bodyMessagesSeen = true
                    messages = messages + parseAny(reader.readBytes())
                }
                2 -> {
                    require(wire == 2 && !bodyMemoSeen) { "Cosmos memo 字段重复" }
                    bodyMemoSeen = true
                    memo = reader.readString()
                }
                3 -> {
                    require(wire == 0 && !bodyTimeoutSeen) { "Cosmos 超时字段重复" }
                    bodyTimeoutSeen = true
                    timeoutHeight = reader.readVarint()
                }
                else -> throw IllegalArgumentException("Cosmos 交易含未知字段 $field")
            }
        }
        require(messages.size == 1) { "Cosmos 仅支持单条消息" }
        val message = messages.first()
        val kind = MESSAGE_KINDS[message.typeUrl]
            ?: throw IllegalArgumentException("Cosmos 消息类型 ${message.typeUrl} 未支持，禁止签名")
        require(memo.length <= 256) { "Cosmos memo 过长" }
        require(timeoutHeight >= 0) { "Cosmos 超时高度非法" }

        var signerInfos = 0
        var signer: Signer? = null
        var feeValue: FeeValue? = null
        var signerSeen = false
        var feeSeen = false
        Reader(authInfo).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && !signerSeen) { "Cosmos 签名者字段重复" }
                    signerSeen = true
                    signer = parseSignerInfo(reader.readBytes())
                    signerInfos++
                }
                2 -> {
                    require(wire == 2 && !feeSeen) { "Cosmos 手续费字段重复" }
                    feeSeen = true
                    feeValue = parseFee(reader.readBytes())
                }
                else -> throw IllegalArgumentException("Cosmos 认证信息含未知字段 $field")
            }
        }
        require(signerInfos == 1) { "Cosmos 仅支持单个签名者" }
        val signerValue = signer ?: throw IllegalArgumentException("Cosmos 签名者缺失")
        val fee = feeValue ?: throw IllegalArgumentException("Cosmos 手续费缺失")
        require(signerValue.mode == 1) { "Cosmos 仅支持 SIGN_MODE_DIRECT" }
        require(signerValue.publicKey.size == 33) { "Cosmos 公钥必须为压缩 33 字节" }
        require(signerValue.sequence >= 0) { "Cosmos sequence 非法" }
        require(fee.gasLimit > 0) { "Cosmos gas 必须大于零" }
        require(fee.amountValue.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 手续费非法" }
        require(fee.denom.matches(DENOM)) { "Cosmos 手续费 denom 非法" }

        val review = when (kind) {
            "bank_send" -> parseBankSend(message.value, fee)
            "delegate", "undelegate" -> parseStake(kind, message.value, fee)
            "redelegate" -> parseRedelegate(message.value, fee)
            "withdraw_reward" -> parseWithdrawReward(message.value, fee)
            "vote" -> parseVote(message.value, fee)
            "deposit" -> parseDeposit(message.value, fee)
            "ibc_transfer" -> parseIbcTransfer(message.value, fee)
            else -> throw IllegalArgumentException("Cosmos 消息类型未支持")
        }

        return CosmosReview(
            chainId = chainId,
            accountNumber = accountNumber,
            from = review.from,
            to = review.to,
            denom = review.denom,
            amount = review.amount,
            feeDenom = fee.denom,
            feeAmount = fee.amountValue,
            gasLimit = fee.gasLimit,
            sequence = signerValue.sequence,
            memo = memo,
            timeoutHeight = timeoutHeight,
            publicKeyHex = Hashes.bytesToHex(signerValue.publicKey),
            messageKind = kind,
            validator = review.validator,
            srcValidator = review.srcValidator,
            proposalId = review.proposalId,
            voteOption = review.voteOption,
            sourcePort = review.sourcePort,
            sourceChannel = review.sourceChannel,
            timeoutTimestamp = review.timeoutTimestamp
        )
    }

    /** 生成签名并返回 TxRaw 的 Base64。 */
    fun sign(
        body: ByteArray,
        authInfo: ByteArray,
        chainId: String,
        accountNumber: Long,
        privateKey: ByteArray
    ): String {
        val signDoc = Writer().apply {
            bytes(1, body)
            bytes(2, authInfo)
            string(3, chainId)
            if (accountNumber != 0L) uint(4, accountNumber)
        }.toByteArray()
        val digest = Hashes.sha256(signDoc)
        val signature = Secp256k1.signDigest(privateKey, digest)
        val txRaw = Writer().apply {
            bytes(1, body)
            bytes(2, authInfo)
            bytes(3, signature)
        }.toByteArray()
        return Base64Codec.encode(txRaw)
    }

    /** 交易哈希：SHA-256(TxRaw)，大写十六进制。 */
    fun transactionHash(txRawBase64: String): String {
        val digest = Hashes.sha256(Base64Codec.decode(txRawBase64))
        return Hashes.bytesToHex(digest).uppercase()
    }

    /** 计算签名摘要，供测试互验。 */
    fun signDocDigest(body: ByteArray, authInfo: ByteArray, chainId: String, accountNumber: Long): ByteArray {
        val signDoc = Writer().apply {
            bytes(1, body)
            bytes(2, authInfo)
            string(3, chainId)
            if (accountNumber != 0L) uint(4, accountNumber)
        }.toByteArray()
        return Hashes.sha256(signDoc)
    }

    private fun validateAddress(address: String) {
        val decoded = Bech32.decode(address)
        require(decoded.variant == Bech32.Variant.BECH32) { "Cosmos 地址必须使用 Bech32" }
        require(decoded.hrp == HRP) { "Cosmos 地址前缀必须为 $HRP" }
        require(decoded.data.size == 20) { "Cosmos 地址长度非法" }
    }

    private fun coin(denom: String, amount: String): ByteArray = Writer().apply {
        string(1, denom)
        string(2, amount)
    }.toByteArray()

    private fun signerInfo(sequence: Long, publicKey: ByteArray): ByteArray {
        val pubKeyAny = Writer().apply {
            string(1, PUBKEY_TYPE)
            bytes(2, Writer().apply { bytes(1, publicKey) }.toByteArray())
        }.toByteArray()
        val modeInfo = Writer().apply {
            bytes(1, Writer().apply { uint(1, 1) }.toByteArray())
        }.toByteArray()
        return Writer().apply {
            bytes(1, pubKeyAny)
            bytes(2, modeInfo)
            if (sequence != 0L) uint(3, sequence)
        }.toByteArray()
    }

    private fun fee(denom: String, amount: String, gasLimit: Long): ByteArray = Writer().apply {
        bytes(1, coin(denom, amount))
        uint(2, gasLimit)
    }.toByteArray()

    private data class AnyMessage(val typeUrl: String, val value: ByteArray)

    private data class SendValue(val from: String, val to: String, val denom: String, val amount: String)

    private data class Signer(val publicKey: ByteArray, val mode: Int, val sequence: Long)

    private data class FeeValue(val denom: String, val amountValue: String, val gasLimit: Long)

    private fun parseAny(data: ByteArray): AnyMessage {
        var typeUrl: String? = null
        var value: ByteArray? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && typeUrl == null) { "Cosmos Any 字段重复" }
                    typeUrl = reader.readString()
                }
                2 -> {
                    require(wire == 2 && value == null) { "Cosmos Any 值重复" }
                    value = reader.readBytes()
                }
                else -> throw IllegalArgumentException("Cosmos Any 含未知字段 $field")
            }
        }
        return AnyMessage(
            typeUrl ?: throw IllegalArgumentException("Cosmos Any 缺少类型"),
            value ?: throw IllegalArgumentException("Cosmos Any 缺少数据")
        )
    }

    private fun parseMsgSend(data: ByteArray): SendValue {
        var from: String? = null
        var to: String? = null
        var coins: List<Pair<String, String>> = emptyList()
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && from == null) { "Cosmos 发送方重复" }
                    from = reader.readString()
                }
                2 -> {
                    require(wire == 2 && to == null) { "Cosmos 接收方重复" }
                    to = reader.readString()
                }
                3 -> {
                    require(wire == 2) { "Cosmos 金额字段类型非法" }
                    coins = coins + parseCoin(reader.readBytes())
                }
                else -> throw IllegalArgumentException("Cosmos MsgSend 含未知字段 $field")
            }
        }
        require(coins.size == 1) { "Cosmos 仅支持单币种转账" }
        return SendValue(
            from ?: throw IllegalArgumentException("Cosmos 发送方缺失"),
            to ?: throw IllegalArgumentException("Cosmos 接收方缺失"),
            coins[0].first,
            coins[0].second
        )
    }

    /** 各消息类型的公共投影，供 inspect 汇总。 */
    private data class MsgProjection(
        val from: String,
        val to: String = "",
        val denom: String = "",
        val amount: String = "",
        val validator: String = "",
        val srcValidator: String = "",
        val proposalId: Long = 0,
        val voteOption: String = "",
        val sourcePort: String = "",
        val sourceChannel: String = "",
        val timeoutTimestamp: Long = 0
    )

    private fun parseBankSend(data: ByteArray, fee: FeeValue): MsgProjection {
        val send = parseMsgSend(data)
        require(send.amount.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 转账金额非法" }
        require(fee.denom == send.denom) { "Cosmos 手续费币种与转账不一致" }
        validateAddress(send.from)
        validateAddress(send.to)
        require(send.from != send.to) { "Cosmos 发送方与接收方不能相同" }
        require(send.denom.matches(DENOM)) { "Cosmos denom 非法" }
        return MsgProjection(from = send.from, to = send.to, denom = send.denom, amount = send.amount)
    }

    /** MsgDelegate / MsgUndelegate：delegator(1)、validator(2)、amount(3)。 */
    private fun parseStake(kind: String, data: ByteArray, fee: FeeValue): MsgProjection {
        var delegator: String? = null
        var validator: String? = null
        var coin: Pair<String, String>? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && delegator == null) { "Cosmos 委托人字段重复" }
                    delegator = reader.readString()
                }
                2 -> {
                    require(wire == 2 && validator == null) { "Cosmos 验证人字段重复" }
                    validator = reader.readString()
                }
                3 -> {
                    require(wire == 2 && coin == null) { "Cosmos 质押金额重复" }
                    coin = parseCoin(reader.readBytes())
                }
                else -> throw IllegalArgumentException("Cosmos 质押消息含未知字段 $field")
            }
        }
        val value = coin ?: throw IllegalArgumentException("Cosmos 质押金额缺失")
        require(value.second.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 质押金额非法" }
        require(value.first.matches(DENOM)) { "Cosmos denom 非法" }
        val delegatorValue = delegator ?: throw IllegalArgumentException("Cosmos 委托人缺失")
        val validatorValue = validator ?: throw IllegalArgumentException("Cosmos 验证人缺失")
        validateAddress(delegatorValue)
        validateValidator(validatorValue)
        return MsgProjection(
            from = delegatorValue,
            denom = value.first,
            amount = value.second,
            validator = validatorValue
        )
    }

    /** MsgBeginRedelegate：delegator(1)、src(2)、dst(3)、amount(4)。 */
    private fun parseRedelegate(data: ByteArray, fee: FeeValue): MsgProjection {
        var delegator: String? = null
        var src: String? = null
        var dst: String? = null
        var coin: Pair<String, String>? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && delegator == null) { "Cosmos 委托人字段重复" }
                    delegator = reader.readString()
                }
                2 -> {
                    require(wire == 2 && src == null) { "Cosmos 源验证人重复" }
                    src = reader.readString()
                }
                3 -> {
                    require(wire == 2 && dst == null) { "Cosmos 目标验证人重复" }
                    dst = reader.readString()
                }
                4 -> {
                    require(wire == 2 && coin == null) { "Cosmos 再委托金额重复" }
                    coin = parseCoin(reader.readBytes())
                }
                else -> throw IllegalArgumentException("Cosmos 再委托消息含未知字段 $field")
            }
        }
        val value = coin ?: throw IllegalArgumentException("Cosmos 再委托金额缺失")
        require(value.second.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 再委托金额非法" }
        require(value.first.matches(DENOM)) { "Cosmos denom 非法" }
        val delegatorValue = delegator ?: throw IllegalArgumentException("Cosmos 委托人缺失")
        val srcValue = src ?: throw IllegalArgumentException("Cosmos 源验证人缺失")
        val dstValue = dst ?: throw IllegalArgumentException("Cosmos 目标验证人缺失")
        validateAddress(delegatorValue)
        validateValidator(srcValue)
        validateValidator(dstValue)
        require(srcValue != dstValue) { "Cosmos 源与目标验证人不能相同" }
        return MsgProjection(
            from = delegatorValue,
            denom = value.first,
            amount = value.second,
            srcValidator = srcValue,
            validator = dstValue
        )
    }

    /** MsgWithdrawDelegatorReward：delegator(1)、validator(2)；无金额字段。 */
    private fun parseWithdrawReward(data: ByteArray, fee: FeeValue): MsgProjection {
        var delegator: String? = null
        var validator: String? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && delegator == null) { "Cosmos 委托人字段重复" }
                    delegator = reader.readString()
                }
                2 -> {
                    require(wire == 2 && validator == null) { "Cosmos 验证人字段重复" }
                    validator = reader.readString()
                }
                else -> throw IllegalArgumentException("Cosmos 领取奖励消息含未知字段 $field")
            }
        }
        val delegatorValue = delegator ?: throw IllegalArgumentException("Cosmos 委托人缺失")
        val validatorValue = validator ?: throw IllegalArgumentException("Cosmos 验证人缺失")
        validateAddress(delegatorValue)
        validateValidator(validatorValue)
        return MsgProjection(from = delegatorValue, validator = validatorValue)
    }

    /** MsgVote：proposal_id(1)、voter(2)、option(3)。 */
    private fun parseVote(data: ByteArray, fee: FeeValue): MsgProjection {
        var proposalId = 0L
        var voter: String? = null
        var option = 0L
        var proposalSeen = false
        var optionSeen = false
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 0 && !proposalSeen) { "Cosmos 提案编号重复" }
                    proposalSeen = true
                    proposalId = reader.readVarint()
                }
                2 -> {
                    require(wire == 2 && voter == null) { "Cosmos 投票人重复" }
                    voter = reader.readString()
                }
                3 -> {
                    require(wire == 0 && !optionSeen) { "Cosmos 投票选项重复" }
                    optionSeen = true
                    option = reader.readVarint()
                }
                else -> throw IllegalArgumentException("Cosmos 投票消息含未知字段 $field")
            }
        }
        require(proposalId > 0) { "Cosmos 提案编号非法" }
        val voterValue = voter ?: throw IllegalArgumentException("Cosmos 投票人缺失")
        validateAddress(voterValue)
        val optionName = when (option) {
            1L -> "YES"
            2L -> "ABSTAIN"
            3L -> "NO"
            4L -> "NO_WITH_VETO"
            else -> throw IllegalArgumentException("Cosmos 投票选项非法")
        }
        return MsgProjection(
            from = voterValue,
            proposalId = proposalId,
            voteOption = optionName
        )
    }

    /** MsgDeposit：proposal_id(1)、depositor(2)、amount(3)。 */
    private fun parseDeposit(data: ByteArray, fee: FeeValue): MsgProjection {
        var proposalId = 0L
        var depositor: String? = null
        var coin: Pair<String, String>? = null
        var proposalSeen = false
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 0 && !proposalSeen) { "Cosmos 提案编号重复" }
                    proposalSeen = true
                    proposalId = reader.readVarint()
                }
                2 -> {
                    require(wire == 2 && depositor == null) { "Cosmos 存款人重复" }
                    depositor = reader.readString()
                }
                3 -> {
                    require(wire == 2 && coin == null) { "Cosmos 存款金额重复" }
                    coin = parseCoin(reader.readBytes())
                }
                else -> throw IllegalArgumentException("Cosmos 存款消息含未知字段 $field")
            }
        }
        require(proposalId > 0) { "Cosmos 提案编号非法" }
        val value = coin ?: throw IllegalArgumentException("Cosmos 存款金额缺失")
        require(value.second.toLongOrNull()?.let { it > 0 } == true) { "Cosmos 存款金额非法" }
        require(value.first.matches(DENOM)) { "Cosmos denom 非法" }
        val depositorValue = depositor ?: throw IllegalArgumentException("Cosmos 存款人缺失")
        validateAddress(depositorValue)
        return MsgProjection(
            from = depositorValue,
            denom = value.first,
            amount = value.second,
            proposalId = proposalId
        )
    }

    /** MsgTransfer：source_port(1)、source_channel(2)、token(3)、sender(4)、receiver(5)、timeout(6)。 */
    private fun parseIbcTransfer(data: ByteArray, fee: FeeValue): MsgProjection {
        var sourcePort: String? = null
        var sourceChannel: String? = null
        var coin: Pair<String, String>? = null
        var sender: String? = null
        var receiver: String? = null
        var timeout = 0L
        var timeoutSeen = false
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && sourcePort == null) { "Cosmos IBC 端口重复" }
                    sourcePort = reader.readString()
                }
                2 -> {
                    require(wire == 2 && sourceChannel == null) { "Cosmos IBC 通道重复" }
                    sourceChannel = reader.readString()
                }
                3 -> {
                    require(wire == 2 && coin == null) { "Cosmos IBC 金额重复" }
                    coin = parseCoin(reader.readBytes())
                }
                4 -> {
                    require(wire == 2 && sender == null) { "Cosmos IBC 发送方重复" }
                    sender = reader.readString()
                }
                5 -> {
                    require(wire == 2 && receiver == null) { "Cosmos IBC 接收方重复" }
                    receiver = reader.readString()
                }
                6 -> {
                    require(wire == 0 && !timeoutSeen) { "Cosmos IBC 超时重复" }
                    timeoutSeen = true
                    timeout = reader.readVarint()
                }
                else -> throw IllegalArgumentException("Cosmos IBC 转账含未知字段 $field")
            }
        }
        val value = coin ?: throw IllegalArgumentException("Cosmos IBC 金额缺失")
        require(value.second.toLongOrNull()?.let { it > 0 } == true) { "Cosmos IBC 金额非法" }
        require(value.first.matches(DENOM)) { "Cosmos IBC denom 非法" }
        val senderValue = sender ?: throw IllegalArgumentException("Cosmos IBC 发送方缺失")
        val receiverValue = receiver ?: throw IllegalArgumentException("Cosmos IBC 接收方缺失")
        validateAddress(senderValue)
        require(receiverValue.isNotBlank() && receiverValue.length <= 128) {
            "Cosmos IBC 接收方非法"
        }
        require(timeout > 0) { "Cosmos IBC 必须携带超时时间戳" }
        return MsgProjection(
            from = senderValue,
            to = receiverValue,
            denom = value.first,
            amount = value.second,
            sourcePort = sourcePort ?: throw IllegalArgumentException("Cosmos IBC 端口缺失"),
            sourceChannel = sourceChannel ?: throw IllegalArgumentException("Cosmos IBC 通道缺失"),
            timeoutTimestamp = timeout
        )
    }

    private fun validateValidator(address: String) {
        val decoded = Bech32.decode(address)
        require(decoded.variant == Bech32.Variant.BECH32) { "Cosmos 地址必须使用 Bech32" }
        require(decoded.hrp == VALOPER_HRP) { "Cosmos 验证人地址前缀必须为 $VALOPER_HRP" }
        require(decoded.data.size == 20) { "Cosmos 验证人地址长度非法" }
    }

    private fun parseCoin(data: ByteArray): Pair<String, String> {
        var denom: String? = null
        var amount: String? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && denom == null) { "Cosmos denom 重复" }
                    denom = reader.readString()
                }
                2 -> {
                    require(wire == 2 && amount == null) { "Cosmos 金额重复" }
                    amount = reader.readString()
                }
                else -> throw IllegalArgumentException("Cosmos Coin 含未知字段 $field")
            }
        }
        return (denom ?: throw IllegalArgumentException("Cosmos denom 缺失")) to
            (amount ?: throw IllegalArgumentException("Cosmos 金额缺失"))
    }

    private fun parseSignerInfo(data: ByteArray): Signer {
        var pubKey: ByteArray? = null
        var mode: Int? = null
        var sequence = 0L
        var sequenceSeen = false
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2 && pubKey == null) { "Cosmos 公钥重复" }
                    val any = parseAny(reader.readBytes())
                    require(any.typeUrl == PUBKEY_TYPE) { "Cosmos 公钥类型非法" }
                    pubKey = parsePubKey(any.value)
                }
                2 -> {
                    require(wire == 2 && mode == null) { "Cosmos 签名模式重复" }
                    mode = parseModeInfo(reader.readBytes())
                }
                3 -> {
                    require(wire == 0 && !sequenceSeen) { "Cosmos sequence 重复" }
                    sequenceSeen = true
                    sequence = reader.readVarint()
                }
                else -> throw IllegalArgumentException("Cosmos SignerInfo 含未知字段 $field")
            }
        }
        return Signer(
            pubKey ?: throw IllegalArgumentException("Cosmos 公钥缺失"),
            mode ?: throw IllegalArgumentException("Cosmos 签名模式缺失"),
            sequence
        )
    }

    private fun parsePubKey(data: ByteArray): ByteArray {
        var key: ByteArray? = null
        Reader(data).forEach { field, wire, reader ->
            require(field == 1 && wire == 2 && key == null) { "Cosmos PubKey 字段非法" }
            key = reader.readBytes()
        }
        return key ?: throw IllegalArgumentException("Cosmos 公钥数据缺失")
    }

    private fun parseModeInfo(data: ByteArray): Int {
        var mode: Int? = null
        Reader(data).forEach { field, wire, reader ->
            require(field == 1 && wire == 2 && mode == null) { "Cosmos ModeInfo 字段非法" }
            val single = reader.readBytes()
            Reader(single).forEach { innerField, innerWire, inner ->
                require(innerField == 1 && innerWire == 0 && mode == null) {
                    "Cosmos Single 模式字段非法"
                }
                mode = inner.readVarint().toInt()
            }
        }
        return mode ?: throw IllegalArgumentException("Cosmos 签名模式缺失")
    }

    private fun parseFee(data: ByteArray): FeeValue {
        var denom: String? = null
        var amount: String? = null
        var gas: Long? = null
        Reader(data).forEach { field, wire, reader ->
            when (field) {
                1 -> {
                    require(wire == 2) { "Cosmos 手续费字段类型非法" }
                    val coin = parseCoin(reader.readBytes())
                    require(denom == null) { "Cosmos 手续费币种重复" }
                    denom = coin.first
                    amount = coin.second
                }
                2 -> {
                    require(wire == 0 && gas == null) { "Cosmos gas 重复" }
                    gas = reader.readVarint()
                }
                3, 4 -> throw IllegalArgumentException("Cosmos 不支持代付手续费")
                else -> throw IllegalArgumentException("Cosmos Fee 含未知字段 $field")
            }
        }
        return FeeValue(
            denom ?: throw IllegalArgumentException("Cosmos 手续费币种缺失"),
            amount ?: throw IllegalArgumentException("Cosmos 手续费金额缺失"),
            gas ?: throw IllegalArgumentException("Cosmos gas 缺失")
        )
    }

    private val DENOM = Regex("^[a-zA-Z][a-zA-Z0-9/:._-]{1,127}$")

    private class Writer {

        private val out = ByteArrayOutputStream()

        fun varint(value: Long) {
            require(value >= 0) { "varint 不接受负数" }
            var remaining = value
            while (remaining and 0x7f.inv().toLong() != 0L) {
                out.write(((remaining and 0x7f) or 0x80).toInt())
                remaining = remaining ushr 7
            }
            out.write(remaining.toInt())
        }

        fun tag(field: Int, wire: Int) {
            varint(((field shl 3) or wire).toLong())
        }

        fun bytes(field: Int, value: ByteArray) {
            tag(field, 2)
            varint(value.size.toLong())
            out.write(value)
        }

        fun string(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))

        fun uint(field: Int, value: Long) {
            tag(field, 0)
            varint(value)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class Reader(private val data: ByteArray) {

        private var position = 0

        fun forEach(block: (Int, Int, Reader) -> Unit) {
            while (position < data.size) {
                val key = readVarint()
                val field = (key ushr 3).toInt()
                val wire = (key and 7).toInt()
                require(field > 0) { "Cosmos protobuf 字段编号非法" }
                require(wire == 0 || wire == 2) { "Cosmos protobuf 线型非法" }
                block(field, wire, this)
            }
        }

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(shift <= 63) { "Cosmos protobuf varint 过长" }
                val byte = readByte()
                if (shift == 63 && byte > 1) throw IllegalArgumentException("Cosmos protobuf varint 溢出")
                result = result or ((byte.toLong() and 0x7f) shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
        }

        fun readString(): String {
            val bytes = readBytes()
            val text = String(bytes, Charsets.UTF_8)
            require(text.toByteArray(Charsets.UTF_8).contentEquals(bytes)) { "Cosmos 字符串编码非法" }
            return text
        }

        fun readBytes(): ByteArray {
            val length = readVarint()
            require(length in 0..(data.size - position).toLong()) { "Cosmos protobuf 长度非法" }
            val end = position + length.toInt()
            return data.copyOfRange(position, end).also { position = end }
        }

        private fun readByte(): Int {
            require(position < data.size) { "Cosmos protobuf 数据截断" }
            return data[position++].toInt() and 0xff
        }
    }
}
