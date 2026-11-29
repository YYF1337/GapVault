package org.gapvault.core.chain

/** 只含公开信息的链账户。 */
data class ChainAccount(
    val chain: Chain,
    val address: String,
    val path: String,
    val publicKeyHex: String = "",
    val note: String? = null
) {
    init {
        require(address.isNotBlank()) { "链账户地址不能为空" }
        require(path.isNotBlank()) { "链账户路径不能为空" }
    }
}

/** 冷端导入的私钥账户视图；不含私钥。 */
data class ImportedAccount(
    val id: String,
    val label: String,
    val account: ChainAccount
)
