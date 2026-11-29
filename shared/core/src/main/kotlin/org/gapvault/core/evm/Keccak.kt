package org.gapvault.core.evm

import org.bouncycastle.crypto.digests.KeccakDigest

/** Keccak-256 摘要。EVM 地址、交易哈希与 EIP-712 均使用该算法，非 SHA3-256。 */
object Keccak {

    fun keccak256(data: ByteArray): ByteArray {
        val digest = KeccakDigest(256)
        digest.update(data, 0, data.size)
        return ByteArray(32).also { digest.doFinal(it, 0) }
    }

    /** 连续输入多段数据，避免调用方拼接大数组。 */
    internal fun keccak256(vararg parts: ByteArray): ByteArray {
        val digest = KeccakDigest(256)
        parts.forEach { digest.update(it, 0, it.size) }
        return ByteArray(32).also { digest.doFinal(it, 0) }
    }
}
