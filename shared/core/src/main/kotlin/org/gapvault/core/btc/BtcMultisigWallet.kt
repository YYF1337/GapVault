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

/**
 * 基于 BDK 的原生多签钱包。
 *
 * 冷端持有单把私钥时，只签署自身对应的输入份额；
 * 观察端持有全部公钥，负责构造与合并 PSBT。
 */
class BtcMultisigWallet private constructor(
    private val wallet: Wallet,
    val descriptor: MultisigDescriptor,
    val network: BtcNetwork
) : AutoCloseable {

    companion object {
        fun create(descriptor: MultisigDescriptor, network: BtcNetwork): BtcMultisigWallet {
            val useSecrets = descriptor.hasSecret
            val receive = Descriptor(descriptor.receive(useSecrets), network.bdk)
            val change = Descriptor(descriptor.change(useSecrets), network.bdk)
            // 冷端不落盘，使用内存连接。
            val connection = Connection(":memory:")
            val wallet = Wallet(receive, change, network.bdk, connection)
            return BtcMultisigWallet(wallet, descriptor, network)
        }
    }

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

    /** 注入未确认交易；用于观察端同步或测试环境。 */
    fun applyUnconfirmed(txHex: String) {
        val tx = Transaction(txHex.hexToUByteList())
        wallet.applyUnconfirmedTxs(
            listOf(UnconfirmedTx(tx, (System.currentTimeMillis() / 1000L).toULong()))
        )
    }

    /** 核对 PSBT 的输入、输出、找零、金额与手续费。 */
    fun review(psbtBase64: String): PsbtReview =
        PsbtReviewBuilder.build(wallet, descriptor, network, psbtBase64)

    /**
     * 对 PSBT 注入本地私钥对应的签名，返回更新后的 PSBT。
     *
     * 交易必须完整解码；存在风险项时需显式确认。
     */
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

    /** 合并多个部分签名 PSBT。 */
    fun combine(vararg psbtBase64: String): String = PsbtOps.combine(*psbtBase64)

    /** 完成签名并生成最终 PSBT。 */
    fun finalize(psbtBase64: String): String = PsbtOps.finalize(psbtBase64)

    /** 从已完成签名的 PSBT 提取可广播交易，返回原始交易十六进制。 */
    fun extractTransaction(psbtBase64: String): String =
        PsbtOps.extractTransaction(psbtBase64)

    override fun close() {
        wallet.close()
    }

    private fun defaultSignOptions(): SignOptions = SignOptions(
        trustWitnessUtxo = true,
        assumeHeight = 0u,
        allowAllSighashes = false,
        tryFinalize = false,
        signWithTapInternalKey = true,
        allowGrinding = false
    )
}

private fun String.hexToUByteList(): List<UByte> =
    chunked(2).map { it.toInt(16).toUByte() }
