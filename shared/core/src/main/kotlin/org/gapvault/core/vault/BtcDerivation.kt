package org.gapvault.core.vault

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType

/**
 * BTC 多签账户派生路径。
 *
 * 采用 BIP48：`m/48'/coin'/account'/script'`，
 * P2WSH 使用 `script'=2'`，P2SH-P2WSH 使用 `1'`，P2SH 使用 `0'`。
 */
object BtcDerivation {

    fun coinType(network: BtcNetwork): Int =
        if (network == BtcNetwork.MAINNET) 0 else 1

    fun accountPath(network: BtcNetwork, scriptType: ScriptType, account: Int = 0): String {
        require(account >= 0) { "账户索引不能为负" }
        val script = when (scriptType) {
            ScriptType.P2WSH -> 2
            ScriptType.P2SH_P2WSH -> 1
            ScriptType.P2SH -> 0
        }
        return "m/48'/${coinType(network)}'/$account'/$script'"
    }

    /** 单签账户路径：`m/purpose'/coin'/account'`。 */
    fun singleSigAccountPath(
        network: BtcNetwork,
        addressType: BtcAddressType,
        account: Int = 0
    ): String {
        require(account >= 0) { "账户索引不能为负" }
        return "m/${addressType.purpose}'/${coinType(network)}'/$account'"
    }

    /** 单签完整路径：`m/purpose'/coin'/account'/change/index`。 */
    fun singleSigAddressPath(
        network: BtcNetwork,
        addressType: BtcAddressType,
        account: Int = 0,
        change: Boolean = false,
        index: Int = 0
    ): String {
        require(index >= 0) { "地址索引不能为负" }
        return "${singleSigAccountPath(network, addressType, account)}/${if (change) 1 else 0}/$index"
    }
}
