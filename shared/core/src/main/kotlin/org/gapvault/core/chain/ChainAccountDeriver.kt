package org.gapvault.core.chain

import org.gapvault.core.evm.Bip32
import org.gapvault.core.evm.EvmKey
import org.gapvault.core.evm.Secp256k1
import java.math.BigInteger

/** 从助记词或导入私钥派生链账户。 */
object ChainAccountDeriver {

    /** 按链默认路径派生账户；地址索引固定为 0。 */
    fun derive(words: List<String>, chain: Chain): ChainAccount =
        deriveAtIndex(words, chain, 0)

    /**
     * 按链默认路径派生指定地址索引的账户。
     *
     * 将默认路径的最后一段替换为 [addressIndex]；hardened 标志保持原样。
     */
    fun deriveAtIndex(
        words: List<String>,
        chain: Chain,
        addressIndex: Int,
        passphrase: String = ""
    ): ChainAccount {
        require(chain.derivable) { "${chain.displayName} 暂不支持助记词派生" }
        require(addressIndex in 0..100_000) { "地址索引非法" }
        val path = chain.defaultPath ?: error("缺少派生路径")
        val indexedPath = replaceLastSegment(path, addressIndex)
        return when (chain.family) {
            ChainFamily.SECP256K1 -> {
                val node = Bip32.fromMnemonicPath(words, passphrase, indexedPath)
                try {
                    val secret = node.privateKey()
                    try {
                        fromSecpSecret(chain, secret, indexedPath, compressed = true)
                    } finally {
                        secret.fill(0)
                    }
                } finally {
                    node.close()
                }
            }
            ChainFamily.ED25519 -> {
                val master = Slip10Node.fromMnemonic(words, passphrase)
                try {
                    val node = master.derivePath(indexedPath)
                    try {
                        val secret = node.privateKey()
                        try {
                            fromEd25519Seed(chain, secret, indexedPath)
                        } finally {
                            secret.fill(0)
                        }
                    } finally {
                        node.close()
                    }
                } finally {
                    master.close()
                }
            }
            ChainFamily.NONE -> error("${chain.displayName} 暂不支持派生")
        }
    }

    /** 按链默认路径派生私钥字节；Ed25519 链返回 32 字节种子，调用方负责清零。 */
    fun derivePrivateKey(words: List<String>, chain: Chain, passphrase: String = ""): ByteArray =
        derivePrivateKeyAtIndex(words, chain, 0, passphrase)

    /** 按链默认路径的指定地址索引派生私钥；与 [deriveAtIndex] 的地址一一对应。 */
    fun derivePrivateKeyAtIndex(
        words: List<String>,
        chain: Chain,
        addressIndex: Int,
        passphrase: String = ""
    ): ByteArray {
        require(chain.derivable) { "${chain.displayName} 暂不支持助记词派生" }
        require(addressIndex in 0..100_000) { "地址索引非法" }
        val defaultPath = chain.defaultPath ?: error("缺少派生路径")
        val path = replaceLastSegment(defaultPath, addressIndex)
        return when (chain.family) {
            ChainFamily.SECP256K1 -> {
                val node = Bip32.fromMnemonicPath(words, passphrase, path)
                try {
                    node.privateKey()
                } finally {
                    node.close()
                }
            }
            ChainFamily.ED25519 -> {
                val master = Slip10Node.fromMnemonic(words, passphrase)
                try {
                    master.derivePath(path).use { it.privateKey() }
                } finally {
                    master.close()
                }
            }
            ChainFamily.NONE -> error("${chain.displayName} 暂不支持派生")
        }
    }

    /** 将路径最后一段替换为给定索引，保留 hardened 标志；适配器层共用。 */
    internal fun replaceLastSegment(path: String, addressIndex: Int): String {
        val last = path.substringAfterLast('/')
        val hardened = last.endsWith("'") || last.endsWith("h")
        return path.substringBeforeLast('/') + "/" + addressIndex + if (hardened) "'" else ""
    }

    /** 一次计算 BIP39 种子，避免为每条链重复执行 PBKDF2。 */
    fun deriveAll(
        words: List<String>,
        chains: List<Chain> = Chain.derivableChains,
        passphrase: String = ""
    ): List<ChainAccount> {
        val seed = Bip32.seedFromMnemonic(words, passphrase)
        try {
            return deriveAllFromSeed(seed, chains)
        } finally {
            seed.fill(0)
        }
    }

    fun deriveAllFromSeed(
        seed: ByteArray,
        chains: List<Chain> = Chain.derivableChains
    ): List<ChainAccount> {
        require(seed.size == 64) { "BIP39 种子长度非法" }
        return chains.filter { it.derivable }.mapNotNull { chain ->
            runCatching { deriveFromSeed(seed, chain) }.getOrNull()
        }
    }

    private fun deriveFromSeed(seed: ByteArray, chain: Chain): ChainAccount {
        val path = chain.defaultPath ?: error("缺少派生路径")
        return when (chain.family) {
            ChainFamily.SECP256K1 -> {
                val master = Bip32.fromSeed(seed)
                try {
                    val node = master.derivePath(path)
                    try {
                        val secret = node.privateKey()
                        try {
                            fromSecpSecret(chain, secret, path, compressed = true)
                        } finally {
                            secret.fill(0)
                        }
                    } finally {
                        node.close()
                    }
                } finally {
                    master.close()
                }
            }
            ChainFamily.ED25519 -> {
                val master = Slip10Node.fromSeed(seed)
                try {
                    val node = master.derivePath(path)
                    try {
                        val secret = node.privateKey()
                        try {
                            fromEd25519Seed(chain, secret, path)
                        } finally {
                            secret.fill(0)
                        }
                    } finally {
                        node.close()
                    }
                } finally {
                    master.close()
                }
            }
            ChainFamily.NONE -> error("${chain.displayName} 暂不支持派生")
        }
    }

    /** 从已解析私钥派生账户；[ParsedPrivateKey] 由调用方负责清零。 */
    fun fromPrivateKey(parsed: ParsedPrivateKey): ChainAccount = when (parsed.chain.family) {
        ChainFamily.SECP256K1 -> {
            val secret = parsed.secret()
            try {
                fromSecpSecret(parsed.chain, secret, IMPORTED_PATH, parsed.compressed)
            } finally {
                secret.fill(0)
            }
        }
        ChainFamily.ED25519 -> {
            val secret = parsed.secret()
            try {
                if (parsed.chain == Chain.XMR) {
                    fromMoneroSpendKey(secret)
                } else {
                    fromEd25519Seed(parsed.chain, secret, IMPORTED_PATH)
                }
            } finally {
                secret.fill(0)
            }
        }
        ChainFamily.NONE -> error("${parsed.chain.displayName} 暂不支持私钥导入")
    }

    /** Monero 仅接受 25 词助记词解码出的 spend key；view key 由冷端即时派生，不落盘。 */
    private fun fromMoneroSpendKey(spendKey: ByteArray): ChainAccount {
        val publicKeys = ChainAddresses.moneroKeys(spendKey)
        return ChainAccount(
            chain = Chain.XMR,
            address = ChainAddresses.moneroAddress(publicKeys),
            path = IMPORTED_PATH,
            publicKeyHex = Hashes.bytesToHex(publicKeys.spend),
            note = "Monero 隐私地址，由 25 词助记词解码的 spend key 派生 view key；支持官方 25 词备份"
        )
    }

    private fun fromSecpSecret(
        chain: Chain,
        secret: ByteArray,
        path: String,
        compressed: Boolean
    ): ChainAccount {
        require(secret.size == 32) { "secp256k1 私钥必须为 32 字节" }
        val value = BigInteger(1, secret)
        require(value.signum() > 0 && value < Secp256k1.n) { "私钥超出 secp256k1 范围" }
        val point = Secp256k1.publicPoint(value)
        val uncompressed = point.getEncoded(false)
        val compressedKey = point.getEncoded(true)
        val address = when (chain) {
            Chain.EVM -> EvmKey.fromPrivateKey(secret).use { it.address() }
            Chain.TRON -> ChainAddresses.tron(uncompressed)
            Chain.COSMOS -> ChainAddresses.cosmos(compressedKey)
            Chain.XRP -> ChainAddresses.xrp(compressedKey)
            Chain.FILECOIN -> ChainAddresses.filecoin(uncompressed)
            Chain.CKB -> ChainAddresses.ckb(compressedKey)
            Chain.LTC -> ChainAddresses.litecoinP2wpkh(compressedKey)
            Chain.DOGE -> ChainAddresses.dogecoinP2pkh(compressedKey)
            Chain.BCH -> ChainAddresses.bitcoinCashCashaddr(compressedKey)
            Chain.ZEC -> ChainAddresses.zcashTransparentP2pkh(compressedKey)
            Chain.BTC -> if (compressed) {
                ChainAddresses.bitcoinP2wpkh(compressedKey)
            } else {
                ChainAddresses.bitcoinP2pkh(uncompressed)
            }
            else -> error("${chain.displayName} 不支持 secp256k1 地址")
        }
        return ChainAccount(
            chain = chain,
            address = address,
            path = path,
            publicKeyHex = Hashes.bytesToHex(if (compressed) compressedKey else uncompressed),
            note = if (chain == Chain.ZEC) {
                "Zcash 透明 t1 地址，不具备 shielded 隐私属性"
            } else {
                null
            }
        )
    }

    private fun fromEd25519Seed(chain: Chain, seed: ByteArray, path: String): ChainAccount {
        require(seed.size == 32) { "Ed25519 种子必须为 32 字节" }
        val publicKey = PrivateKeyFormats.ed25519PublicKey(seed)
        val address = when (chain) {
            Chain.SOLANA -> ChainAddresses.solana(publicKey)
            Chain.NEAR -> ChainAddresses.near(publicKey)
            Chain.SUI -> ChainAddresses.sui(publicKey)
            Chain.APTOS -> ChainAddresses.aptos(publicKey)
            Chain.XLM -> ChainAddresses.stellarStrkey(publicKey)
            Chain.TON -> ChainAddresses.ton(publicKey)
            Chain.CARDANO -> ChainAddresses.cardanoEnterprise(publicKey)
            Chain.SUBSTRATE -> ChainAddresses.substrate(publicKey)
            else -> error("${chain.displayName} 不支持 Ed25519 地址")
        }
        return ChainAccount(
            chain = chain,
            address = address,
            path = path,
            publicKeyHex = Hashes.bytesToHex(publicKey),
            note = when (chain) {
                Chain.CARDANO -> "Cardano 企业地址，仅含支付密钥，不含质押部分"
                Chain.SUBSTRATE -> "Substrate Ed25519 账户，SS58 前缀 42"
                Chain.XLM -> "Stellar strkey Ed25519，SEP-0005 派生路径"
                else -> null
            }
        )
    }

    private const val IMPORTED_PATH = "imported"
}
