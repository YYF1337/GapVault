package org.gapvault.core.chain

import org.gapvault.core.evm.Bip32
import org.gapvault.core.evm.Secp256k1
import java.math.BigInteger

/**
 * 链适配器接口：新增链时实现本接口并注册进 [ChainRegistry]，
 * 地址派生与私钥导入即可接入统一链路。
 *
 * 设计参照 TrustWallet WalletCore 的 Entry 模式：每条链一个适配器，
 * 公共曲线行为（secp256k1 / Ed25519 种子派生）由基类承担，链差异只体现
 * 在地址编码上。冷端签名、观察端节点接入为后续扩展点，不并入本层。
 */
interface ChainAdapter {

    /** 适配器对应的链。 */
    val chain: Chain

    /** 从 BIP-39 种子（64 字节）按链默认路径派生指定地址索引的账户。 */
    fun deriveFromSeed(seed: ByteArray, addressIndex: Int): ChainAccount

    /** 从导入私钥派生账户；[compressed] 仅对 secp256k1 WIF 有意义。 */
    fun deriveFromPrivateKey(secret: ByteArray, compressed: Boolean): ChainAccount
}

/**
 * 链适配器注册表。
 *
 * 冷端与观察端统一经 [forChain] 取适配器；内置适配器在类加载时注册，
 * 未来钱包插件可通过 [register] 追加实现。
 */
object ChainRegistry {

    private val adapters = LinkedHashMap<String, ChainAdapter>()

    /** 当前已注册的全部适配器，按注册顺序。 */
    val all: List<ChainAdapter>
        get() = adapters.values.toList()

    /** 注册适配器；重复注册同一链会替换旧实现。 */
    fun register(adapter: ChainAdapter) {
        adapters[adapter.chain.id] = adapter
    }

    /** 按链查询适配器；未注册返回 null。 */
    fun forChain(chain: Chain): ChainAdapter? = adapters[chain.id]

    init {
        Secp256k1ChainAdapter.registerBuiltins()
        Ed25519ChainAdapter.registerBuiltins()
    }
}

/**
 * secp256k1 族适配器基类：统一 BIP-32 派生与公钥编码，
 * 子类只提供地址编码；[compressed] 决定派生用压缩还是未压缩公钥。
 */
abstract class Secp256k1ChainAdapter(override val chain: Chain) : ChainAdapter {

    /** 派生地址使用的公钥形态；P2PKH 类链也使用压缩公钥。 */
    protected open val compressed: Boolean = true

    /** 从压缩（33 字节）或未压缩（65 字节）公钥编码链地址。 */
    protected abstract fun encodeAddress(publicKey: ByteArray): String

    override fun deriveFromSeed(seed: ByteArray, addressIndex: Int): ChainAccount {
        val path = chain.defaultPath
            ?: error("${chain.displayName} 未提供派生路径")
        val indexed = ChainAccountDeriver.replaceLastSegment(path, addressIndex)
        val master = Bip32.fromSeed(seed)
        try {
            val node = master.derivePath(indexed)
            val secret = node.privateKey()
            try {
                return deriveSecret(secret, indexed, compressed)
            } finally {
                secret.fill(0)
            }
        } finally {
            master.close()
        }
    }

    override fun deriveFromPrivateKey(secret: ByteArray, compressed: Boolean): ChainAccount =
        deriveSecret(secret, IMPORTED_PATH, compressed)

    private fun deriveSecret(secret: ByteArray, path: String, compressedFlag: Boolean): ChainAccount {
        val value = BigInteger(1, secret)
        require(value.signum() > 0 && value < Secp256k1.n) { "私钥超出 secp256k1 范围" }
        val point = Secp256k1.publicPoint(value)
        val uncompressed = point.getEncoded(false)
        val compressedKey = point.getEncoded(true)
        val address = encodeAddress(if (compressedFlag) compressedKey else uncompressed)
        return ChainAccount(
            chain = chain,
            address = address,
            path = path,
            publicKeyHex = Hashes.bytesToHex(if (compressedFlag) compressedKey else uncompressed)
        )
    }

    internal companion object {

        /** 内置 secp256k1 适配器；地址编码复用 [ChainAddresses] 已验证实现。 */
        fun registerBuiltins() {
            ChainRegistry.register(object : Secp256k1ChainAdapter(Chain.LTC) {
                override fun encodeAddress(publicKey: ByteArray) =
                    ChainAddresses.litecoinP2wpkh(publicKey)
            })
            ChainRegistry.register(object : Secp256k1ChainAdapter(Chain.DOGE) {
                override fun encodeAddress(publicKey: ByteArray) =
                    ChainAddresses.dogecoinP2pkh(publicKey)
            })
            ChainRegistry.register(object : Secp256k1ChainAdapter(Chain.BCH) {
                override fun encodeAddress(publicKey: ByteArray) =
                    ChainAddresses.bitcoinCashCashaddr(publicKey)
            })
            ChainRegistry.register(object : Secp256k1ChainAdapter(Chain.ZEC) {
                override fun encodeAddress(publicKey: ByteArray) =
                    ChainAddresses.zcashTransparentP2pkh(publicKey)
            })
        }
    }
}

/**
 * Ed25519 族适配器基类：统一 SLIP-10 派生与公钥编码。
 */
abstract class Ed25519ChainAdapter(override val chain: Chain) : ChainAdapter {

    override fun deriveFromSeed(seed: ByteArray, addressIndex: Int): ChainAccount {
        val path = chain.defaultPath
            ?: error("${chain.displayName} 未提供派生路径")
        val indexed = ChainAccountDeriver.replaceLastSegment(path, addressIndex)
        val master = Slip10Node.fromSeed(seed)
        try {
            val node = master.derivePath(indexed)
            val secret = node.privateKey()
            try {
                return deriveSeedBytes(secret, indexed)
            } finally {
                secret.fill(0)
            }
        } finally {
            master.close()
        }
    }

    override fun deriveFromPrivateKey(secret: ByteArray, compressed: Boolean): ChainAccount =
        deriveSeedBytes(secret, IMPORTED_PATH)

    /** 从 32 字节 Ed25519 种子编码链地址。 */
    protected abstract fun encodeAddress(seed: ByteArray): String

    private fun deriveSeedBytes(seed: ByteArray, path: String): ChainAccount {
        val publicKey = PrivateKeyFormats.ed25519PublicKey(seed)
        return ChainAccount(
            chain = chain,
            address = encodeAddress(publicKey),
            path = path,
            publicKeyHex = Hashes.bytesToHex(publicKey)
        )
    }

    internal companion object {

        /** 内置 Ed25519 适配器。 */
        fun registerBuiltins() {
            ChainRegistry.register(object : Ed25519ChainAdapter(Chain.XLM) {
                override fun encodeAddress(seed: ByteArray) = ChainAddresses.stellarStrkey(seed)
            })
        }
    }
}

private const val IMPORTED_PATH = "imported"
