/*
 * 算法移植自 trezor/python-shamir-mnemonic（MIT）。
 * Copyright (c) 2018 Andrew R. Kozlik
 * MIT 许可全文见 Slip39.kt。
 */
package org.gapvault.core.backup.slip39

import java.math.BigInteger

internal object Slip39Constants {
    const val RADIX_BITS = 10
    const val RADIX = 1 shl RADIX_BITS
    const val ID_LENGTH_BITS = 15
    const val EXTENDABLE_FLAG_LENGTH_BITS = 1
    const val ITERATION_EXP_LENGTH_BITS = 4
    const val ID_EXP_LENGTH_WORDS = 2
    const val MAX_SHARE_COUNT = 16
    const val CHECKSUM_LENGTH_WORDS = 3
    const val DIGEST_LENGTH_BYTES = 4
    const val METADATA_LENGTH_WORDS = 7
    const val MIN_STRENGTH_BITS = 128
    const val MIN_MNEMONIC_LENGTH_WORDS = 20
    const val BASE_ITERATION_COUNT = 10_000
    const val ROUND_COUNT = 4
    const val SECRET_INDEX = 255
    const val DIGEST_INDEX = 254

    val CUSTOMIZATION_STRING_ORIG: ByteArray = "shamir".toByteArray(Charsets.US_ASCII)
    val CUSTOMIZATION_STRING_EXTENDABLE: ByteArray = "shamir_extendable".toByteArray(Charsets.US_ASCII)

    fun customizationString(extendable: Boolean): ByteArray =
        if (extendable) CUSTOMIZATION_STRING_EXTENDABLE else CUSTOMIZATION_STRING_ORIG
}

internal data class ShareCommonParameters(
    val identifier: Int,
    val extendable: Boolean,
    val iterationExponent: Int,
    val groupThreshold: Int,
    val groupCount: Int,
)

internal data class ShareGroupParameters(
    val identifier: Int,
    val extendable: Boolean,
    val iterationExponent: Int,
    val groupIndex: Int,
    val groupThreshold: Int,
    val groupCount: Int,
    val memberThreshold: Int,
)

/** 单个 SLIP-39 共享及其元数据。 */
internal class Share(
    val identifier: Int,
    val extendable: Boolean,
    val iterationExponent: Int,
    val groupIndex: Int,
    val groupThreshold: Int,
    val groupCount: Int,
    val index: Int,
    val memberThreshold: Int,
    val value: ByteArray,
) {

    fun commonParameters(): ShareCommonParameters =
        ShareCommonParameters(identifier, extendable, iterationExponent, groupThreshold, groupCount)

    fun groupParameters(): ShareGroupParameters =
        ShareGroupParameters(
            identifier,
            extendable,
            iterationExponent,
            groupIndex,
            groupThreshold,
            groupCount,
            memberThreshold,
        )

    fun mnemonic(): String = encodeWords().joinToString(" ") { Slip39Wordlist.wordAt(it) }

    /** 用于集合去重的稳定键。 */
    fun contentKey(): String = buildString {
        append(identifier).append(':')
        append(extendable).append(':')
        append(iterationExponent).append(':')
        append(groupIndex).append(':')
        append(groupThreshold).append(':')
        append(groupCount).append(':')
        append(index).append(':')
        append(memberThreshold).append(':')
        append(value.toHexString())
    }

    private fun encodeWords(): IntArray {
        val valueWordCount = bitsToWords(value.size * 8)
        val data = IntArray(Slip39Constants.ID_EXP_LENGTH_WORDS + 2 + valueWordCount)

        var idExp = identifier.toLong() shl
            (Slip39Constants.ITERATION_EXP_LENGTH_BITS + Slip39Constants.EXTENDABLE_FLAG_LENGTH_BITS)
        idExp += (if (extendable) 1L else 0L) shl Slip39Constants.ITERATION_EXP_LENGTH_BITS
        idExp += iterationExponent.toLong()
        writeLongToWordIndices(idExp, Slip39Constants.ID_EXP_LENGTH_WORDS).copyInto(data, 0)

        var params = groupIndex.toLong()
        params = (params shl 4) + (groupThreshold - 1)
        params = (params shl 4) + (groupCount - 1)
        params = (params shl 4) + index
        params = (params shl 4) + (memberThreshold - 1)
        writeLongToWordIndices(params, 2).copyInto(data, Slip39Constants.ID_EXP_LENGTH_WORDS)

        writeBigIntegerToWordIndices(BigInteger(1, value), valueWordCount)
            .copyInto(data, Slip39Constants.ID_EXP_LENGTH_WORDS + 2)

        val checksum = Rs1024.createChecksum(data, Slip39Constants.customizationString(extendable))
        return data + checksum
    }

    companion object {

        fun fromMnemonic(mnemonic: String): Share {
            val indices = Slip39Wordlist.mnemonicToIndices(mnemonic)
            if (indices.size < Slip39Constants.MIN_MNEMONIC_LENGTH_WORDS) {
                throw Slip39Exception("助记词长度非法：至少需要 ${Slip39Constants.MIN_MNEMONIC_LENGTH_WORDS} 个单词")
            }
            val paddingLength =
                (Slip39Constants.RADIX_BITS * (indices.size - Slip39Constants.METADATA_LENGTH_WORDS)) % 16
            if (paddingLength > 8) {
                throw Slip39Exception("助记词长度非法")
            }

            val idExp = readLongFromWordIndices(indices, 0, Slip39Constants.ID_EXP_LENGTH_WORDS)
            val identifier = (idExp ushr
                (Slip39Constants.EXTENDABLE_FLAG_LENGTH_BITS + Slip39Constants.ITERATION_EXP_LENGTH_BITS)).toInt()
            val extendable = ((idExp ushr Slip39Constants.ITERATION_EXP_LENGTH_BITS) and 1L) == 1L
            val iterationExponent = (idExp and 0xFL).toInt()

            if (!Rs1024.verifyChecksum(indices, Slip39Constants.customizationString(extendable))) {
                throw Slip39Exception("助记词校验和非法：${mnemonicPrefix(mnemonic)}")
            }

            val paramsInt = readLongFromWordIndices(
                indices,
                Slip39Constants.ID_EXP_LENGTH_WORDS,
                Slip39Constants.ID_EXP_LENGTH_WORDS + 2,
            )
            val params = intToNibbles(paramsInt, 5)
            val groupIndex = params[0]
            val groupThreshold = params[1] + 1
            val groupCount = params[2] + 1
            val index = params[3]
            val memberThreshold = params[4] + 1
            if (groupCount < groupThreshold) {
                throw Slip39Exception("助记词组阈值大于组数量：${mnemonicPrefix(mnemonic)}")
            }

            val valueData = indices.copyOfRange(
                Slip39Constants.ID_EXP_LENGTH_WORDS + 2,
                indices.size - Slip39Constants.CHECKSUM_LENGTH_WORDS,
            )
            val valueByteCount = bitsToBytes(Slip39Constants.RADIX_BITS * valueData.size - paddingLength)
            var valueInt = BigInteger.ZERO
            for (wordIndex in valueData) {
                valueInt = valueInt.shiftLeft(Slip39Constants.RADIX_BITS)
                    .or(BigInteger.valueOf(wordIndex.toLong()))
            }
            if (valueInt.bitLength() > valueByteCount * 8) {
                throw Slip39Exception("助记词填充非法：${mnemonicPrefix(mnemonic)}")
            }

            return Share(
                identifier = identifier,
                extendable = extendable,
                iterationExponent = iterationExponent,
                groupIndex = groupIndex,
                groupThreshold = groupThreshold,
                groupCount = groupCount,
                index = index,
                memberThreshold = memberThreshold,
                value = bigIntegerToFixedBytes(valueInt, valueByteCount),
            )
        }

        private fun mnemonicPrefix(mnemonic: String): String =
            mnemonic.trim().split(Regex("\\s+")).take(Slip39Constants.ID_EXP_LENGTH_WORDS + 2)
                .joinToString(" ") + " ..."
    }
}

/** RS1024 纠错码，用于助记词校验和。 */
internal object Rs1024 {

    private val GENERATOR = intArrayOf(
        0xE0E040, 0x1C1C080, 0x3838100, 0x7070200, 0xE0E0009,
        0x1C0C2412, 0x38086C24, 0x3090FC48, 0x21B1F890, 0x3F3F120,
    )

    fun createChecksum(data: IntArray, customizationString: ByteArray): IntArray {
        val values = IntArray(customizationString.size + data.size + Slip39Constants.CHECKSUM_LENGTH_WORDS)
        customizationString.copyIntoAsInts(values)
        data.copyInto(values, customizationString.size)
        val polymod = polymod(values) xor 1
        return IntArray(Slip39Constants.CHECKSUM_LENGTH_WORDS) { i ->
            (polymod ushr (Slip39Constants.RADIX_BITS * (Slip39Constants.CHECKSUM_LENGTH_WORDS - 1 - i))) and 1023
        }
    }

    fun verifyChecksum(data: IntArray, customizationString: ByteArray): Boolean {
        val values = IntArray(customizationString.size + data.size)
        customizationString.copyIntoAsInts(values)
        data.copyInto(values, customizationString.size)
        return polymod(values) == 1
    }

    private fun ByteArray.copyIntoAsInts(destination: IntArray) {
        for (i in indices) {
            destination[i] = this[i].toInt() and 0xFF
        }
    }

    private fun polymod(values: IntArray): Int {
        var chk = 1
        for (value in values) {
            val top = chk ushr 20
            chk = ((chk and 0xFFFFF) shl Slip39Constants.RADIX_BITS) xor value
            for (i in 0 until 10) {
                if (((top ushr i) and 1) != 0) {
                    chk = chk xor GENERATOR[i]
                }
            }
        }
        return chk
    }
}

internal fun bitsToBytes(bits: Int): Int = (bits + 7) / 8

internal fun bitsToWords(bits: Int): Int = (bits + Slip39Constants.RADIX_BITS - 1) / Slip39Constants.RADIX_BITS

private fun writeLongToWordIndices(value: Long, length: Int): IntArray {
    val result = IntArray(length)
    var remaining = value
    for (i in length - 1 downTo 0) {
        result[i] = (remaining and 0x3FFL).toInt()
        remaining = remaining ushr Slip39Constants.RADIX_BITS
    }
    return result
}

private fun writeBigIntegerToWordIndices(value: BigInteger, length: Int): IntArray {
    val mask = BigInteger.valueOf(1023)
    val result = IntArray(length)
    var remaining = value
    for (i in length - 1 downTo 0) {
        result[i] = remaining.and(mask).toInt()
        remaining = remaining.shiftRight(Slip39Constants.RADIX_BITS)
    }
    return result
}

private fun readLongFromWordIndices(indices: IntArray, fromIndex: Int, toIndex: Int): Long {
    var value = 0L
    for (i in fromIndex until toIndex) {
        value = value * Slip39Constants.RADIX + indices[i]
    }
    return value
}

private fun intToNibbles(value: Long, length: Int): IntArray {
    val result = IntArray(length)
    var remaining = value
    for (i in length - 1 downTo 0) {
        result[i] = (remaining and 0xFL).toInt()
        remaining = remaining ushr 4
    }
    return result
}

private fun bigIntegerToFixedBytes(value: BigInteger, length: Int): ByteArray {
    val raw = value.toByteArray()
    val result = ByteArray(length)
    val copyLength = minOf(raw.size, length)
    raw.copyInto(result, length - copyLength, raw.size - copyLength, raw.size)
    return result
}

private const val HEX_DIGITS = "0123456789abcdef"

private fun ByteArray.toHexString(): String = buildString(size * 2) {
    for (byte in this@toHexString) {
        val value = byte.toInt() and 0xFF
        append(HEX_DIGITS[value ushr 4])
        append(HEX_DIGITS[value and 0xF])
    }
}
