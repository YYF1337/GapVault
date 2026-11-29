package org.gapvault.core.xrp

import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Hashes
import org.gapvault.core.evm.Secp256k1
import java.io.ByteArrayOutputStream
import java.math.BigDecimal

/** XRP Payment 参数。 */
data class XrpPayment(
    val account: String,
    val destination: String,
    val amountDrops: Long,
    val feeDrops: Long,
    val sequence: Long,
    val lastLedgerSequence: Long,
    val destinationTag: Long? = null
)

/** 冷端核对结果。 */
data class XrpReview(
    val account: String,
    val destination: String,
    val amountDrops: Long,
    val feeDrops: Long,
    val sequence: Long,
    val lastLedgerSequence: Long,
    val destinationTag: Long?
)

/** XRPL 交易类型编号。 */
internal object XrpTxType {
    const val PAYMENT = 0
    const val ESCROW_CREATE = 1
    const val ESCROW_FINISH = 2
    const val ESCROW_CANCEL = 3
    const val TRUST_SET = 20
    const val NFT_ACCEPT_OFFER = 25
}

/**
 * 通用 XRP 交易请求；[type] 为 Payment / TrustSet / NFTokenAcceptOffer /
 * EscrowCreate / EscrowFinish / EscrowCancel。
 */
data class XrpTxRequest(
    val type: String,
    val account: String,
    val feeDrops: Long,
    val sequence: Long,
    val lastLedgerSequence: Long,
    val destination: String? = null,
    val amountDrops: Long? = null,
    val destinationTag: Long? = null,
    /** TrustSet 信任线：币种码（3 字符或 40 位 hex）、发行方与上限。 */
    val limitCurrency: String? = null,
    val limitIssuer: String? = null,
    val limitValue: String? = null,
    /** NFTokenAcceptOffer：报价哈希与方向。 */
    val offerIndex: String? = null,
    val sellOffer: Boolean = false,
    /** EscrowFinish / EscrowCancel：托管创建者与创建交易序号。 */
    val escrowOwner: String? = null,
    val escrowSequence: Long? = null,
    /** EscrowCreate：解锁时间（账本秒）。 */
    val finishAfter: Long? = null
)

/** 通用交易核对结果；仅填充与交易类型相关的字段。 */
data class XrpTxReview(
    val type: String,
    val account: String,
    val feeDrops: Long,
    val sequence: Long,
    val lastLedgerSequence: Long,
    val destination: String?,
    val amountDrops: Long?,
    val destinationTag: Long?,
    val limitCurrency: String?,
    val limitIssuer: String?,
    val limitValue: String?,
    val offerIndex: String?,
    val sellOffer: Boolean,
    val escrowOwner: String?,
    val escrowSequence: Long?,
    val finishAfter: Long?
)

/**
 * XRP 交易二进制序列化与 secp256k1 签名。
 *
 * 支持原生转账、信任线设置、NFT 报价接受与托管创建/执行/取消；
 * 涉及嵌套数组或哈希条件的高级交易暂不支持。
 */
object XrpTransaction {

    private const val MAX_DROPS = 100_000_000_000_000_000L
    private const val MAX_FEE_DROPS = 1_000_000_000L

    private val TYPE_IDS = mapOf(
        "Payment" to XrpTxType.PAYMENT,
        "EscrowCreate" to XrpTxType.ESCROW_CREATE,
        "EscrowFinish" to XrpTxType.ESCROW_FINISH,
        "EscrowCancel" to XrpTxType.ESCROW_CANCEL,
        "TrustSet" to XrpTxType.TRUST_SET,
        "NFTokenAcceptOffer" to XrpTxType.NFT_ACCEPT_OFFER
    )

    /** 校验字段并返回核对结果。 */
    fun review(payment: XrpPayment): XrpReview {
        val accountId = accountId(payment.account)
        accountId(payment.destination)
        require(payment.amountDrops in 1..MAX_DROPS) { "XRP 金额超出范围" }
        require(payment.feeDrops in 1..MAX_FEE_DROPS) { "XRP 手续费超出范围" }
        require(payment.sequence in 0..0xFFFFFFFFL) { "XRP Sequence 超出范围" }
        require(payment.lastLedgerSequence in 0..0xFFFFFFFFL) {
            "XRP LastLedgerSequence 超出范围"
        }
        payment.destinationTag?.let {
            require(it in 0..0xFFFFFFFFL) { "XRP 目的标签超出范围" }
        }
        require(payment.account != payment.destination) { "XRP 发送方与接收方不能相同" }
        return XrpReview(
            payment.account,
            payment.destination,
            payment.amountDrops,
            payment.feeDrops,
            payment.sequence,
            payment.lastLedgerSequence,
            payment.destinationTag
        )
    }

    /** 通用交易校验。 */
    fun review(tx: XrpTxRequest): XrpTxReview {
        val typeId = TYPE_IDS[tx.type]
            ?: throw IllegalArgumentException("XRP 交易类型 ${tx.type} 未支持")
        accountId(tx.account)
        require(tx.feeDrops in 1..MAX_FEE_DROPS) { "XRP 手续费超出范围" }
        require(tx.sequence in 0..0xFFFFFFFFL) { "XRP Sequence 超出范围" }
        require(tx.lastLedgerSequence in 0..0xFFFFFFFFL) { "XRP LastLedgerSequence 超出范围" }
        when (tx.type) {
            "Payment" -> {
                val destination = requireField(tx.destination, "接收方")
                val amount = requireField(tx.amountDrops, "金额")
                require(amount in 1..MAX_DROPS) { "XRP 金额超出范围" }
                accountId(destination)
                require(tx.account != destination) { "XRP 发送方与接收方不能相同" }
                tx.destinationTag?.let {
                    require(it in 0..0xFFFFFFFFL) { "XRP 目的标签超出范围" }
                }
            }
            "TrustSet" -> {
                val currency = requireField(tx.limitCurrency, "信任币种")
                val issuer = requireField(tx.limitIssuer, "信任发行方")
                val value = requireField(tx.limitValue, "信任上限")
                requireValidCurrency(currency)
                accountId(issuer)
                require(issuer != tx.account) { "XRP 信任发行方不能是自己" }
                require(BigDecimal(value).signum() >= 0) { "XRP 信任上限非法" }
                encodeRippleAmount(value, currency, issuer)
            }
            "NFTokenAcceptOffer" -> {
                val offer = requireField(tx.offerIndex, "报价哈希")
                require(offer.length == 64 && offer.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                    "XRP 报价哈希必须为 256 位十六进制"
                }
            }
            "EscrowCreate" -> {
                val destination = requireField(tx.destination, "托管接收方")
                val amount = requireField(tx.amountDrops, "托管金额")
                require(amount in 1..MAX_DROPS) { "XRP 金额超出范围" }
                accountId(destination)
                require(tx.account != destination) { "XRP 发送方与接收方不能相同" }
                val finishAfter = requireField(tx.finishAfter, "解锁时间")
                require(finishAfter > 0) { "XRP 解锁时间非法" }
            }
            "EscrowFinish", "EscrowCancel" -> {
                val owner = requireField(tx.escrowOwner, "托管所有者")
                val sequence = requireField(tx.escrowSequence, "托管序号")
                accountId(owner)
                require(sequence in 1..0xFFFFFFFFL) { "XRP 托管序号非法" }
            }
        }
        return XrpTxReview(
            type = tx.type,
            account = tx.account,
            feeDrops = tx.feeDrops,
            sequence = tx.sequence,
            lastLedgerSequence = tx.lastLedgerSequence,
            destination = tx.destination,
            amountDrops = tx.amountDrops,
            destinationTag = tx.destinationTag,
            limitCurrency = tx.limitCurrency,
            limitIssuer = tx.limitIssuer,
            limitValue = tx.limitValue,
            offerIndex = tx.offerIndex,
            sellOffer = tx.sellOffer,
            escrowOwner = tx.escrowOwner,
            escrowSequence = tx.escrowSequence,
            finishAfter = tx.finishAfter
        )
    }

    /** 签名并返回 tx_blob 十六进制。 */
    fun sign(payment: XrpPayment, privateKey: ByteArray, compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "XRP 公钥必须为压缩 33 字节" }
        review(payment)
        val unsigned = encodePayment(payment, compressedPublicKey, null)
        val digest = Hashes.sha512Half(STX_PREFIX + unsigned)
        val signature = Secp256k1.signDigest(privateKey, digest, der = true)
        return Hashes.bytesToHex(encodePayment(payment, compressedPublicKey, signature))
    }

    /** 通用交易签名，返回 tx_blob 十六进制。 */
    fun sign(tx: XrpTxRequest, privateKey: ByteArray, compressedPublicKey: ByteArray): String {
        require(compressedPublicKey.size == 33) { "XRP 公钥必须为压缩 33 字节" }
        review(tx)
        val unsigned = encodeTransaction(tx, compressedPublicKey, null)
        val digest = Hashes.sha512Half(STX_PREFIX + unsigned)
        val signature = Secp256k1.signDigest(privateKey, digest, der = true)
        return Hashes.bytesToHex(encodeTransaction(tx, compressedPublicKey, signature))
    }

    /** 交易哈希：SHA-512Half("TXN\0" + tx_blob)。 */
    fun txHash(txBlobHex: String): String =
        Hashes.bytesToHex(Hashes.sha512Half(byteArrayOf(0x54, 0x58, 0x4E, 0x00) + Hashes.hexToBytes(txBlobHex)))

    /** 解码 Ripple 地址为 20 字节账户 ID。 */
    fun accountId(address: String): ByteArray {
        val payload = runCatching { Base58.decodeRippleCheck(address.trim()) }.getOrElse {
            throw IllegalArgumentException("XRP 地址编码非法")
        }
        require(payload.size == 21 && payload[0] == 0.toByte()) { "XRP 地址版本或长度非法" }
        return payload.copyOfRange(1, 21)
    }

    // ---- 序列化 ----

    private fun encodePayment(
        payment: XrpPayment,
        compressedPublicKey: ByteArray,
        signature: ByteArray?
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(header(1, 2))
        out.write(byteArrayOf(0x00, 0x00)) // Payment
        out.write(header(2, 2))
        out.write(uint32(FLAGS))
        out.write(header(2, 4))
        out.write(uint32(payment.sequence))
        payment.destinationTag?.let {
            out.write(header(2, 14))
            out.write(uint32(it))
        }
        if (payment.lastLedgerSequence > 0) {
            out.write(header(2, 27))
            out.write(uint32(payment.lastLedgerSequence))
        }
        out.write(header(6, 1))
        out.write(uint64(0x4000000000000000L or payment.amountDrops))
        out.write(header(6, 8))
        out.write(uint64(0x4000000000000000L or payment.feeDrops))
        out.write(header(7, 3))
        out.write(blob(compressedPublicKey))
        signature?.let {
            out.write(header(7, 4))
            out.write(blob(it))
        }
        out.write(header(8, 1))
        out.write(blob(accountId(payment.account)))
        out.write(header(8, 3))
        out.write(blob(accountId(payment.destination)))
        return out.toByteArray()
    }

    /** 按 XRPL canonical 排序编码非 Payment 交易。 */
    private fun encodeTransaction(
        tx: XrpTxRequest,
        compressedPublicKey: ByteArray,
        signature: ByteArray?
    ): ByteArray {
        val typeId = TYPE_IDS[tx.type]
            ?: throw IllegalArgumentException("XRP 交易类型未支持")
        val out = ByteArrayOutputStream()
        // (1,2) TransactionType
        out.write(header(1, 2))
        out.write(uint16(typeId))
        // (2,2) Flags
        out.write(header(2, 2))
        out.write(uint32(FLAGS))
        // (2,4) Sequence
        out.write(header(2, 4))
        out.write(uint32(tx.sequence))
        // (2,14) DestinationTag（Payment）
        if (tx.type == "Payment") {
            tx.destinationTag?.let {
                out.write(header(2, 14))
                out.write(uint32(it))
            }
        }
        // (2,21) FinishAfter（EscrowCreate）
        if (tx.type == "EscrowCreate") {
            tx.finishAfter?.let {
                out.write(header(2, 21))
                out.write(uint32(it))
            }
        }
        // (2,27) LastLedgerSequence
        if (tx.lastLedgerSequence > 0) {
            out.write(header(2, 27))
            out.write(uint32(tx.lastLedgerSequence))
        }
        // (6,1) Amount
        if (tx.type == "Payment" || tx.type == "EscrowCreate") {
            out.write(header(6, 1))
            out.write(uint64(0x4000000000000000L or requireField(tx.amountDrops, "金额")))
        }
        // (6,3) LimitAmount（TrustSet）
        if (tx.type == "TrustSet") {
            out.write(header(6, 3))
            out.write(
                encodeRippleAmount(
                    requireField(tx.limitValue, "信任上限"),
                    requireField(tx.limitCurrency, "信任币种"),
                    requireField(tx.limitIssuer, "信任发行方")
                )
            )
        }
        // (6,8) Fee
        out.write(header(6, 8))
        out.write(uint64(0x4000000000000000L or tx.feeDrops))
        // (7,3) SigningPubKey
        out.write(header(7, 3))
        out.write(blob(compressedPublicKey))
        // (7,4) TxnSignature
        signature?.let {
            out.write(header(7, 4))
            out.write(blob(it))
        }
        // (8,1) Account
        out.write(header(8, 1))
        out.write(blob(accountId(tx.account)))
        // (8,3) Destination
        if (tx.type == "Payment" || tx.type == "EscrowCreate") {
            out.write(header(8, 3))
            out.write(blob(accountId(requireField(tx.destination, "接收方"))))
        }
        // (8,9) Owner（EscrowFinish / EscrowCancel）
        if (tx.type == "EscrowFinish" || tx.type == "EscrowCancel") {
            out.write(header(8, 9))
            out.write(blob(accountId(requireField(tx.escrowOwner, "托管所有者"))))
        }
        // (2,4) OfferSequence（EscrowFinish / EscrowCancel，须排在 Owner 之前的 type 2 区）
        if (tx.type == "EscrowFinish" || tx.type == "EscrowCancel") {
            out.write(header(2, 4))
            out.write(uint32(requireField(tx.escrowSequence, "托管序号")))
        }
        // (8,17)/(8,18) NFTokenBuyOffer / NFTokenSellOffer
        if (tx.type == "NFTokenAcceptOffer") {
            out.write(header(8, if (tx.sellOffer) 18 else 17))
            out.write(blob(Hashes.hexToBytes(requireField(tx.offerIndex, "报价哈希"))))
        }
        return out.toByteArray()
    }

    /** XRPL 非原生金额编码：8 字节数量 + 20 字节币种 + 20 字节发行方。 */
    private fun encodeRippleAmount(valueText: String, currency: String, issuer: String): ByteArray {
        val value = encodeRippleValue(valueText)
        val currencyBytes = encodeCurrency(currency)
        val issuerBytes = accountId(issuer)
        return value + currencyBytes + issuerBytes
    }

    /** 8 字节规范化十进制编码：bit63=1、bit62=0、指数 9 位（偏置 97）、尾数 54 位。 */
    private fun encodeRippleValue(valueText: String): ByteArray {
        val decimal = runCatching { BigDecimal(valueText.trim()) }.getOrElse {
            throw IllegalArgumentException("XRP 金额数值非法")
        }
        if (decimal.signum() == 0) return ByteArray(8)
        require(decimal.signum() > 0) { "XRP 金额必须为正数" }
        var mantissa = decimal.unscaledValue().toString()
        var exponent = -decimal.scale()
        // 规范化为 1 位整数 + 9 位小数，共 10 位有效数字。
        mantissa = mantissa.trimStart('0')
        require(mantissa.length <= 16) { "XRP 金额有效数字过多" }
        while (mantissa.length < 10) {
            mantissa += "0"
            exponent -= 1
        }
        while (mantissa.length > 10) {
            if (mantissa.last() != '0') throw IllegalArgumentException("XRP 金额精度超出 10 位")
            mantissa = mantissa.dropLast(1)
            exponent += 1
        }
        val normalized = BigDecimal("${mantissa[0]}.${mantissa.substring(1)}")
        var e = exponent + mantissa.length - 1
        val significand = normalized.movePointRight(9).toBigInteger().toString()
        require(e in -96..80) { "XRP 金额指数超出范围" }
        val storedExponent = e + 97
        val mantissaValue = significand.toLong()
        require(mantissaValue in 1_000_000_000L..9_999_999_999L) { "XRP 金额尾数非法" }
        var bits = 0x4000000000000000L or
            (storedExponent.toLong() shl 54) or
            mantissaValue
        bits = bits or Long.MIN_VALUE // 非 XRP 标志
        return uint64(bits)
    }

    /** 币种编码：3 字符标准码或 40 位 hex 码，各 20 字节。 */
    private fun encodeCurrency(currency: String): ByteArray {
        val text = currency.trim()
        if (text.length == 3 && text.all { it.uppercaseChar() in 'A'..'Z' || it in '0'..'9' }) {
            val out = ByteArray(20)
            val code = text.uppercase().toByteArray(Charsets.US_ASCII)
            code.copyInto(out, 12)
            return out
        }
        require(text.length == 40 && text.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "XRP 币种码非法"
        }
        val out = ByteArray(20)
        out[0] = 0x01
        Hashes.hexToBytes(text).copyInto(out, 1)
        return out
    }

    private fun requireField(field: String?, label: String): String =
        field?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("XRP $label 缺失")

    private fun requireField(field: Long?, label: String): Long =
        field ?: throw IllegalArgumentException("XRP $label 缺失")

    private fun requireValidCurrency(currency: String) {
        encodeCurrency(currency)
    }

    private const val FLAGS = 0x80000000L

    private fun header(type: Int, field: Int): ByteArray =
        if (field < 16) {
            byteArrayOf(((type shl 4) or field).toByte())
        } else {
            byteArrayOf((type shl 4).toByte(), field.toByte())
        }

    private fun blob(data: ByteArray): ByteArray {
        val length = data.size
        val prefix = when {
            length <= 192 -> byteArrayOf(length.toByte())
            length <= 12480 -> {
                val value = length - 193
                byteArrayOf((193 + (value shr 8)).toByte(), (value and 0xFF).toByte())
            }
            else -> {
                val value = length - 12481
                byteArrayOf(
                    0xF1.toByte(),
                    (value shr 16).toByte(),
                    ((value shr 8) and 0xFF).toByte(),
                    (value and 0xFF).toByte()
                )
            }
        }
        return prefix + data
    }

    private fun uint16(value: Int): ByteArray = byteArrayOf(
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun uint32(value: Long): ByteArray = ByteArray(4) { index ->
        ((value ushr ((3 - index) * 8)) and 0xFF).toByte()
    }

    private fun uint64(value: Long): ByteArray = ByteArray(8) { index ->
        ((value ushr ((7 - index) * 8)) and 0xFF).toByte()
    }

    private val STX_PREFIX = byteArrayOf(0x53, 0x54, 0x58, 0x00)
}
