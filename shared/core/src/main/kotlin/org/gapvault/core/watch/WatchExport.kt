package org.gapvault.core.watch

import org.gapvault.core.btc.BtcAddressType
import org.gapvault.core.btc.BtcNetwork
import org.gapvault.core.btc.ScriptType
import org.gapvault.core.chain.Chain
import org.gapvault.core.chain.ChainAccount
import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.ImportedAccount
import java.net.URLDecoder
import java.net.URLEncoder

/** 冷端导出给观察端的钱包配置；只含公钥与链账户地址。 */
data class ExportedWallet(
    val label: String,
    val scriptType: ScriptType,
    val threshold: Int,
    val publicKeys: List<String>,
    val network: BtcNetwork = BtcNetwork.MAINNET,
    val evmAddress: String? = null,
    val accounts: List<ChainAccount> = emptyList()
)

/** 冷端导出的 BTC 单签钱包；只含公钥描述符。 */
data class ExportedSingleSig(
    val label: String,
    val network: BtcNetwork,
    val addressType: BtcAddressType,
    val receiveDescriptor: String,
    val changeDescriptor: String,
    val accounts: List<ChainAccount> = emptyList()
)

/** 一次导出的完整内容：多签钱包、单签钱包与独立导入账户。 */
data class ExportBundle(
    val wallets: List<ExportedWallet>,
    val accounts: List<ImportedAccount>,
    val singleSigWallets: List<ExportedSingleSig> = emptyList()
)

/**
 * 冷端 → 观察端的多钱包二维码载荷。
 *
 * 采用 `GVW1` 版本头与 URL 编码字段；钱包行之后可附加 `KEY` 独立账户行。
 * 旧版 5/6 字段钱包行继续兼容。
 */
object WatchExport {

    private const val PREFIX = "GVW1"
    private const val KEY_PREFIX = "KEY"
    private const val SINGLE_PREFIX = "SINGLE"

    fun encode(
        wallets: List<ExportedWallet>,
        accounts: List<ImportedAccount> = emptyList(),
        singleSigWallets: List<ExportedSingleSig> = emptyList()
    ): String = buildString {
        append(PREFIX)
        append('\n')
        wallets.forEach { wallet ->
            append(escape(wallet.label))
            append('|')
            append(wallet.scriptType.name)
            append('|')
            append(wallet.threshold)
            append('|')
            append(wallet.network.name)
            append('|')
            append(wallet.evmAddress.orEmpty())
            append('|')
            append(wallet.publicKeys.joinToString(",") { escape(it) })
            if (wallet.accounts.isNotEmpty()) {
                append('|')
                append(wallet.accounts.joinToString(";") { encodeAccount(it) })
            }
            append('\n')
        }
        accounts.forEach { entry ->
            append(KEY_PREFIX)
            append('|')
            append(escape(entry.label))
            append('|')
            append(entry.account.chain.id)
            append('|')
            append(escape(entry.account.address))
            append('|')
            append(escape(entry.account.path))
            append('|')
            append(escape(entry.id))
            append('|')
            append(escape(entry.account.publicKeyHex))
            append('\n')
        }
        singleSigWallets.forEach { wallet ->
            append(SINGLE_PREFIX)
            append('|')
            append(escape(wallet.label))
            append('|')
            append(wallet.network.name)
            append('|')
            append(wallet.addressType.name)
            append('|')
            append(escape(wallet.receiveDescriptor))
            append('|')
            append(escape(wallet.changeDescriptor))
            if (wallet.accounts.isNotEmpty()) {
                append('|')
                append(wallet.accounts.joinToString(";") { encodeAccount(it) })
            }
            append('\n')
        }
    }

    fun decode(raw: String): List<ExportedWallet> = decodeBundle(raw).wallets

    fun decodeBundle(raw: String): ExportBundle {
        val lines = raw.trim().lines()
        require(lines.firstOrNull() == PREFIX) { "二维码不是 GapVault 钱包导出数据" }
        val wallets = mutableListOf<ExportedWallet>()
        val accounts = mutableListOf<ImportedAccount>()
        val singleSigWallets = mutableListOf<ExportedSingleSig>()
        lines.drop(1).filter { it.isNotBlank() }.forEach { line ->
            when {
                line.startsWith("$KEY_PREFIX|") -> accounts += decodeKey(line)
                line.startsWith("$SINGLE_PREFIX|") -> singleSigWallets += decodeSingleSig(line)
                else -> wallets += decodeWallet(line)
            }
        }
        require(wallets.isNotEmpty() || accounts.isNotEmpty() || singleSigWallets.isNotEmpty()) {
            "二维码中没有钱包"
        }
        return ExportBundle(wallets, accounts, singleSigWallets)
    }

    private fun decodeWallet(line: String): ExportedWallet {
        val parts = line.split('|')
        require(parts.size in 5..7) { "钱包导出字段数量不正确" }
        val scriptType = ScriptType.valueOf(parts[1])
        val threshold = parts[2].toInt()
        val network = BtcNetwork.valueOf(parts[3])
        require(network == BtcNetwork.MAINNET) { "观察端仅支持主网" }
        val evmAddress: String?
        val publicKeyText: String
        if (parts.size == 5) {
            // 旧版 5 字段：label|script|threshold|network|pubkeys
            evmAddress = null
            publicKeyText = parts[4]
        } else {
            evmAddress = parts[4].ifBlank { null }
            publicKeyText = parts[5]
        }
        val keys = publicKeyText.split(',').map { unescape(it) }
        require(keys.size in 2..15) { "共同签名方数量应为 2 到 15" }
        require(threshold in 1..keys.size) { "阈值超出范围" }
        require(evmAddress == null || evmAddress.matches(Regex("0x[0-9a-fA-F]{40}"))) {
            "EVM 地址格式不正确"
        }
        val accounts = if (parts.size == 7 && parts[6].isNotBlank()) {
            parts[6].split(';').map { decodeAccount(it) }
        } else {
            emptyList()
        }
        return ExportedWallet(
            label = unescape(parts[0]),
            scriptType = scriptType,
            threshold = threshold,
            publicKeys = keys,
            network = network,
            evmAddress = evmAddress,
            accounts = accounts
        )
    }

    private fun decodeSingleSig(line: String): ExportedSingleSig {
        val parts = line.split('|')
        require(parts.size in 6..7) { "单签钱包导出字段数量不正确" }
        val network = BtcNetwork.valueOf(parts[2])
        require(network == BtcNetwork.MAINNET) { "观察端仅支持主网" }
        val accounts = if (parts.size == 7 && parts[6].isNotBlank()) {
            parts[6].split(';').map { decodeAccount(it) }
        } else {
            emptyList()
        }
        return ExportedSingleSig(
            label = unescape(parts[1]),
            network = network,
            addressType = BtcAddressType.valueOf(parts[3]),
            receiveDescriptor = unescape(parts[4]),
            changeDescriptor = unescape(parts[5]),
            accounts = accounts
        )
    }

    private fun decodeKey(line: String): ImportedAccount {
        val parts = line.split('|')
        require(parts.size in 5..7) { "独立账户字段数量不正确" }
        val chain = Chain.fromId(parts[2])
            ?: throw IllegalArgumentException("未知链: ${parts[2]}")
        val address = unescape(parts[3])
        val path = unescape(parts[4])
        require(address.isNotBlank()) { "独立账户地址为空" }
        val id = parts.getOrNull(5)?.let { unescape(it) }?.takeIf { it.isNotBlank() }
            ?: "imported-${chain.id.lowercase()}-$address"
        return ImportedAccount(
            id = id,
            label = unescape(parts[1]),
            account = ChainAccount(
                chain,
                address,
                path.ifBlank { "imported" },
                publicKeyHex = parts.getOrNull(6).orEmpty()
            ).let(ChainAddresses::upgradeLegacyAddress)
        )
    }

    private fun encodeAccount(account: ChainAccount): String = listOf(
        account.chain.id,
        account.address,
        account.path,
        account.publicKeyHex
    ).joinToString(",") { escape(it) }

    private fun decodeAccount(value: String): ChainAccount {
        val parts = value.split(',').map { unescape(it) }
        require(parts.size in 3..4) { "链账户字段数量不正确" }
        val chain = Chain.fromId(parts[0])
            ?: throw IllegalArgumentException("未知链: ${parts[0]}")
        require(parts[1].isNotBlank()) { "链账户地址为空" }
        return ChainAccount(
            chain,
            parts[1],
            parts[2].ifBlank { "imported" },
            publicKeyHex = parts.getOrNull(3).orEmpty()
        ).let(ChainAddresses::upgradeLegacyAddress)
    }

    private fun escape(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun unescape(value: String): String = URLDecoder.decode(value, "UTF-8")
}
