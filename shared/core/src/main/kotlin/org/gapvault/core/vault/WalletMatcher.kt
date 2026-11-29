package org.gapvault.core.vault

import org.gapvault.core.btc.BtcMultisigWallet
import org.gapvault.core.btc.BtcSingleSigWallet
import org.gapvault.core.btc.PsbtDecoder
import org.gapvault.core.util.Base64Codec

/**
 * 依据 PSBT 内的 BIP32 派生指纹匹配钱包。
 *
 * 观察端在输入中写入 `PSBT_IN_BIP32_DERIVATION` 时，
 * 冷端无需查询链上状态即可确定应使用哪套种子；
 * 缺少派生信息时回退到输入脚本匹配。
 */
object WalletMatcher {

    /** 提取 PSBT 输入中出现的主密钥指纹。 */
    fun fingerprints(psbtBase64: String): Set<String> =
        PsbtDecoder.decode(Base64Codec.decode(psbtBase64))
            .inputs
            .flatMap { it.bip32Fingerprints }
            .map { it.lowercase() }
            .toSet()

    /** 返回包含本机指纹的钱包；无指纹时按输入脚本归属匹配。 */
    fun match(profiles: List<WalletProfile>, psbtBase64: String): List<WalletProfile> {
        val fingerprints = fingerprints(psbtBase64)
        if (fingerprints.isNotEmpty()) {
            return profiles.filter { it.normalizedFingerprint() in fingerprints }
        }
        return profiles.filter { matchesInputScripts(it, psbtBase64) }
    }

    private fun matchesInputScripts(profile: WalletProfile, psbtBase64: String): Boolean =
        runCatching {
            BtcMultisigWallet.create(profile.descriptor(), profile.network).use { wallet ->
                wallet.review(psbtBase64).inputs.any { it.owned }
            }
        }.getOrDefault(false)

    /** 匹配 BTC 单签钱包；优先按指纹，缺失时按输入脚本归属。 */
    fun matchSingleSig(
        profiles: List<BtcSingleSigProfile>,
        psbtBase64: String
    ): List<BtcSingleSigProfile> {
        val fingerprints = fingerprints(psbtBase64)
        if (fingerprints.isNotEmpty()) {
            return profiles.filter { it.fingerprint.lowercase() in fingerprints }
        }
        return profiles.filter { profile ->
            runCatching {
                BtcSingleSigWallet.createFromDescriptor(
                    profile.receiveDescriptor,
                    profile.changeDescriptor,
                    profile.network,
                    profile.addressType
                ).use { wallet ->
                    wallet.review(psbtBase64).inputs.any { it.owned }
                }
            }.getOrDefault(false)
        }
    }
}
