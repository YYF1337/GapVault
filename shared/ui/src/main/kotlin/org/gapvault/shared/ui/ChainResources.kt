package org.gapvault.shared.ui

import org.gapvault.core.chain.Chain
import org.gapvault.core.network.NetworkDescriptor

/**
 * 链与 EVM 网络的图标资源映射。
 *
 * 图标资源位于 shared:ui 的 `drawable-nodpi`，冷端与观察端共用同一份，
 * 避免两端映射表与素材各自漂移。未配置图标的链返回 null，由 [ChainIcon] 兜底。
 */
fun chainIconRes(chain: Chain): Int? = when (chain) {
    Chain.BTC -> R.drawable.ic_chain_btc
    Chain.EVM -> R.drawable.ic_chain_evm
    Chain.TRON -> R.drawable.ic_chain_tron
    Chain.COSMOS -> R.drawable.ic_chain_cosmos
    Chain.SOLANA -> R.drawable.ic_chain_solana
    Chain.XRP -> R.drawable.ic_chain_xrp
    Chain.TON -> R.drawable.ic_chain_ton
    Chain.LTC -> R.drawable.ic_chain_litecoin
    Chain.DOGE -> R.drawable.ic_chain_dogecoin
    Chain.BCH -> R.drawable.ic_chain_bitcoincash
    Chain.ZEC -> R.drawable.ic_chain_zcash
    Chain.XLM -> R.drawable.ic_chain_stellar
    Chain.XMR -> R.drawable.ic_chain_monero
    Chain.SUBSTRATE -> R.drawable.ic_chain_substrate
    Chain.CARDANO -> R.drawable.ic_chain_cardano
    Chain.SUI -> R.drawable.ic_chain_sui
    Chain.APTOS -> R.drawable.ic_chain_aptos
    Chain.CKB -> R.drawable.ic_chain_ckb
    Chain.FILECOIN -> R.drawable.ic_chain_fil
    Chain.NEAR -> R.drawable.ic_chain_near
    else -> null
}

/** EVM 网络 → 专属图标；非 EVM 或未配置时回落到所属链图标。 */
fun networkIconRes(network: NetworkDescriptor): Int? = when (network.evmChainId) {
    1L -> R.drawable.ic_net_1
    10L -> R.drawable.ic_net_10
    25L -> R.drawable.ic_net_25
    56L -> R.drawable.ic_net_56
    61L -> R.drawable.ic_net_61
    137L -> R.drawable.ic_net_137
    143L -> R.drawable.ic_net_143
    196L -> R.drawable.ic_net_196
    204L -> R.drawable.ic_net_204
    324L -> R.drawable.ic_net_324
    999L -> R.drawable.ic_net_999
    5000L -> R.drawable.ic_net_5000
    8453L -> R.drawable.ic_net_8453
    9745L -> R.drawable.ic_net_9745
    42161L -> R.drawable.ic_net_42161
    43114L -> R.drawable.ic_net_43114
    57073L -> R.drawable.ic_net_57073
    59144L -> R.drawable.ic_net_59144
    81457L -> R.drawable.ic_net_81457
    534352L -> R.drawable.ic_net_534352
    else -> chainIconRes(network.chain)
}
