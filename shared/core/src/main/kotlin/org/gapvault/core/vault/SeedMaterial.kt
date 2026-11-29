package org.gapvault.core.vault

import org.bitcoindevkit.DerivationPath
import org.bitcoindevkit.DescriptorSecretKey
import org.bitcoindevkit.Mnemonic
import org.bitcoindevkit.WordCount
import org.gapvault.core.btc.BtcNetwork

/**
 * 助记词派生材料。
 *
 * 助记词以 UTF-8 字节驻留，[close] 时显式清零；
 * 仅在派生与展示时瞬时生成字符串，不写入日志、剪贴板或文件明文。
 */
class SeedMaterial private constructor(
    private var words: ByteArray,
    private var passphrase: ByteArray
) : AutoCloseable {

    val wordCount: Int
        get() = words().size

    /** BIP-39 第 25 词；空串表示未设置。调用方不得持久化。 */
    fun passphraseText(): String = String(passphrase, Charsets.UTF_8)

    /** 展示用单词列表；调用方不得持久化。 */
    fun words(): List<String> =
        String(words, Charsets.UTF_8).split(' ').filter { it.isNotEmpty() }

    /** 主密钥指纹，形如 `73c5da0a`。 */
    fun fingerprint(network: BtcNetwork): String =
        Mnemonic.fromString(text()).use { mnemonic ->
            DescriptorSecretKey(network.bdk, mnemonic, passphraseText()).use { master ->
                master.asPublic().masterFingerprint().lowercase()
            }
        }

    /** 账户级公钥表达式，形如 `[73c5da0a/48'/0'/0'/2']xpub...`。 */
    fun publicExpression(network: BtcNetwork, path: String): String =
        withAccount(network, path) { it.asPublic().asString() }

    /** 账户级私钥表达式，形如 `[73c5da0a/48'/0'/0'/2']xprv...`。 */
    fun secretExpression(network: BtcNetwork, path: String): String =
        withAccount(network, path) { it.asString() }

    /** 显式清零助记词缓冲区。 */
    fun zeroize() {
        words.fill(0)
        passphrase.fill(0)
    }

    override fun close() = zeroize()

    private fun withAccount(network: BtcNetwork, path: String, block: (DescriptorSecretKey) -> String): String =
        Mnemonic.fromString(text()).use { mnemonic ->
            DescriptorSecretKey(network.bdk, mnemonic, passphraseText()).use { master ->
                master.derive(DerivationPath(path)).use { account -> block(account) }
            }
        }

    private fun text(): String = String(words, Charsets.UTF_8)

    companion object {

        /** 生成 12 或 24 个单词的助记词；[passphrase] 为 BIP-39 第 25 词。 */
        fun generate(wordCount: Int, passphrase: String = ""): SeedMaterial {
            val count = when (wordCount) {
                12 -> WordCount.WORDS12
                24 -> WordCount.WORDS24
                else -> throw IllegalArgumentException("仅支持 12 或 24 个单词")
            }
            val bytes = Mnemonic(count).use { it.toString().toByteArray(Charsets.UTF_8) }
            return SeedMaterial(bytes, passphrase.toByteArray(Charsets.UTF_8))
        }

        /** 从单词列表导入，校验 BIP39 校验和；[passphrase] 为 BIP-39 第 25 词。 */
        fun fromWords(words: List<String>, passphrase: String = ""): SeedMaterial {
            val normalized = words.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            require(normalized.size in setOf(12, 15, 18, 21, 24)) { "助记词数量非法" }
            val text = normalized.joinToString(" ")
            Mnemonic.fromString(text).close()
            return SeedMaterial(text.toByteArray(Charsets.UTF_8), passphrase.toByteArray(Charsets.UTF_8))
        }

        /** 从任意空白分隔的文本导入。 */
        fun fromText(text: String, passphrase: String = ""): SeedMaterial =
            fromWords(text.split(' ', '\n', '\r', '\t', ','), passphrase)
    }
}
