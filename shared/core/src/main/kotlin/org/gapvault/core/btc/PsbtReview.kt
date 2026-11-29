package org.gapvault.core.btc

/** 交易核对发现的风险项。 */
enum class PsbtWarning {
    /** 缺少前序输出，无法核对输入金额与手续费。 */
    MISSING_PREVOUT,

    /** 存在不属于当前钱包的输入。 */
    FOREIGN_INPUT,

    /** 签名哈希类型不是 SIGHASH_ALL。 */
    NON_STANDARD_SIGHASH,

    /** 输出合计超过输入合计，手续费为负。 */
    INVALID_FEE,

    /** 输入启用替换（RBF），签名后交易仍可能被替换。 */
    RBF
}

data class ReviewedInput(
    val index: Int,
    val txid: String,
    val vout: Int,
    val amountSat: Long?,
    val address: String?,
    val owned: Boolean
)

data class ReviewedOutput(
    val index: Int,
    val amountSat: Long,
    val address: String?,
    val scriptHex: String,
    val owned: Boolean,
    val isChange: Boolean
)

/**
 * 冷端交易核对结果。
 *
 * 只依据 PSBT 自带数据与当前钱包描述符计算，不查询链上状态。
 */
data class PsbtReview(
    val txid: String,
    val version: Int,
    val lockTime: Long,
    val inputs: List<ReviewedInput>,
    val outputs: List<ReviewedOutput>,
    val totalInputSat: Long?,
    val totalOutputSat: Long,
    val feeSat: Long?,
    val estimatedVsize: Int?,
    val estimatedFeeRateSatPerVb: Double?,
    val partialSignatureCount: Int,
    val rbf: Boolean,
    val warnings: List<PsbtWarning>
) {
    /**
     * 需要用户确认的风险项。
     *
     * RBF 属于常见选项，仅红字提示，不计入强制倒计时。
     */
    val requiresRiskAcknowledgment: Boolean
        get() = warnings.any { it != PsbtWarning.RBF }
}
