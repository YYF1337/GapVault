package org.gapvault.core.chain

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.digests.RIPEMD160Digest
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.digests.SHA3Digest
import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.params.KeyParameter

/** 多链地址派生所需的哈希。 */
object Hashes {

    fun sha256(data: ByteArray): ByteArray =
        digest(SHA256Digest(), data)

    fun doubleSha256(data: ByteArray): ByteArray =
        sha256(sha256(data))

    /** SHA-512 前 32 字节，XRP 交易摘要与密钥派生使用。 */
    fun sha512Half(data: ByteArray): ByteArray =
        digest(SHA512Digest(), data).copyOfRange(0, 32)

    fun ripemd160(data: ByteArray): ByteArray =
        digest(RIPEMD160Digest(), data)

    fun hash160(data: ByteArray): ByteArray =
        ripemd160(sha256(data))

    fun sha3_256(data: ByteArray): ByteArray =
        digest(SHA3Digest(256), data)

    /** Blake2b；[bits] 为输出位数，Filecoin 用 160，Cardano 用 224，Sui 用 256。 */
    fun blake2b(data: ByteArray, bits: Int = 256): ByteArray {
        require(bits in 8..512 && bits % 8 == 0) { "Blake2b 输出位数非法" }
        return digest(Blake2bDigest(bits), data)
    }

    /** Blake2b 带个性化串；Zcash ZIP-244 使用，个性化串最长 16 字节。 */
    fun blake2bPersonal(data: ByteArray, bits: Int, personalization: ByteArray): ByteArray {
        require(bits in 8..512 && bits % 8 == 0) { "Blake2b 输出位数非法" }
        require(personalization.size <= 16) { "Blake2b 个性化串过长" }
        // 该构造函数的第二个参数为输出字节数，而非位数。
        val digest = Blake2bDigest(null, bits / 8, null, personalization)
        return digest(digest, data)
    }

    fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = HMac(SHA512Digest())
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        return ByteArray(64).also { mac.doFinal(it, 0) }
    }

    fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }

    fun hexToBytes(text: String): ByteArray {
        val value = text.trim().removePrefix("0x").removePrefix("0X")
        require(value.length % 2 == 0 && value.isNotEmpty()) { "十六进制长度非法" }
        require(value.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "十六进制字符非法" }
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun digest(digest: org.bouncycastle.crypto.Digest, data: ByteArray): ByteArray {
        digest.update(data, 0, data.size)
        return ByteArray(digest.digestSize).also { digest.doFinal(it, 0) }
    }

    private const val HEX = "0123456789abcdef"
}
