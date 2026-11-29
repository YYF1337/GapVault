package org.gapvault.core.utxo

import org.gapvault.core.chain.Base58

/** Zcash 地址类型。 */
enum class ZcashAddressKind {
    /** t1 透明地址，可查询、可签名。 */
    TRANSPARENT_P2PKH,

    /** t3 透明 P2SH，本项目不构造该脚本，无法签名。 */
    TRANSPARENT_P2SH,

    /** zs1 / ztest 开头的 Sapling 屏蔽地址。 */
    SHIELDED_SAPLING,

    /** 统一地址且含透明 P2PKH 接收者：可向其透明接收者付款。 */
    UNIFIED_WITH_TRANSPARENT,

    /** 统一地址但只有屏蔽接收者：本钱包无法付款。 */
    UNIFIED_SHIELDED_ONLY,

    /** 格式或校验和不合法。 */
    INVALID
}

/**
 * Zcash 地址分类。
 *
 * 透明地址做 Base58 校验和验证，统一地址走 ZIP-316（Bech32m + F4Jumble + TLV），
 * Sapling 地址做 Bech32 校验。屏蔽交易本身需要 Sapling / Orchard 证明系统，
 * 不在本钱包的离线签名范围内，因此这里只做识别与透明接收者提取。
 */
object ZcashAddress {

    private val T1_PREFIX = byteArrayOf(0x1C, 0xB8.toByte())
    private val T3_PREFIX = byteArrayOf(0x1C, 0xBD.toByte())

    fun classify(text: String): ZcashAddressKind {
        val address = text.trim()
        if (address.isEmpty() || address.any { it.isWhitespace() }) return ZcashAddressKind.INVALID
        return when {
            address.startsWith("u1") || address.startsWith("utest") || address.startsWith("uregtest") -> {
                val unified = ZcashUnifiedAddress.decode(address)
                    ?: return ZcashAddressKind.INVALID
                if (unified.transparentP2pkh != null) {
                    ZcashAddressKind.UNIFIED_WITH_TRANSPARENT
                } else {
                    ZcashAddressKind.UNIFIED_SHIELDED_ONLY
                }
            }
            address.startsWith("zs1") || address.startsWith("ztest") || address.startsWith("zregtest") ->
                if (ZcashUnifiedAddress.isSaplingAddress(address)) {
                    ZcashAddressKind.SHIELDED_SAPLING
                } else {
                    ZcashAddressKind.INVALID
                }
            address.startsWith("t1") ->
                if (hasPrefix(address, T1_PREFIX)) ZcashAddressKind.TRANSPARENT_P2PKH
                else ZcashAddressKind.INVALID
            address.startsWith("t3") ->
                if (hasPrefix(address, T3_PREFIX)) ZcashAddressKind.TRANSPARENT_P2SH
                else ZcashAddressKind.INVALID
            else -> ZcashAddressKind.INVALID
        }
    }

    /** 是否为本项目可查询、可签名的透明地址（t1）。 */
    fun isSpendableTransparent(text: String): Boolean =
        classify(text) == ZcashAddressKind.TRANSPARENT_P2PKH

    /**
     * 付款时使用的透明接收地址。
     *
     * t1 原样返回；含透明接收者的统一地址返回其 t1 形式；其余返回 null。
     */
    fun transparentRecipient(text: String): String? {
        val address = text.trim()
        return when (classify(address)) {
            ZcashAddressKind.TRANSPARENT_P2PKH -> address
            ZcashAddressKind.UNIFIED_WITH_TRANSPARENT ->
                ZcashUnifiedAddress.decode(address)?.let { ZcashUnifiedAddress.transparentAddress(it) }
            else -> null
        }
    }

    private fun hasPrefix(address: String, prefix: ByteArray): Boolean = runCatching {
        val payload = Base58.decodeCheck(address)
        payload.size == 22 && payload[0] == prefix[0] && payload[1] == prefix[1]
    }.getOrDefault(false)
}
