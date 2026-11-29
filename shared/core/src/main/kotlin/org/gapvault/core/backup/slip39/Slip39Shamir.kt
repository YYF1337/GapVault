/*
 * 算法移植自 trezor/python-shamir-mnemonic（MIT）。
 * Copyright (c) 2018 Andrew R. Kozlik
 * MIT 许可全文见 Slip39.kt。
 */
package org.gapvault.core.backup.slip39

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 一个 Shamir 共享：横坐标 x 与等值字节数组。 */
internal class RawShare(val x: Int, val data: ByteArray)

/** GF(256) 上的 Shamir 秘密共享与摘要校验。 */
internal object Slip39Shamir {

    private val expTable = IntArray(255)
    private val logTable = IntArray(256)

    init {
        var polynomial = 1
        for (i in 0 until 255) {
            expTable[i] = polynomial
            logTable[polynomial] = i
            polynomial = (polynomial shl 1) xor polynomial
            if (polynomial and 0x100 != 0) {
                polynomial = polynomial xor 0x11B
            }
        }
    }

    fun splitSecret(
        threshold: Int,
        shareCount: Int,
        sharedSecret: ByteArray,
        random: SecureRandom,
    ): List<RawShare> {
        if (threshold < 1) {
            throw Slip39Exception("阈值必须为正数")
        }
        if (threshold > shareCount) {
            throw Slip39Exception("阈值不能大于共享数量")
        }
        if (shareCount > Slip39Constants.MAX_SHARE_COUNT) {
            throw Slip39Exception("共享数量不能超过 ${Slip39Constants.MAX_SHARE_COUNT}")
        }
        if (threshold == 1) {
            return (0 until shareCount).map { RawShare(it, sharedSecret.copyOf()) }
        }

        val randomShareCount = threshold - 2
        val shares = ArrayList<RawShare>(shareCount)
        repeat(randomShareCount) { index ->
            shares += RawShare(index, randomBytes(random, sharedSecret.size))
        }

        val randomPart = randomBytes(random, sharedSecret.size - Slip39Constants.DIGEST_LENGTH_BYTES)
        val digest = createDigest(randomPart, sharedSecret)
        val digestShare = ByteArray(sharedSecret.size)
        digest.copyInto(digestShare, 0)
        randomPart.copyInto(digestShare, Slip39Constants.DIGEST_LENGTH_BYTES)
        randomPart.fill(0)
        digest.fill(0)

        val baseShares = ArrayList<RawShare>(shares.size + 2)
        baseShares += shares
        baseShares += RawShare(Slip39Constants.DIGEST_INDEX, digestShare)
        baseShares += RawShare(Slip39Constants.SECRET_INDEX, sharedSecret)

        for (index in randomShareCount until shareCount) {
            shares += RawShare(index, interpolate(baseShares, index))
        }
        return shares
    }

    fun recoverSecret(threshold: Int, shares: List<RawShare>): ByteArray {
        if (threshold == 1) {
            return shares.first().data.copyOf()
        }
        val sharedSecret = interpolate(shares, Slip39Constants.SECRET_INDEX)
        val digestShare = interpolate(shares, Slip39Constants.DIGEST_INDEX)
        val digest = digestShare.copyOfRange(0, Slip39Constants.DIGEST_LENGTH_BYTES)
        val randomPart = digestShare.copyOfRange(Slip39Constants.DIGEST_LENGTH_BYTES, digestShare.size)
        val expected = createDigest(randomPart, sharedSecret)
        val valid = MessageDigest.isEqual(digest, expected)

        digest.fill(0)
        expected.fill(0)
        randomPart.fill(0)
        digestShare.fill(0)

        if (!valid) {
            sharedSecret.fill(0)
            throw Slip39Exception("共享秘密摘要非法")
        }
        return sharedSecret
    }

    fun interpolate(shares: List<RawShare>, x: Int): ByteArray {
        if (shares.isEmpty()) {
            throw Slip39Exception("共享集合不能为空")
        }
        if (shares.map { it.x }.toSet().size != shares.size) {
            throw Slip39Exception("共享索引必须唯一")
        }
        if (shares.map { it.data.size }.toSet().size != 1) {
            throw Slip39Exception("共享数据长度必须一致")
        }
        shares.firstOrNull { it.x == x }?.let { return it.data.copyOf() }

        var logProduct = 0L
        for (share in shares) {
            logProduct += logTable[share.x xor x]
        }

        val result = ByteArray(shares.first().data.size)
        for (share in shares) {
            var othersLog = 0L
            for (other in shares) {
                othersLog += logTable[share.x xor other.x]
            }
            val logBasisEvaluation = Math.floorMod(
                logProduct - logTable[share.x xor x] - othersLog,
                255L,
            )
            for (i in result.indices) {
                val shareValue = share.data[i].toInt() and 0xFF
                if (shareValue != 0) {
                    val factor = expTable[((logTable[shareValue] + logBasisEvaluation) % 255).toInt()]
                    result[i] = (result[i].toInt() xor factor).toByte()
                }
            }
        }
        return result
    }

    private fun createDigest(randomData: ByteArray, sharedSecret: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(randomData, "HmacSHA256"))
        val full = mac.doFinal(sharedSecret)
        val digest = full.copyOf(Slip39Constants.DIGEST_LENGTH_BYTES)
        full.fill(0)
        return digest
    }

    private fun randomBytes(random: SecureRandom, count: Int): ByteArray =
        ByteArray(count).also { random.nextBytes(it) }
}
