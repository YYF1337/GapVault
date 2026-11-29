package org.gapvault.core.evm

import org.bouncycastle.asn1.sec.SECNamedCurves
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.signers.ECDSASigner
import org.bouncycastle.crypto.signers.HMacDSAKCalculator
import org.bouncycastle.math.ec.ECPoint
import java.math.BigInteger

/** secp256k1 曲线常量与点运算辅助。 */
object Secp256k1 {

    private val x9 = SECNamedCurves.getByName("secp256k1")

    val domain = ECDomainParameters(x9.curve, x9.g, x9.n, x9.h)

    val curve get() = domain.curve

    val g: ECPoint get() = domain.g

    val n: BigInteger get() = domain.n

    val halfN: BigInteger get() = domain.n.shiftRight(1)

    val p: BigInteger get() = domain.curve.field.characteristic

    fun privateKey(bytes: ByteArray): BigInteger = BigInteger(1, bytes)

    fun publicPoint(privateKey: BigInteger): ECPoint =
        g.multiply(privateKey).normalize()

    fun publicKey(privateKey: BigInteger): ByteArray =
        publicPoint(privateKey).getEncoded(false)

    /** 33 字节压缩公钥，供 Cosmos、XRP 等链使用。 */
    fun compressedPublicKey(privateKey: ByteArray): ByteArray {
        require(privateKey.size == 32) { "secp256k1 私钥必须为 32 字节" }
        val value = BigInteger(1, privateKey)
        require(value.signum() > 0 && value < n) { "私钥超出 secp256k1 范围" }
        return publicPoint(value).getEncoded(true)
    }

    /** 大端定长编码，用于签名字段与哈希输入。 */
    fun toFixed(value: BigInteger, size: Int = 32): ByteArray {
        require(value.signum() >= 0) { "定长编码不接受负数" }
        val bytes = value.toByteArray()
        val start = if (bytes.size > 1 && bytes[0] == 0.toByte()) 1 else 0
        val length = bytes.size - start
        require(length <= size) { "整数超出 $size 字节" }
        return ByteArray(size).also { bytes.copyInto(it, size - length, start, bytes.size) }
    }

    /**
     * 对 32 字节摘要做 RFC6979 确定性 ECDSA 签名。
     *
     * 返回 r||s（64 字节）或 DER 编码；s 已归一到 low-s。
     */
    fun signDigest(privateKey: ByteArray, digest: ByteArray, der: Boolean = false): ByteArray {
        require(privateKey.size == 32) { "secp256k1 私钥必须为 32 字节" }
        require(digest.size == 32) { "待签名摘要必须为 32 字节" }
        val value = BigInteger(1, privateKey)
        require(value.signum() > 0 && value < n) { "私钥超出 secp256k1 范围" }
        val signer = ECDSASigner(HMacDSAKCalculator(SHA256Digest()))
        signer.init(true, ECPrivateKeyParameters(value, domain))
        val signature = signer.generateSignature(digest)
        var s = signature[1]
        require(signature[0].signum() > 0 && s.signum() > 0) { "ECDSA 签名结果非法" }
        if (s > halfN) s = n.subtract(s)
        val rBytes = toFixed(signature[0])
        val sBytes = toFixed(s)
        if (!der) return rBytes + sBytes
        val r = trimUnsigned(rBytes)
        val sTrimmed = trimUnsigned(sBytes)
        val body = byteArrayOf(0x02) + derLength(r.size) + r +
            byteArrayOf(0x02) + derLength(sTrimmed.size) + sTrimmed
        return byteArrayOf(0x30) + derLength(body.size) + body
    }

    private fun trimUnsigned(bytes: ByteArray): ByteArray {
        var start = 0
        while (start < bytes.size - 1 && bytes[start] == 0.toByte()) start++
        val trimmed = bytes.copyOfRange(start, bytes.size)
        return if (trimmed[0].toInt() and 0x80 != 0) byteArrayOf(0) + trimmed else trimmed
    }

    private fun derLength(length: Int): ByteArray =
        if (length < 0x80) {
            byteArrayOf(length.toByte())
        } else {
            byteArrayOf(0x81.toByte(), length.toByte())
        }
}
