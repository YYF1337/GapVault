package org.gapvault.core.ton.connect

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.engines.Salsa20Engine
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import java.security.SecureRandom

/**
 * NaCl `crypto_box`（curve25519-xsalsa20-poly1305），TON Connect 会话加密。
 *
 * 仅组合 BouncyCastle 的 X25519、Salsa20 与 Poly1305 原语；
 * 字节布局遵循 NaCl：`nonce(24) || tag(16) || ciphertext`。
 */
object NaclBox {

    const val KEY_SIZE = 32
    const val NONCE_SIZE = 24
    const val MAC_SIZE = 16

    private val random = SecureRandom()
    private val zeroNonce = ByteArray(16)

    /** 生成 X25519 密钥对，返回私钥与公钥。 */
    fun generateKeyPair(): Pair<ByteArray, ByteArray> {
        val privateKey = ByteArray(KEY_SIZE).also(random::nextBytes)
        val publicKey = X25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded
        return privateKey to publicKey
    }

    /** 加密并附加随机 nonce；[recipientPublic] 为对方 client_id。 */
    fun seal(
        message: ByteArray,
        recipientPublic: ByteArray,
        senderPrivate: ByteArray
    ): ByteArray {
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        return nonce + sealRaw(message, nonce, recipientPublic, senderPrivate)
    }

    /** 使用给定 nonce 加密，返回 `tag || ciphertext`。 */
    fun sealRaw(
        message: ByteArray,
        nonce: ByteArray,
        recipientPublic: ByteArray,
        senderPrivate: ByteArray
    ): ByteArray {
        require(nonce.size == NONCE_SIZE) { "nonce 必须为 24 字节" }
        val key = beforeNm(recipientPublic, senderPrivate)
        return secretBox(message, nonce, key)
    }

    /** 解密 `nonce || tag || ciphertext`；任何校验失败返回 null。 */
    fun open(
        boxed: ByteArray,
        senderPublic: ByteArray,
        recipientPrivate: ByteArray
    ): ByteArray? {
        if (boxed.size < NONCE_SIZE + MAC_SIZE) return null
        return runCatching {
            val nonce = boxed.copyOfRange(0, NONCE_SIZE)
            val body = boxed.copyOfRange(NONCE_SIZE, boxed.size)
            val key = beforeNm(senderPublic, recipientPrivate)
            secretBoxOpen(body, nonce, key)
        }.getOrNull()
    }

    /** X25519 共享密钥经 HSalsa20 派生，等价于 `crypto_box_beforenm`。 */
    fun beforeNm(publicKey: ByteArray, privateKey: ByteArray): ByteArray {
        require(publicKey.size == KEY_SIZE) { "公钥必须为 32 字节" }
        require(privateKey.size == KEY_SIZE) { "私钥必须为 32 字节" }
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(privateKey, 0))
        val shared = ByteArray(agreement.agreementSize)
        agreement.calculateAgreement(X25519PublicKeyParameters(publicKey, 0), shared, 0)
        return hsalsa20(shared, zeroNonce)
    }

    private fun secretBox(message: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        val stream = xsalsa20Stream(key, nonce, KEY_SIZE + message.size)
        val polyKey = stream.copyOfRange(0, KEY_SIZE)
        val ciphertext = ByteArray(message.size) { index ->
            (message[index].toInt() xor stream[32 + index].toInt()).toByte()
        }
        return poly1305(polyKey, ciphertext) + ciphertext
    }

    private fun secretBoxOpen(body: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray? {
        if (body.size < MAC_SIZE) return null
        val tag = body.copyOfRange(0, MAC_SIZE)
        val ciphertext = body.copyOfRange(MAC_SIZE, body.size)
        val stream = xsalsa20Stream(key, nonce, KEY_SIZE + ciphertext.size)
        val polyKey = stream.copyOfRange(0, KEY_SIZE)
        val expected = poly1305(polyKey, ciphertext)
        if (!constantTimeEquals(tag, expected)) return null
        return ByteArray(ciphertext.size) { index ->
            (ciphertext[index].toInt() xor stream[32 + index].toInt()).toByte()
        }
    }

    /** XSalsa20：HSalsa20 派生子密钥后接 8 字节 nonce 的 Salsa20 流。 */
    private fun xsalsa20Stream(key: ByteArray, nonce: ByteArray, length: Int): ByteArray {
        val subkey = hsalsa20(key, nonce.copyOfRange(0, 16))
        val engine = Salsa20Engine()
        engine.init(true, ParametersWithIV(KeyParameter(subkey), nonce.copyOfRange(16, 24)))
        val zeros = ByteArray(length)
        val out = ByteArray(length)
        engine.processBytes(zeros, 0, length, out, 0)
        return out
    }

    private fun poly1305(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Poly1305()
        mac.init(KeyParameter(key))
        mac.update(data, 0, data.size)
        val out = ByteArray(MAC_SIZE)
        mac.doFinal(out, 0)
        return out
    }

    /** HSalsa20：Salsa20 置换后取指定字，不做输入回加。 */
    private fun hsalsa20(key: ByteArray, nonce: ByteArray): ByteArray {
        val input = IntArray(16)
        input[0] = 0x61707865
        input[5] = 0x3320646e
        input[10] = 0x79622d32
        input[15] = 0x6b206574
        readLittleEndian(key, 0, input, 1, 4)
        readLittleEndian(nonce, 0, input, 6, 4)
        readLittleEndian(key, 16, input, 11, 4)

        val x = input.copyOf()
        repeat(10) {
            quarterRound(x, 0, 4, 8, 12)
            quarterRound(x, 5, 9, 13, 1)
            quarterRound(x, 10, 14, 2, 6)
            quarterRound(x, 15, 3, 7, 11)
            quarterRound(x, 0, 1, 2, 3)
            quarterRound(x, 5, 6, 7, 4)
            quarterRound(x, 10, 11, 8, 9)
            quarterRound(x, 15, 12, 13, 14)
        }

        val out = ByteArray(KEY_SIZE)
        intArrayOf(0, 5, 10, 15, 6, 7, 8, 9).forEachIndexed { index, word ->
            writeLittleEndian(out, index * 4, x[word])
        }
        return out
    }

    private fun quarterRound(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[b] = x[b] xor rotateLeft(x[a] + x[d], 7)
        x[c] = x[c] xor rotateLeft(x[b] + x[a], 9)
        x[d] = x[d] xor rotateLeft(x[c] + x[b], 13)
        x[a] = x[a] xor rotateLeft(x[d] + x[c], 18)
    }

    private fun rotateLeft(value: Int, bits: Int): Int =
        (value shl bits) or (value ushr (32 - bits))

    private fun readLittleEndian(
        source: ByteArray,
        sourceOffset: Int,
        target: IntArray,
        targetOffset: Int,
        words: Int
    ) {
        for (index in 0 until words) {
            val offset = sourceOffset + index * 4
            target[targetOffset + index] =
                (source[offset].toInt() and 0xff) or
                    ((source[offset + 1].toInt() and 0xff) shl 8) or
                    ((source[offset + 2].toInt() and 0xff) shl 16) or
                    ((source[offset + 3].toInt() and 0xff) shl 24)
        }
    }

    private fun writeLittleEndian(target: ByteArray, offset: Int, value: Int) {
        target[offset] = value.toByte()
        target[offset + 1] = (value ushr 8).toByte()
        target[offset + 2] = (value ushr 16).toByte()
        target[offset + 3] = (value ushr 24).toByte()
    }

    private fun constantTimeEquals(left: ByteArray, right: ByteArray): Boolean {
        if (left.size != right.size) return false
        var diff = 0
        for (index in left.indices) diff = diff or (left[index].toInt() xor right[index].toInt())
        return diff == 0
    }
}
