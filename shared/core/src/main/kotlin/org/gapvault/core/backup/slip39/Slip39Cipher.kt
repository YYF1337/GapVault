/*
 * 算法移植自 trezor/python-shamir-mnemonic（MIT）。
 * Copyright (c) 2018 Andrew R. Kozlik
 * MIT 许可全文见 Slip39.kt。
 */
package org.gapvault.core.backup.slip39

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** SLIP-39 Feistel 加密与 PBKDF2-HMAC-SHA256。 */
internal object Slip39Cipher {

    fun encrypt(
        masterSecret: ByteArray,
        passphrase: ByteArray,
        iterationExponent: Int,
        identifier: Int,
        extendable: Boolean,
    ): ByteArray {
        validateForEncryption(masterSecret, passphrase, iterationExponent)
        return feistel(masterSecret, passphrase, iterationExponent, identifier, extendable, decrypting = false)
    }

    fun decrypt(
        encryptedMasterSecret: ByteArray,
        passphrase: ByteArray,
        iterationExponent: Int,
        identifier: Int,
        extendable: Boolean,
    ): ByteArray {
        if (encryptedMasterSecret.size % 2 != 0) {
            throw Slip39Exception("加密主秘密的字节数必须为偶数")
        }
        return feistel(encryptedMasterSecret, passphrase, iterationExponent, identifier, extendable, decrypting = true)
    }

    private fun feistel(
        input: ByteArray,
        passphrase: ByteArray,
        iterationExponent: Int,
        identifier: Int,
        extendable: Boolean,
        decrypting: Boolean,
    ): ByteArray {
        val half = input.size / 2
        var left = input.copyOfRange(0, half)
        var right = input.copyOfRange(half, input.size)
        val salt = salt(identifier, extendable)

        val rounds = if (decrypting) {
            (Slip39Constants.ROUND_COUNT - 1) downTo 0
        } else {
            0 until Slip39Constants.ROUND_COUNT
        }
        for (round in rounds) {
            val f = roundFunction(round, passphrase, iterationExponent, salt, right)
            val nextLeft = right
            val nextRight = xor(left, f)
            left.fill(0)
            f.fill(0)
            left = nextLeft
            right = nextRight
        }

        val result = right + left
        left.fill(0)
        right.fill(0)
        salt.fill(0)
        return result
    }

    private fun validateForEncryption(
        masterSecret: ByteArray,
        passphrase: ByteArray,
        iterationExponent: Int,
    ) {
        if (iterationExponent < 0 || iterationExponent >= (1 shl Slip39Constants.ITERATION_EXP_LENGTH_BITS)) {
            throw Slip39Exception("迭代指数必须在 0 到 15 之间")
        }
        if (masterSecret.size * 8 < Slip39Constants.MIN_STRENGTH_BITS) {
            throw Slip39Exception("主秘密长度至少为 ${Slip39Constants.MIN_STRENGTH_BITS} 位")
        }
        if (masterSecret.size % 2 != 0) {
            throw Slip39Exception("主秘密字节数必须为偶数")
        }
        if (passphrase.any { it.toInt() !in 32..126 }) {
            throw Slip39Exception("口令只能包含可打印 ASCII 字符")
        }
    }

    private fun salt(identifier: Int, extendable: Boolean): ByteArray {
        if (extendable) {
            return ByteArray(0)
        }
        val customization = Slip39Constants.CUSTOMIZATION_STRING_ORIG
        val result = ByteArray(customization.size + 2)
        customization.copyInto(result)
        result[customization.size] = (identifier ushr 8).toByte()
        result[customization.size + 1] = identifier.toByte()
        return result
    }

    private fun roundFunction(
        round: Int,
        passphrase: ByteArray,
        iterationExponent: Int,
        salt: ByteArray,
        right: ByteArray,
    ): ByteArray {
        val password = ByteArray(1 + passphrase.size)
        password[0] = round.toByte()
        passphrase.copyInto(password, 1)
        val roundSalt = salt + right
        val iterations = (Slip39Constants.BASE_ITERATION_COUNT shl iterationExponent) / Slip39Constants.ROUND_COUNT
        val result = try {
            pbkdf2HmacSha256(password, roundSalt, iterations, right.size)
        } finally {
            password.fill(0)
            roundSalt.fill(0)
        }
        return result
    }

    private fun pbkdf2HmacSha256(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        derivedLength: Int,
    ): ByteArray {
        if (derivedLength !in 1..32) {
            throw Slip39Exception("PBKDF2 输出长度非法")
        }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val block = u.copyOf()
        for (i in 1 until iterations) {
            u = mac.doFinal(u)
            for (j in block.indices) {
                block[j] = (block[j].toInt() xor u[j].toInt()).toByte()
            }
        }
        u.fill(0)
        val result = block.copyOf(derivedLength)
        block.fill(0)
        return result
    }

    private fun xor(first: ByteArray, second: ByteArray): ByteArray {
        val result = ByteArray(first.size)
        for (i in first.indices) {
            result[i] = (first[i].toInt() xor second[i].toInt()).toByte()
        }
        return result
    }
}
