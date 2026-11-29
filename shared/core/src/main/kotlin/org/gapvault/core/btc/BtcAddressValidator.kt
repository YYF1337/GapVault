package org.gapvault.core.btc

import org.bitcoindevkit.Address

/**
 * Bitcoin 地址校验。
 *
 * 只做语法与网络校验（含 Bech32/Bech32m 校验和），不判断脚本是否可花费。
 * 观察端在构造 PSBT 前用它与界面联动，避免把错误留到冷端才暴露。
 */
object BtcAddressValidator {

    fun isValid(address: String, network: BtcNetwork = BtcNetwork.MAINNET): Boolean {
        val trimmed = address.trim()
        if (trimmed.isEmpty() || trimmed.length > 100) return false
        return runCatching { Address(trimmed, network.bdk) }.isSuccess
    }
}
