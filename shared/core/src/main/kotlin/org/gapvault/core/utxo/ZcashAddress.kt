package org.gapvault.core.utxo

import org.gapvault.core.chain.Base58

/** Zcash 地址类型。本项目只支持透明 P2PKH（t1）。 */
enum class ZcashAddressKind {
    /** t1 透明地址，可查询、可签名。 */
    TRANSPARENT_P2PKH,

    /** t3 透明 P2SH，本项目不构造该脚本，无法签名。 */
    TRANSPARENT_P2SH,

    /** zs1 / ztest 开头的 Sapling 屏蔽地址。 */
    SHIELDED_SAPLING,

    /** u1 / utest 开头的 Unified 地址（含屏蔽组件）。 */
    UNIFIED,

    /** 格式或校验和不合法。 */
    INVALID
}

/**
 * Zcash 地址分类。
 *
 * 只做类型判定与透明地址完整性校验，不解析屏蔽地址内容：
 * 屏蔽交易需要 Sapling / Orchard 证明系统，超出本钱包的离线签名范围。
 */
object ZcashAddress {

    private val T1_PREFIX = byteArrayOf(0x1C, 0xB8.toByte())
    private val T3_PREFIX = byteArrayOf(0x1C, 0xBD.toByte())

    fun classify(text: String): ZcashAddressKind {
        val address = text.trim()
        if (address.isEmpty() || address.any { it.isWhitespace() }) return ZcashAddressKind.INVALID
        return when {
            address.startsWith("u1") || address.startsWith("utest") ->
                ZcashAddressKind.UNIFIED
            address.startsWith("zs1") || address.startsWith("ztest") || address.startsWith("zregtest") ->
                ZcashAddressKind.SHIELDED_SAPLING
            address.startsWith("t1") ->
                if (hasPrefix(address, T1_PREFIX)) ZcashAddressKind.TRANSPARENT_P2PKH
                else ZcashAddressKind.INVALID
            address.startsWith("t3") ->
                if (hasPrefix(address, T3_PREFIX)) ZcashAddressKind.TRANSPARENT_P2SH
                else ZcashAddressKind.INVALID
            else -> ZcashAddressKind.INVALID
        }
    }

    /** 是否为本项目可查询、可签名的透明地址。 */
    fun isSpendableTransparent(text: String): Boolean =
        classify(text) == ZcashAddressKind.TRANSPARENT_P2PKH

    private fun hasPrefix(address: String, prefix: ByteArray): Boolean = runCatching {
        val payload = Base58.decodeCheck(address)
        payload.size == 22 && payload[0] == prefix[0] && payload[1] == prefix[1]
    }.getOrDefault(false)
}
