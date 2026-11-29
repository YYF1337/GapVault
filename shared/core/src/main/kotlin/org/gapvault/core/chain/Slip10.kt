package org.gapvault.core.chain

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters

/**
 * SLIP-0010 Ed25519 派生。
 *
 * 仅支持硬化派生；节点密钥与链码在 [zeroize] 时清零。
 */
class Slip10Node private constructor(
    private var key: ByteArray,
    private var chainCode: ByteArray
) : AutoCloseable {

    /** 32 字节 Ed25519 公钥。 */
    fun publicKey(): ByteArray =
        Ed25519PrivateKeyParameters(key, 0).generatePublicKey().encoded

    /** 返回私钥副本，调用方负责清零。 */
    fun privateKey(): ByteArray = key.copyOf()

    fun derive(index: Int): Slip10Node {
        require(index in 0..0x7fffffff) { "SLIP-0010 派生索引非法" }
        val childIndex = index or Int.MIN_VALUE
        val data = ByteArray(37)
        try {
            key.copyInto(data, 1)
            data[33] = (childIndex ushr 24).toByte()
            data[34] = (childIndex ushr 16).toByte()
            data[35] = (childIndex ushr 8).toByte()
            data[36] = childIndex.toByte()
            val result = Hashes.hmacSha512(chainCode, data)
            try {
                return Slip10Node(result.copyOfRange(0, 32), result.copyOfRange(32, 64))
            } finally {
                result.fill(0)
            }
        } finally {
            data.fill(0)
        }
    }

    fun derivePath(path: String): Slip10Node {
        var current = Slip10Node(key.copyOf(), chainCode.copyOf())
        try {
            parsePath(path).forEach { index ->
                val next = current.derive(index)
                current.zeroize()
                current = next
            }
            return current
        } catch (error: Throwable) {
            current.zeroize()
            throw error
        }
    }

    fun zeroize() {
        key.fill(0)
        chainCode.fill(0)
    }

    override fun close() = zeroize()

    companion object {

        fun fromSeed(seed: ByteArray): Slip10Node {
            require(seed.size in 16..64) { "SLIP-0010 种子长度非法" }
            val result = Hashes.hmacSha512("ed25519 seed".toByteArray(Charsets.US_ASCII), seed)
            try {
                return Slip10Node(result.copyOfRange(0, 32), result.copyOfRange(32, 64))
            } finally {
                result.fill(0)
            }
        }

        fun fromMnemonic(words: List<String>, passphrase: String = ""): Slip10Node {
            val seed = org.gapvault.core.evm.Bip32.seedFromMnemonic(words, passphrase)
            try {
                return fromSeed(seed)
            } finally {
                seed.fill(0)
            }
        }

        private fun parsePath(path: String): List<Int> {
            val segments = path.trim().split('/')
            require(segments.firstOrNull()?.lowercase() == "m") { "路径必须以 m 开头" }
            return segments.drop(1).filter { it.isNotEmpty() }.map { segment ->
                val hardened = segment.endsWith("'") || segment.endsWith("h") || segment.endsWith("H")
                require(hardened) { "SLIP-0010 Ed25519 仅支持硬化派生" }
                val index = segment.dropLast(1).toIntOrNull()
                    ?: throw IllegalArgumentException("路径分段非法")
                require(index in 0..0x7fffffff) { "路径索引非法" }
                index
            }
        }
    }
}
