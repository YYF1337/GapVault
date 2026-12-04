package org.gapvault.core.btc

import org.bitcoindevkit.Psbt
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
                val next = Psbt(psbtBase64[index])
                val combined = merged.combine(next)
                next.close()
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
            require(result.couldFinalize) { "PSBT 签名不足，无法完成" }
            return result.psbt.serialize()
        } finally {
            psbt.close()
        }
    }

    /** 从已完成签名的 PSBT 提取可广播交易；返回原始交易十六进制。 */
    fun extractTransaction(psbtBase64: String): String {
        val psbt = Psbt(psbtBase64)
        try {
            return psbt.extractTx().serialize().toHex()
        } finally {
            psbt.close()
        }
    }

    /** finalize 并提取交易；签名不足时返回 null。 */
    fun finalizeAndExtract(psbtBase64: String): String? {
        val psbt = Psbt(psbtBase64)
        try {
            val result = psbt.finalize()
            if (!result.couldFinalize) return null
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

    /** 计算原始交易 txid：双重 SHA-256 后反序。 */
    fun txidOfTransactionHex(txHex: String): String =
        Hashes.bytesToHex(Hashes.doubleSha256(hexToBytes(txHex)).reversedArray())

    private fun List<UByte>.toHex(): String =
        joinToString("") { it.toString(16).padStart(2, '0') }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
