package org.gapvault.core.vault

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork

/** 冷端保存的 BTC 单签钱包配置；只含公钥描述符与种子引用。 */
data class BtcSingleSigProfile(
    val id: String,
    val label: String,
    val network: BtcNetwork,
    val addressType: BtcAddressType,
    val account: Int,
    val localSeedId: String,
    val fingerprint: String,
    val receiveDescriptor: String,
    val changeDescriptor: String,
    val note: String = "",
    val createdAt: Long = 0L
)
