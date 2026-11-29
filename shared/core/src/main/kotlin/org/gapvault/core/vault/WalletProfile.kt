package org.gapvault.core.vault

import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.CosignerKey
import org.gapvault.core.btc.MultisigDescriptor
import org.gapvault.core.btc.ScriptType

/**
 * 多签钱包配置。
 *
 * 只保存公钥与本地种子标识；私钥在签名时由对应种子瞬时派生。
 */
data class WalletProfile(
    val id: String,
    val label: String,
    val network: BtcNetwork,
    val scriptType: ScriptType,
    val threshold: Int,
    val cosignerPublicKeys: List<String>,
    val localCosignerIndex: Int,
    val localSeedId: String,
    val derivationPath: String,
    val localFingerprint: String,
    val note: String = "",
    val createdAt: Long = 0L
) {

    init {
        require(id.isNotBlank()) { "钱包标识不能为空" }
        require(label.isNotBlank()) { "钱包名称不能为空" }
        require(cosignerPublicKeys.size in 2..15) { "共同签名方数量应在 2 到 15 之间" }
        require(threshold in 1..cosignerPublicKeys.size) { "阈值应在 1 到共同签名方数量之间" }
        require(localCosignerIndex in cosignerPublicKeys.indices) { "本地签名方索引越界" }
        require(localSeedId.isNotBlank()) { "本地种子标识不能为空" }
        require(localFingerprint.isNotBlank()) { "本地指纹不能为空" }
    }

    val localPublicKey: String
        get() = cosignerPublicKeys[localCosignerIndex]

    /** 仅含公钥的描述符，用于观察端与地址核对。 */
    fun descriptor(): MultisigDescriptor =
        MultisigDescriptor(
            threshold = threshold,
            cosigners = cosignerPublicKeys.map { CosignerKey(it) },
            scriptType = scriptType
        )

    /** 规范化主指纹，保留 8 位小写十六进制。 */
    fun normalizedFingerprint(): String =
        localFingerprint.lowercase().removePrefix("[").take(8)
}
