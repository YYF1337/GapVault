package org.gapvault.core.chain

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/**
 * Ed25519 离线签名器。
 *
 * 私钥以 32 字节种子驻留，[close] 时清零；签名结果为 64 字节 R||S。
 */
class Ed25519Key private constructor(private var seed: ByteArray) : AutoCloseable {

    init {
        require(seed.size == 32) { "Ed25519 种子必须为 32 字节" }
    }

    private var zeroized = false

    fun publicKey(): ByteArray {
        check(!zeroized) { "私钥已清零" }
        return Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    }

    fun sign(message: ByteArray): ByteArray {
        check(!zeroized) { "私钥已清零" }
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun zeroize() {
        seed.fill(0)
        zeroized = true
    }

    override fun close() = zeroize()

    companion object {

        /** 从 32 字节种子构造；入参由调用方负责清零。 */
        fun fromSeed(seed: ByteArray): Ed25519Key {
            require(seed.size == 32) { "Ed25519 种子必须为 32 字节" }
            return Ed25519Key(seed.copyOf())
        }
    }
}
