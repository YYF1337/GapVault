package org.gapvault.core.evm

import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.params.KeyParameter
import org.gapvault.core.backup.bip39.Bip39
import java.math.BigInteger
import java.text.Normalizer

/**
 * BIP-39 种子与 BIP-32 私钥派生。
 *
 * 实例只保留当前节点的 32 字节私钥与 32 字节链码；[zeroize] 显式清零。
 * 中间种子、HMAC 输出与派生数据用后清零。
 */
class Bip32 private constructor(
    private var key: ByteArray,
    private var chainCode: ByteArray
) : AutoCloseable {

    /** 返回私钥副本，调用方负责清零。 */
    fun privateKey(): ByteArray = key.copyOf()

    /** 返回链码副本。 */
    fun chainCode(): ByteArray = chainCode.copyOf()

    /** 压缩公钥，33 字节。 */
    fun publicKey(): ByteArray =
        Secp256k1.publicPoint(Secp256k1.privateKey(key)).getEncoded(true)

    /** 按索引派生直接子节点；[hardened] 表示硬化派生。 */
    fun derive(index: Int, hardened: Boolean = false): Bip32 {
        require(index in 0..0x7fffffff) { "BIP32 派生索引非法" }
        val childIndex = if (hardened) index or Int.MIN_VALUE else index
        val data = ByteArray(37)
        try {
            if (hardened) {
                data[0] = 0
                key.copyInto(data, 1)
            } else {
                publicKey().copyInto(data, 0)
            }
            data[33] = (childIndex ushr 24).toByte()
            data[34] = (childIndex ushr 16).toByte()
            data[35] = (childIndex ushr 8).toByte()
            data[36] = childIndex.toByte()

            val i = hmacSha512(chainCode, data)
            try {
                val il = i.copyOfRange(0, 32)
                try {
                    val tweak = BigInteger(1, il)
                    if (tweak >= Secp256k1.n) {
                        throw IllegalStateException("BIP32 派生结果非法")
                    }
                    val child = tweak.add(BigInteger(1, key)).mod(Secp256k1.n)
                    if (child.signum() == 0) throw IllegalStateException("BIP32 派生结果非法")
                    return Bip32(Secp256k1.toFixed(child), i.copyOfRange(32, 64))
                } finally {
                    il.fill(0)
                }
            } finally {
                i.fill(0)
            }
        } finally {
            data.fill(0)
        }
    }

    /** 支持 `m/44'/60'/0'/0/0`、`m/44h/60h/0h/0/0` 形式。 */
    fun derivePath(path: String): Bip32 {
        var current = Bip32(key.copyOf(), chainCode.copyOf())
        try {
            for ((index, hardened) in parsePath(path)) {
                val next = current.derive(index, hardened)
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

        /** 由 64 字节 BIP39 种子建立主密钥。 */
        fun fromSeed(seed: ByteArray): Bip32 {
            val i = hmacSha512("Bitcoin seed".toByteArray(Charsets.US_ASCII), seed)
            try {
                val masterKey = i.copyOfRange(0, 32)
                val master = BigInteger(1, masterKey)
                if (master.signum() == 0 || master >= Secp256k1.n) {
                    masterKey.fill(0)
                    throw IllegalArgumentException("BIP32 种子非法")
                }
                return Bip32(masterKey, i.copyOfRange(32, 64))
            } finally {
                i.fill(0)
            }
        }

        /** BIP39 助记词转 64 字节种子；调用方负责清零返回数组。 */
        fun seedFromMnemonic(words: List<String>, passphrase: String = ""): ByteArray {
            val normalizedWords = words
                .map { Normalizer.normalize(it.trim(), Normalizer.Form.NFKD).lowercase() }
                .filter { it.isNotEmpty() }
            require(Bip39.validate(normalizedWords)) { "BIP39 助记词或校验和非法" }

            val mnemonic = normalizedWords.joinToString(" ")
            val salt = "mnemonic" + Normalizer.normalize(passphrase, Normalizer.Form.NFKD)
            val passwordBytes = mnemonic.toByteArray(Charsets.UTF_8)
            val saltBytes = salt.toByteArray(Charsets.UTF_8)
            try {
                val generator = PKCS5S2ParametersGenerator(SHA512Digest())
                generator.init(passwordBytes, saltBytes, 2048)
                return (generator.generateDerivedParameters(512) as KeyParameter).key
            } finally {
                passwordBytes.fill(0)
                saltBytes.fill(0)
            }
        }

        /** BIP39 助记词转 64 字节种子；调用方负责清零返回数组。 */
        fun seedFromMnemonic(mnemonic: String, passphrase: String = ""): ByteArray =
            seedFromMnemonic(mnemonic.split(' ', '\n', '\r', '\t'), passphrase)

        /** 由助记词建立主密钥；种子在构造后立即清零。 */
        fun fromMnemonic(words: List<String>, passphrase: String = ""): Bip32 {
            val seed = seedFromMnemonic(words, passphrase)
            try {
                return fromSeed(seed)
            } finally {
                seed.fill(0)
            }
        }

        /** 由助记词按路径派生，仅保留最终私钥与链码。 */
        fun fromMnemonicPath(
            words: List<String>,
            passphrase: String,
            path: String
        ): Bip32 {
            val master = fromMnemonic(words, passphrase)
            return try {
                master.derivePath(path)
            } finally {
                master.zeroize()
            }
        }

        private fun parsePath(path: String): List<Pair<Int, Boolean>> {
            val segments = path.trim().split('/')
            require(segments.firstOrNull()?.lowercase() == "m") { "BIP32 路径必须以 m 开头" }
            return segments.drop(1).filter { it.isNotEmpty() }.map { segment ->
                val hardened = segment.endsWith("'") || segment.endsWith("h") || segment.endsWith("H")
                val number = if (hardened) segment.dropLast(1) else segment
                val index = number.toIntOrNull() ?: throw IllegalArgumentException("BIP32 路径分段非法")
                require(index in 0..0x7fffffff) { "BIP32 路径索引非法" }
                index to hardened
            }
        }

        private fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
            val mac = HMac(SHA512Digest())
            mac.init(KeyParameter(key))
            mac.update(data, 0, data.size)
            return ByteArray(64).also { mac.doFinal(it, 0) }
        }
    }
}
