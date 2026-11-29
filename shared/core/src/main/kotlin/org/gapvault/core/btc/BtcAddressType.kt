package org.gapvault.core.btc

/** BTC 单签地址类型；purpose 对应 BIP44/49/84/86。 */
enum class BtcAddressType(val purpose: Int) {
    LEGACY(44),
    NESTED_SEGWIT(49),
    NATIVE_SEGWIT(84),
    TAPROOT(86)
}
