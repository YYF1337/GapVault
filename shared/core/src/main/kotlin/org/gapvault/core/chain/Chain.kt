package org.gapvault.core.chain

/** 账户使用的曲线族。 */
enum class ChainFamily {
    SECP256K1,
    ED25519,
    NONE
}

/**
 * 已接入的链。
 *
 * [defaultPath] 为种子派生路径；为空表示尚未提供可靠派生实现。
 * [supportsSigning] 仅表示冷端可对完整解码的请求签名。
 */
enum class Chain(
    val id: String,
    val displayName: String,
    val symbol: String,
    val family: ChainFamily,
    val defaultPath: String?,
    val supportsSigning: Boolean = false
) {
    // BTC 走 BIP84 原生隔离见证（bc1q）；转账仍由多签/单签钱包的 PSBT 流负责，
    // supportsSigning 保持 false 表示种子账户不参与通用请求签名。
    BTC("BTC", "Bitcoin", "BTC", ChainFamily.SECP256K1, "m/84'/0'/0'/0/0"),
    LTC("LTC", "Litecoin", "LTC", ChainFamily.SECP256K1, "m/84'/2'/0'/0/0", true),
    DOGE("DOGE", "Dogecoin", "DOGE", ChainFamily.SECP256K1, "m/44'/3'/0'/0/0", true),
    BCH("BCH", "Bitcoin Cash", "BCH", ChainFamily.SECP256K1, "m/44'/145'/0'/0/0", true),
    ZEC("ZEC", "Zcash", "ZEC", ChainFamily.SECP256K1, "m/44'/133'/0'/0/0", true),
    EVM("EVM", "EVM / L2", "ETH", ChainFamily.SECP256K1, "m/44'/60'/0'/0/0", true),
    TRON("TRON", "TRON", "TRX", ChainFamily.SECP256K1, "m/44'/195'/0'/0/0", true),
    COSMOS("COSMOS", "Cosmos", "ATOM", ChainFamily.SECP256K1, "m/44'/118'/0'/0/0", true),
    XRP("XRP", "XRP", "XRP", ChainFamily.SECP256K1, "m/44'/144'/0'/0/0", true),
    FILECOIN("FIL", "Filecoin", "FIL", ChainFamily.SECP256K1, "m/44'/461'/0'/0/0"),
    CKB("CKB", "CKB", "CKB", ChainFamily.SECP256K1, "m/44'/309'/0'/0/0"),
    XLM("XLM", "Stellar", "XLM", ChainFamily.ED25519, "m/44'/148'/0'"),
    SOLANA("SOLANA", "Solana", "SOL", ChainFamily.ED25519, "m/44'/501'/0'/0'", true),
    TON("TON", "TON", "TON", ChainFamily.ED25519, "m/44'/607'/0'/0'/0'", true),
    NEAR("NEAR", "NEAR", "NEAR", ChainFamily.ED25519, "m/44'/397'/0'"),
    SUI("SUI", "Sui", "SUI", ChainFamily.ED25519, "m/44'/784'/0'/0'/0'"),
    APTOS("APTOS", "Aptos", "APT", ChainFamily.ED25519, "m/44'/637'/0'/0'/0'"),
    CARDANO("ADA", "Cardano", "ADA", ChainFamily.ED25519, null),
    SUBSTRATE("DOT", "Substrate", "DOT", ChainFamily.ED25519, null),
    HBAR("HBAR", "Hedera", "HBAR", ChainFamily.NONE, null),
    XMR("XMR", "Monero", "XMR", ChainFamily.ED25519, null);

    /** 是否可由助记词派生账户。 */
    val derivable: Boolean
        get() = defaultPath != null && family != ChainFamily.NONE

    /** 是否接受私钥导入。 */
    val importable: Boolean
        get() = family != ChainFamily.NONE

    companion object {

        fun fromId(id: String): Chain? =
            values().firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

        /** 助记词可派生的链，顺序固定，便于导出与展示。 */
        val derivableChains: List<Chain>
            get() = values().filter { it.derivable }
    }
}
