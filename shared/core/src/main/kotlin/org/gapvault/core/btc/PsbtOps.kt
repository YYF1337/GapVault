package org.gapvault.core.btc

import org.bitcoindevkit.Psbt
import org.bitcoindevkit.Transaction
import org.gapvault.core.chain.Hashes

/**
 * 与钱包实例无关的 PSBT 操作。
 *
 * 冷端与观察端共用同一套合并、finalize、提取与 txid 计算，避免两端实现漂移。
 */
object PsbtOps {

    /** 合并多个部分签名 PSBT。 */
    fun combine(vararg psbtBase64: String): String {
        require(psbtBase64.size >= 2) { "至少需要两个 PSBT" }
        var merged = Psbt(psbtBase64.first())
        try {
            for (index in 1 until psbtBase64.size) {
                val combined = Psbt(psbtBase64[index]).use { merged.combine(it) }
                merged.close()
                merged = combined
            }
            return merged.serialize()
        } finally {
            merged.close()
        }
    }

    /** 完成签名并返回最终 PSBT；签名不足时抛出异常。 */
    fun finalize(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            val result = psbt.finalize()
            return result.psbt.use {
                require(result.couldFinalize) { "PSBT 签名不足，无法完成" }
                it.serialize()
            }
        } finally {
            psbt.close()
        }
    }

    /** 从已完成签名的 PSBT 提取可广播交易；返回原始交易十六进制。 */
    fun extractTransaction(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            return psbt.extractTx().use { it.serialize().toHex() }
        } finally {
            psbt.close()
        }
    }

    /** finalize 并提取交易；签名不足时返回 null。 */
    fun finalizeAndExtract(psbtBase64: String): String? {
        val psbt = Psbt(psbtBase64)
        try {
            val result = psbt.finalize()
            return result.psbt.use { finalized ->
                if (!result.couldFinalize) return null
                finalized.extractTx().use { it.serialize().toHex() }
            }
        } finally {
            psbt.close()
        }
    }

    /** BDK 按 Bitcoin 交易格式计算 txid，隔离见证数据只参与 wtxid。 */
    fun txidOfTransactionHex(txHex: String): String =
        Transaction(Hashes.hexToBytes(txHex)).use { tx ->
            tx.computeTxid().use { it.toString() }
        }

    private fun List<UByte>.toHex(): String =
        joinToString("") { it.toString(16).padStart(2, '0') }
}
