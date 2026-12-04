package org.gapvault.core.evm

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.math.ec.ECAlgorithms
import org.bouncycastle.math.ec.ECPoint
import java.math.BigInteger

/** EIP-2930 / EIP-1559 访问列表条目。 */
class AccessListEntry(
    val address: String,
    val storageKeys: List<ByteArray> = emptyList()
) {
    init {
        require(storageKeys.all { it.size == 32 }) { "访问列表存储键必须为 32 字节" }
    }
}

/**
 * EVM 单私钥离线签名器。
 *
 * 私钥仅以 32 字节数组驻留，[zeroize] 显式清零；签名使用 RFC6979 确定性 ECDSA，
 * 输出 low-s 与 27/28 恢复字节。不联网、不查询链上状态。
 */
class EvmKey private constructor(
    private var privateKey: ByteArray,
    val derivationPath: String?
) : AutoCloseable {

    init {
        require(privateKey.size == 32) { "EVM 私钥必须为 32 字节" }
        val value = BigInteger(1, privateKey)
        require(value.signum() > 0 && value < Secp256k1.n) { "EVM 私钥超出 secp256k1 范围" }
    }

    private var zeroized = false

    /** 地址，格式为 0x 加 40 位小写十六进制。 */
    fun address(): String = addressOfPrivateKey(privateKey)

    /** 未压缩公钥，65 字节，首字节 0x04。 */
    fun publicKey(): ByteArray = Secp256k1.publicKey(secret())

    /** 对 32 字节摘要签名，返回 r || s || v 共 65 字节，v 为 27 或 28。 */
    fun signDigest(digest: ByteArray): ByteArray {
        require(digest.size == 32) { "待签名摘要必须为 32 字节" }
        val secret = secret()
        val signer = ECDSASigner(HMacDSAKCalculator(SHA256Digest()))
        signer.init(true, ECPrivateKeyParameters(secret, Secp256k1.domain))
        val signature = signer.generateSignature(digest)
        val r = signature[0]
        var s = signature[1]
        require(r.signum() > 0 && s.signum() > 0) { "ECDSA 签名结果非法" }
        if (s > Secp256k1.halfN) s = Secp256k1.n.subtract(s)

        val target = Secp256k1.publicPoint(secret)
        val recId = (0 until 4).firstOrNull { candidate ->
            recoverPoint(digest, r, s, candidate) == target
        } ?: throw IllegalStateException("无法确定签名恢复 ID")

        return ByteArray(65).also { out ->
            Secp256k1.toFixed(r).copyInto(out, 0)
            Secp256k1.toFixed(s).copyInto(out, 32)
            out[64] = (27 + recId).toByte()
        }
    }

    /** EIP-191 personal_sign；返回 65 字节签名。 */
    fun personalSign(message: ByteArray): ByteArray {
        val prefix = "\u0019Ethereum Signed Message:\n${message.size}".toByteArray(Charsets.UTF_8)
        return signDigest(Keccak.keccak256(prefix, message))
    }

    /** TIP-191 TRON 消息签名；返回 65 字节签名，v 为 27/28。 */
    fun tronMessageSign(message: ByteArray): ByteArray {
        val prefix = "\u0019TRON Signed Message:\n${message.size}".toByteArray(Charsets.UTF_8)
        return signDigest(Keccak.keccak256(prefix, message))
    }

    /**
     * 签名 legacy 交易；[chainId] 非空时按 EIP-155 追加链 ID 与两个零字段。
     *
     * @return 0x 前缀的原始交易十六进制
     */
    fun signLegacyTransaction(
        nonce: BigInteger,
        gasPrice: BigInteger,
        gasLimit: BigInteger,
        to: String?,
        value: BigInteger,
        data: ByteArray = ByteArray(0),
        chainId: BigInteger? = null
    ): String {
        val base = listOf(
            Rlp.uint(nonce),
            Rlp.uint(gasPrice),
            Rlp.uint(gasLimit),
            Rlp.bytes(to?.let(::addressBytes) ?: ByteArray(0)),
            Rlp.uint(value),
            Rlp.bytes(data)
        )
        val signingItems = if (chainId == null) {
            base
        } else {
            base + listOf(Rlp.uint(chainId), Rlp.uint(0), Rlp.uint(0))
        }
        val digest = Keccak.keccak256(Rlp.encode(Rlp.list(signingItems)))
        val signature = signDigest(digest)
        val recId = (signature[64].toInt() and 0xff) - 27
        val v = if (chainId == null) {
            BigInteger.valueOf(27L + recId)
        } else {
            chainId.multiply(BigInteger.TWO).add(BigInteger.valueOf(35L + recId))
        }

        val signedItems = base + listOf(
            Rlp.uint(v),
            Rlp.bytes(signature.copyOfRange(0, 32)),
            Rlp.bytes(signature.copyOfRange(32, 64))
        )
        return "0x" + hex(Rlp.encode(Rlp.list(signedItems)))
    }

    /**
     * 签名 EIP-1559（type 0x02）交易。
     *
     * @return 0x02 开头的原始交易十六进制
     */
    fun signEip1559Transaction(
        chainId: BigInteger,
        nonce: BigInteger,
        maxPriorityFeePerGas: BigInteger,
        maxFeePerGas: BigInteger,
        gasLimit: BigInteger,
        to: String?,
        value: BigInteger,
        data: ByteArray = ByteArray(0),
        accessList: List<AccessListEntry> = emptyList()
    ): String {
        val base = listOf(
            Rlp.uint(chainId),
            Rlp.uint(nonce),
            Rlp.uint(maxPriorityFeePerGas),
            Rlp.uint(maxFeePerGas),
            Rlp.uint(gasLimit),
            Rlp.bytes(to?.let(::addressBytes) ?: ByteArray(0)),
            Rlp.uint(value),
            Rlp.bytes(data),
            Rlp.list(accessList.map { entry ->
                Rlp.list(
                    Rlp.bytes(addressBytes(entry.address)),
                    Rlp.list(entry.storageKeys.map { Rlp.bytes(it) })
                )
            })
        )
        val digest = Keccak.keccak256(byteArrayOf(0x02), Rlp.encode(Rlp.list(base)))
        val signature = signDigest(digest)
        val recId = (signature[64].toInt() and 0xff) - 27
        val signedItems = base + listOf(
            Rlp.uint(recId.toLong()),
            Rlp.bytes(signature.copyOfRange(0, 32)),
            Rlp.bytes(signature.copyOfRange(32, 64))
        )
        return "0x02" + hex(Rlp.encode(Rlp.list(signedItems)))
    }

    /** EIP-712 摘要，可直接交给 [signDigest]。 */
    fun eip712Digest(typedDataJson: String): ByteArray = Eip712.digest(typedDataJson)

    /** 显式清零私钥。 */
    fun zeroize() {
        privateKey.fill(0)
        zeroized = true
    }

    override fun close() = zeroize()

    private fun secret(): BigInteger {
        check(!zeroized) { "私钥已清零" }
        return BigInteger(1, privateKey)
    }

    companion object {

        const val DEFAULT_PATH = "m/44'/60'/0'/0/0"

        /** 从助记词按路径派生私钥；种子与节点中间数据用后清零。 */
        fun fromMnemonic(
            mnemonic: String,
            passphrase: String = "",
            path: String = DEFAULT_PATH
        ): EvmKey = fromMnemonic(mnemonic.split(' ', '\n', '\r', '\t'), passphrase, path)

        /** 从助记词按路径派生私钥。 */
        fun fromMnemonic(
            words: List<String>,
            passphrase: String = "",
            path: String = DEFAULT_PATH
        ): EvmKey = Bip32.fromMnemonicPath(words, passphrase, path).use { node ->
            EvmKey(node.privateKey(), path)
        }

        /** 从 32 字节私钥构造；入参由调用方负责清零。 */
        fun fromPrivateKey(privateKey: ByteArray): EvmKey {
            require(privateKey.size == 32) { "EVM 私钥必须为 32 字节" }
            return EvmKey(privateKey.copyOf(), null)
        }

        /** 仅计算地址，不保留私钥。 */
        fun addressOf(privateKey: ByteArray): String = addressOfPrivateKey(privateKey)

        /** 从摘要与 65 字节签名恢复地址。 */
        fun recoverAddress(digest: ByteArray, signature: ByteArray): String {
            require(digest.size == 32) { "待恢复摘要必须为 32 字节" }
            require(signature.size == 65) { "签名必须为 65 字节" }
            val r = BigInteger(1, signature.copyOfRange(0, 32))
            val s = BigInteger(1, signature.copyOfRange(32, 64))
            val recId = when (val v = signature[64].toInt() and 0xff) {
                27, 28 -> v - 27
                0, 1 -> v
                else -> throw IllegalArgumentException("签名恢复字节非法")
            }
            val point = recoverPoint(digest, r, s, recId)
                ?: throw IllegalArgumentException("签名恢复失败")
            return addressOfPublicKey(point.getEncoded(false))
        }

        private fun addressOfPrivateKey(privateKey: ByteArray): String {
            require(privateKey.size == 32) { "EVM 私钥必须为 32 字节" }
            val value = BigInteger(1, privateKey)
            require(value.signum() > 0 && value < Secp256k1.n) { "EVM 私钥超出 secp256k1 范围" }
            return addressOfPublicKey(Secp256k1.publicKey(value))
        }

        private fun addressOfPublicKey(uncompressed: ByteArray): String {
            require(uncompressed.size == 65 && uncompressed[0] == 0x04.toByte()) {
                "公钥必须为 65 字节未压缩格式"
            }
            val hash = Keccak.keccak256(uncompressed.copyOfRange(1, 65))
            return "0x" + hex(hash.copyOfRange(12, 32))
        }

        private fun recoverPoint(
            digest: ByteArray,
            r: BigInteger,
            s: BigInteger,
            recId: Int
        ): ECPoint? {
            if (recId !in 0..3) return null
            if (r.signum() <= 0 || r >= Secp256k1.n) return null
            if (s.signum() <= 0 || s >= Secp256k1.n) return null

            val x = if (recId and 2 != 0) r.add(Secp256k1.n) else r
            if (x >= Secp256k1.p) return null
            val encoded = ByteArray(33)
            encoded[0] = if (recId and 1 == 0) 0x02 else 0x03
            Secp256k1.toFixed(x).copyInto(encoded, 1)
            val point = runCatching { Secp256k1.curve.decodePoint(encoded).normalize() }.getOrNull()
                ?: return null
            if (point.isInfinity || !point.isValid) return null

            val e = BigInteger(1, digest).mod(Secp256k1.n)
            val inverse = r.modInverse(Secp256k1.n)
            val recovered = ECAlgorithms.sumOfTwoMultiplies(
                point,
                s,
                Secp256k1.g,
                Secp256k1.n.subtract(e)
            ).multiply(inverse).normalize()
            return recovered.takeUnless { it.isInfinity }
        }

        private fun addressBytes(address: String): ByteArray {
            val text = address.trim().removePrefix("0x").removePrefix("0X")
            require(text.length == 40) { "EVM 地址必须为 20 字节" }
            return ByteArray(20) { index ->
                text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }

        private fun hex(bytes: ByteArray): String {
            val table = "0123456789abcdef"
            return buildString(bytes.size * 2) {
                bytes.forEach { byte ->
                    val value = byte.toInt() and 0xff
                    append(table[value ushr 4])
                    append(table[value and 0x0f])
                }
            }
        }
    }
}
