package org.gapvault.view.watch

import org.bitcoindevkit.Address
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.chain.Base58
import org.gapvault.core.chain.Bech32
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.monero.MoneroAddress
import org.gapvault.core.monero.MoneroNetwork
import org.gapvault.core.ton.TonAddress
import org.gapvault.core.utxo.ZcashAddress
import org.gapvault.core.utxo.ZcashAddressKind

/** 手动添加观察地址时的链地址格式校验。 */
internal object WatchAddressParser {

    /** 地址被拒绝的具体原因；用于把格式错误翻译成可理解的提示。 */
    enum class Rejection { ZEC_SHIELDED, ZEC_UNIFIED, ZEC_P2SH, GENERIC }
    private val BASE58 = Regex("^[1-9A-HJ-NP-Za-km-z]+$")

    /** 地址校验失败时的人类可读原因；仅对 Zcash 细分类型。 */
    fun rejectionOf(chain: Chain, raw: String): Rejection {
        if (chain != Chain.ZEC) return Rejection.GENERIC
        return when (ZcashAddress.classify(raw)) {
            ZcashAddressKind.SHIELDED_SAPLING -> Rejection.ZEC_SHIELDED
            ZcashAddressKind.UNIFIED_WITH_TRANSPARENT,
            ZcashAddressKind.UNIFIED_SHIELDED_ONLY -> Rejection.ZEC_UNIFIED
            ZcashAddressKind.TRANSPARENT_P2SH -> Rejection.ZEC_P2SH
            else -> Rejection.GENERIC
        }
    }

    /** 返回规范化地址；格式不符返回 null。 */
    fun normalize(chain: Chain, raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        return runCatching {
            when (chain) {
                Chain.BTC -> Address(text, BtcNetwork.MAINNET.bdk).toString()
                Chain.EVM -> require(text.matches(Regex("0x[0-9a-fA-F]{40}"))).let { text.lowercase() }
                Chain.TRON -> {
                    val payload = Base58.decodeCheck(text)
                    require(payload.size == 21 && payload[0] == 0x41.toByte())
                    text
                }
                Chain.SOLANA -> {
                    require(text.length in 32..44 && BASE58.matches(text))
                    require(Base58.decode(text).size == 32)
                    text
                }
                Chain.COSMOS -> {
                    val decoded = Bech32.decode(text)
                    require(decoded.hrp == "cosmos" && decoded.data.size == 20)
                    require(decoded.variant == Bech32.Variant.BECH32)
                    text.lowercase()
                }
                Chain.XRP -> if (text.startsWith("X")) {
                    require(text.length in 47..49 && BASE58.matches(text))
                    text
                } else {
                    val payload = Base58.decodeRippleCheck(text)
                    require(payload.size == 21 && payload[0] == 0x00.toByte())
                    text
                }
                Chain.TON -> TonAddress.parse(text).format(bounceable = false)
                Chain.LTC -> {
                    val bech32 = runCatching { bech32Hrp(text) }.getOrNull()
                    if (bech32 == "ltc") {
                        text.lowercase()
                    } else {
                        val payload = Base58.decodeCheck(text)
                        require(payload.size == 21 && payload[0] in listOf(
                            0x30.toByte(), 0x32.toByte(), 0x05.toByte()
                        ))
                        text
                    }
                }
                Chain.DOGE -> {
                    val payload = Base58.decodeCheck(text)
                    require(payload.size == 21 && payload[0] == 0x1e.toByte())
                    text
                }
                Chain.BCH -> if (text.lowercase().startsWith("bitcoincash:")) {
                    require(text == text.lowercase() || text == text.uppercase())
                    val payload = ChainAddresses.cashaddrDecode(text)
                    require(payload.size == 21 && payload[0] == 0.toByte())
                    text.lowercase()
                } else {
                    val payload = Base58.decodeCheck(text)
                    require(payload.size == 21 && payload[0] == 0x00.toByte())
                    text
                }
                Chain.ZEC -> {
                    // 只接受透明 P2PKH（t1）；t3、zs1、u1 在下方拒绝分类中给出明确原因。
                    require(ZcashAddress.isSpendableTransparent(text))
                    text
                }
                Chain.FILECOIN -> {
                    require(ChainAddresses.isFilecoinAddress(text))
                    text
                }
                Chain.CKB -> {
                    val decoded = Bech32.decode(text, maxLength = 1023)
                    require(decoded.hrp == "ckb")
                    val data = decoded.data
                    require(when (data.first().toInt()) {
                        0 -> decoded.variant == Bech32.Variant.BECH32M && data.size >= 34
                        1 -> decoded.variant == Bech32.Variant.BECH32 && data.size == 22 &&
                            data[1].toInt() in 0..2
                        2, 4 -> decoded.variant == Bech32.Variant.BECH32 && data.size >= 33
                        else -> false
                    })
                    text.lowercase()
                }
                Chain.XLM -> {
                    require(ChainAddresses.isStellarAccount(text))
                    text
                }
                Chain.NEAR -> {
                    require(
                        text.matches(Regex("^[0-9a-fA-F]{64}$")) ||
                            text.matches(Regex("^[a-z0-9._-]{2,64}\\.near$"))
                    )
                    text.lowercase()
                }
                Chain.SUI, Chain.APTOS ->
                    require(text.matches(Regex("^0x[0-9a-fA-F]{1,64}$"))).let { text.lowercase() }
                Chain.CARDANO ->
                    require(text.matches(Regex("^(addr|addr_test|stake|stake_test)1[0-9a-z]{20,}$")))
                        .let { text }
                Chain.SUBSTRATE -> {
                    require(text.length in 47..49 && BASE58.matches(text))
                    require(Base58.decode(text).size in 32..35)
                    text
                }
                Chain.HBAR -> require(text.matches(Regex("^0\\.0\\.\\d{1,10}$"))).let { text }
                Chain.XMR -> {
                    // 前缀 + 校验和 + 类型全部校验，避免把篡改或跨网络地址当观察钱包。
                    require(MoneroAddress.isValid(text, MoneroNetwork.MAINNET))
                    text
                }
            }
        }.getOrNull()
    }

    private fun bech32Hrp(text: String): String = Bech32.decodeWords(text).first
}
