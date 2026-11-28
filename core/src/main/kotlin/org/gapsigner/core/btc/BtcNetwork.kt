package org.gapsigner.core.btc

import org.bitcoindevkit.Network

/** 支持的比特币网络。 */
enum class BtcNetwork(val bdk: Network) {
    MAINNET(Network.BITCOIN),
    TESTNET(Network.TESTNET),
    SIGNET(Network.SIGNET),
    REGTEST(Network.REGTEST)
}
