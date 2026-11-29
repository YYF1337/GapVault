package org.gapvault.core.btc

import org.bitcoindevkit.Address
import org.bitcoindevkit.Amount
import org.bitcoindevkit.Connection
import org.bitcoindevkit.Descriptor
import org.bitcoindevkit.FeeRate
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Psbt
import org.bitcoindevkit.SignOptions
import org.bitcoindevkit.Transaction
import org.bitcoindevkit.TxBuilder
import org.bitcoindevkit.UnconfirmedTx
import org.bitcoindevkit.Wallet
import org.gapvault.core.vault.BtcDerivation
import org.gapvault.core.vault.SeedMaterial

/**
 * 基于 BDK 的 BTC 单签钱包。
 *
 * [withSecret] 为 true 时用于冷端签名；false 时用于观察端构造 PSBT。
 */
class BtcSingleSigWallet private constructor(
    private val wallet: Wallet,
    val addressType: BtcAddressType,
    val network: BtcNetwork,
    val accountPath: String,
    val receiveDescriptor: String,
    val changeDescriptor: String
) : AutoCloseable {

    fun receiveAddress(index: Int): String = address(KeychainKind.EXTERNAL, index)

    fun changeAddress(index: Int): String = address(KeychainKind.INTERNAL, index)

    private fun address(kind: KeychainKind, index: Int): String =
        wallet.peekAddress(kind, index.toUInt()).address.toString()

    /** 构造未签名 PSBT。 */
    fun buildPsbt(recipient: String, amountSat: Long, feeRateSatPerVb: Long): String {
        val address = Address(recipient, network.bdk)
        val psbt = TxBuilder()
            .addRecipient(address.scriptPubkey(), Amount.fromSat(amountSat.toULong()))
            .feeRate(FeeRate.fromSatPerVb(feeRateSatPerVb.toULong()))
            .finish(wallet)
        return psbt.serialize()
    }

    fun review(psbtBase64: String): PsbtReview =
        PsbtReviewBuilder.build(wallet, null, network, psbtBase64, addressType)

    /** 注入未确认交易；用于观察端同步或测试环境。 */
    fun applyUnconfirmed(txHex: String) {
        val tx = Transaction(txHex.hexToUByteList())
        wallet.applyUnconfirmedTxs(
            listOf(UnconfirmedTx(tx, (System.currentTimeMillis() / 1000L).toULong()))
        )
    }

    fun sign(psbtBase64: String, acknowledgeRisks: Boolean = false): String {
        val review = review(psbtBase64)
        require(!review.requiresRiskAcknowledgment || acknowledgeRisks) {
            "交易存在风险项，需确认后签名"
        }
        val psbt = Psbt(psbtBase64)
        try {
            val before = psbt.serialize()
            wallet.sign(psbt, defaultSignOptions())
            val after = psbt.serialize()
            require(before != after) { "本机私钥未产生新签名" }
            return after
        } finally {
            psbt.close()
        }
    }

    override fun close() {
        wallet.close()
    }

    /** 完成签名并提取原始交易；用于观察端广播。 */
    fun finalizeAndExtract(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            val result = psbt.finalize()
            require(result.couldFinalize) { "PSBT 签名不足，无法完成" }
            val finalized = result.psbt
            try {
                return finalized.extractTx().serialize().toHex()
            } finally {
                finalized.close()
            }
        } finally {
            psbt.close()
        }
    }

    private fun defaultSignOptions(): SignOptions = SignOptions(
        trustWitnessUtxo = true,
        assumeHeight = 0u,
        allowAllSighashes = false,
        tryFinalize = false,
        signWithTapInternalKey = true,
        allowGrinding = false
    )

    companion object {

        fun create(
            material: SeedMaterial,
            network: BtcNetwork,
            addressType: BtcAddressType,
            account: Int = 0,
            withSecret: Boolean = false
        ): BtcSingleSigWallet {
            val path = BtcDerivation.singleSigAccountPath(network, addressType, account)
            val receive = descriptor(material, network, addressType, account, withSecret, change = false)
            val change = descriptor(material, network, addressType, account, withSecret, change = true)
            val connection = Connection(":memory:")
            val wallet = Wallet(
                Descriptor(receive, network.bdk),
                Descriptor(change, network.bdk),
                network.bdk,
                connection
            )
            return BtcSingleSigWallet(wallet, addressType, network, path, receive, change)
        }

        /** 从已保存的公钥描述符创建只读钱包，用于观察端与脚本归属匹配。 */
        fun createFromDescriptor(
            receiveDescriptor: String,
            changeDescriptor: String,
            network: BtcNetwork,
            addressType: BtcAddressType
        ): BtcSingleSigWallet {
            val connection = Connection(":memory:")
            val wallet = Wallet(
                Descriptor(receiveDescriptor, network.bdk),
                Descriptor(changeDescriptor, network.bdk),
                network.bdk,
                connection
            )
            return BtcSingleSigWallet(
                wallet,
                addressType,
                network,
                "",
                receiveDescriptor,
                changeDescriptor
            )
        }

        /** 生成单签描述符；观察端使用 withSecret=false。 */
        fun descriptor(
            material: SeedMaterial,
            network: BtcNetwork,
            addressType: BtcAddressType,
            account: Int = 0,
            withSecret: Boolean = false,
            change: Boolean = false
        ): String {
            val path = BtcDerivation.singleSigAccountPath(network, addressType, account)
            val expression = if (withSecret) {
                material.secretExpression(network, path)
            } else {
                material.publicExpression(network, path)
            }
            val key = "${normalize(expression)}/${if (change) 1 else 0}/*"
            val body = when (addressType) {
                BtcAddressType.LEGACY -> "pkh($key)"
                BtcAddressType.NESTED_SEGWIT -> "sh(wpkh($key))"
                BtcAddressType.NATIVE_SEGWIT -> "wpkh($key)"
                BtcAddressType.TAPROOT -> "tr($key)"
            }
            return "$body#${DescriptorChecksum.compute(body)}"
        }

        private fun normalize(expression: String): String {
            var base = expression
            listOf("/0/*", "/1/*", "/*").forEach { suffix ->
                if (base.endsWith(suffix)) base = base.dropLast(suffix.length)
            }
            return base
        }
    }
}

private fun List<UByte>.toHex(): String =
    joinToString("") { it.toString(16).padStart(2, '0') }

private fun String.hexToUByteList(): List<UByte> =
    chunked(2).map { it.toInt(16).toUByte() }
