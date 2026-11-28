package org.gapsigner.core.btc

/**
 * BIP-380 描述符校验和。
 * 实现依据 Bitcoin Core 的 descriptor checksum 算法。
 */
object DescriptorChecksum {

    private const val INPUT_CHARSET =
        "0123456789()[],'/*abcdefgh@:\$%{}IJKLMNOPQRSTUVWXYZ&+-.;<=>?!^_|~ijklmnopqrstuvwxyzABCDEFGH`#\"\\ "

    private const val CHECKSUM_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    fun compute(descriptor: String): String {
        var c = 1L
        var cls = 0
        var clsCount = 0

        for (ch in descriptor) {
            val pos = INPUT_CHARSET.indexOf(ch)
            require(pos >= 0) { "描述符包含非法字符: $ch" }
            c = polymod(c, pos and 31)
            cls = cls * 3 + (pos shr 5)
            if (++clsCount == 3) {
                c = polymod(c, cls)
                cls = 0
                clsCount = 0
            }
        }

        if (clsCount > 0) c = polymod(c, cls)
        repeat(8) { c = polymod(c, 0) }
        c = c xor 1L

        val out = StringBuilder(8)
        for (i in 0 until 8) {
            out.append(CHECKSUM_CHARSET[((c shr (5 * (7 - i))) and 31L).toInt()])
        }
        return out.toString()
    }

    private fun polymod(seed: Long, value: Int): Long {
        var c = seed
        val top = c shr 35
        c = ((c and 0x7ffffffffL) shl 5) xor value.toLong()
        if (top and 1L != 0L) c = c xor 0xf5dee51989L
        if (top and 2L != 0L) c = c xor 0xa9fdca3312L
        if (top and 4L != 0L) c = c xor 0x1bab10e32dL
        if (top and 8L != 0L) c = c xor 0x3706b1677aL
        if (top and 16L != 0L) c = c xor 0x644d626ffdL
        return c
    }
}
