package org.gapvault.core.btc

import org.bitcoindevkit.Address
import org.bitcoindevkit.KeychainKind
import org.bitcoindevkit.Script
import org.bitcoindevkit.Transaction
import org.bitcoindevkit.Wallet
import org.gapvault.core.util.Base64Codec

/**
 * 从 PSBT 构造核对视图。
 *
 * 输入金额取自 PSBT 内的 `witness_utxo` 或 `non_witness_utxo`；
 * 找零由当前描述符派生的地址窗口识别，不依赖链上数据。
 */
internal object PsbtReviewBuilder {

    /** 识别本钱包地址的派生窗口，覆盖常见找零索引。 */
    private const val MATCH_WINDOW = 200

    fun build(
        wallet: Wallet,
        descriptor: MultisigDescriptor?,
        network: BtcNetwork,
        psbtBase64: String,
        singleSigType: BtcAddressType? = null
    ): PsbtReview {
        val raw = PsbtDecoder.decode(Base64Codec.decode(psbtBase64))
        val transaction = Transaction(raw.unsignedTx)
        try {
            val txInputs = transaction.input()
            val txOutputs = transaction.output()
            if (raw.inputs.size != txInputs.size) throw PsbtFormatException("PSBT 输入数量不一致")
            if (raw.outputCount != txOutputs.size) throw PsbtFormatException("PSBT 输出数量不一致")

            val matcher = ScriptMatcher(wallet)
            val inputs = txInputs.mapIndexed { index, txIn ->
                val meta = raw.inputs[index]
                val prevout = resolvePrevout(meta, txIn.previousOutput.vout.toInt())
                val script = prevout?.scriptPubKey
                val match = script?.let(matcher::match)
                ReviewedInput(
                    index = index,
                    txid = txIn.previousOutput.txid.toString(),
                    vout = txIn.previousOutput.vout.toInt(),
                    amountSat = prevout?.valueSat,
                    address = script?.let { addressOf(it, network) },
                    owned = match != null
                )
            }

            val outputs = txOutputs.mapIndexed { index, txOut ->
                val script = txOut.scriptPubkey.toBytes()
                val match = matcher.match(script)
                ReviewedOutput(
                    index = index,
                    amountSat = txOut.value.toSat().toLong(),
                    address = addressOf(script, network),
                    scriptHex = script.toHex(),
                    owned = match != null,
                    isChange = match?.change == true
                )
            }

            val totalOutput = outputs.sumOf { it.amountSat }
            val totalInput = if (inputs.all { it.amountSat != null }) {
                inputs.sumOf { it.amountSat ?: 0L }
            } else {
                null
            }
            val fee = totalInput?.let { it - totalOutput }

            val warnings = buildList {
                if (inputs.any { it.amountSat == null }) add(PsbtWarning.MISSING_PREVOUT)
                if (inputs.any { !it.owned }) add(PsbtWarning.FOREIGN_INPUT)
                if (raw.inputs.any { it.sighashType != null && it.sighashType != SIGHASH_ALL }) {
                    add(PsbtWarning.NON_STANDARD_SIGHASH)
                }
                if (fee != null && fee < 0) add(PsbtWarning.INVALID_FEE)
                if (txInputs.any { it.sequence < 0xFFFF_FFFEu }) add(PsbtWarning.RBF)
            }.distinct()

            val vsize = estimateVsize(transaction, inputs, descriptor, singleSigType)
            val feeRate = if (fee != null && vsize != null && vsize > 0) {
                fee.toDouble() / vsize
            } else {
                null
            }

            return PsbtReview(
                txid = transaction.computeTxid().use { it.toString() },
                version = transaction.version(),
                lockTime = transaction.lockTime().toLong(),
                inputs = inputs,
                outputs = outputs,
                totalInputSat = totalInput,
                totalOutputSat = totalOutput,
                feeSat = fee,
                estimatedVsize = vsize,
                estimatedFeeRateSatPerVb = feeRate,
                partialSignatureCount = raw.inputs.sumOf { it.partialSignatureCount },
                rbf = warnings.contains(PsbtWarning.RBF),
                warnings = warnings
            )
        } finally {
            transaction.close()
        }
    }

    private const val SIGHASH_ALL = 0x01L

    private class Match(val change: Boolean)

    /** 按描述符派生地址窗口，判定脚本归属与找零分支。 */
    private class ScriptMatcher(wallet: Wallet) {

        private val owned = HashMap<String, Boolean>()

        init {
            for (index in 0 until MATCH_WINDOW) {
                record(wallet, KeychainKind.EXTERNAL, index, change = false)
                record(wallet, KeychainKind.INTERNAL, index, change = true)
            }
        }

        fun match(script: ByteArray): Match? {
            val change = owned[script.toHex()] ?: return null
            return Match(change)
        }

        private fun record(wallet: Wallet, kind: KeychainKind, index: Int, change: Boolean) {
            val info = wallet.peekAddress(kind, index.toUInt())
            try {
                val script = info.address.scriptPubkey().use { it.toBytes() }
                owned.putIfAbsent(script.toHex(), change)
            } finally {
                info.destroy()
            }
        }
    }

    private fun resolvePrevout(input: RawPsbtInput, vout: Int): RawTxOut? {
        input.witnessUtxo?.let { return it }
        val bytes = input.nonWitnessUtxo ?: return null
        val previous = Transaction(bytes)
        try {
            val output = previous.output().getOrNull(vout) ?: return null
            val script = output.scriptPubkey.toBytes()
            return RawTxOut(output.value.toSat().toLong(), script)
        } finally {
            previous.close()
        }
    }

    private fun addressOf(script: ByteArray, network: BtcNetwork): String? = runCatching {
        val bdkScript = Script(script)
        try {
            Address.fromScript(bdkScript, network.bdk).use { it.toString() }
        } finally {
            bdkScript.close()
        }
    }.getOrNull()

    /** 输入形态：脚本签名长度与见证数据长度，用于估算 vsize。 */
    private class InputShape(val scriptSigBytes: Int, val witnessBytes: Long)

    private fun estimateVsize(
        transaction: Transaction,
        inputs: List<ReviewedInput>,
        descriptor: MultisigDescriptor?,
        singleSigType: BtcAddressType?
    ): Int? {
        val shapes = inputs.map { input ->
            if (!input.owned) {
                null
            } else {
                descriptor?.let(::shapeOf) ?: singleSigType?.let(::shapeOf)
            }
        }
        if (shapes.any { it == null }) return null

        var weight = 4L * (
            4 + compactSizeLength(transaction.input().size) +
                compactSizeLength(transaction.output().size) + 4
            )
        var hasWitness = false
        transaction.input().forEachIndexed { index, _ ->
            val shape = shapes[index] ?: return null
            weight += 4L * (36 + 1 + shape.scriptSigBytes + 4)
            if (shape.witnessBytes > 0) hasWitness = true
            weight += shape.witnessBytes
        }
        transaction.output().forEach { output ->
            val length = output.scriptPubkey.toBytes().size
            weight += 4L * (8 + compactSizeLength(length) + length)
        }
        if (hasWitness) weight += 2
        return ((weight + 3) / 4).toInt()
    }

    private fun shapeOf(descriptor: MultisigDescriptor): InputShape {
        val threshold = descriptor.threshold
        val cosigners = descriptor.cosigners.size
        val redeemLength = 34L * cosigners + 3
        return when (descriptor.scriptType) {
            // P2SH-P2WSH：脚本签名仅推送 34 字节赎回脚本，共 35 字节。
            ScriptType.P2SH_P2WSH -> InputShape(35, witnessBytes(threshold, redeemLength))
            ScriptType.P2WSH -> InputShape(0, witnessBytes(threshold, redeemLength))
            ScriptType.P2SH -> InputShape(
                scriptSigBytes = 1 + 73 * threshold + compactSizeLength(redeemLength) + redeemLength.toInt(),
                witnessBytes = 0
            )
        }
    }

    private fun shapeOf(type: BtcAddressType): InputShape = when (type) {
        BtcAddressType.LEGACY -> InputShape(scriptSigBytes = 108, witnessBytes = 0)
        BtcAddressType.NESTED_SEGWIT -> InputShape(scriptSigBytes = 23, witnessBytes = 109)
        BtcAddressType.NATIVE_SEGWIT -> InputShape(scriptSigBytes = 0, witnessBytes = 109)
        BtcAddressType.TAPROOT -> InputShape(scriptSigBytes = 0, witnessBytes = 66)
    }

    /** 多签见证：计数、空占位、阈值个签名、见证脚本。 */
    private fun witnessBytes(threshold: Int, witnessScriptLength: Long): Long =
        1L + 1 + threshold * 74L + compactSizeLength(witnessScriptLength) + witnessScriptLength

    private fun compactSizeLength(value: Int): Int = compactSizeLength(value.toLong())

    private fun compactSizeLength(value: Long): Int = when {
        value < 0xfd -> 1
        value <= 0xffff -> 3
        value <= 0xffff_ffffL -> 5
        else -> 9
    }
}
