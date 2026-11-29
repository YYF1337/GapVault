package org.gapvault.core.dapp

import java.math.BigDecimal
import java.math.BigInteger

/** EVM 十六进制与 ABI 参数工具。 */
object Eip155 {

    private val HEX = "0123456789abcdef"

    fun isHex(value: String): Boolean =
        value.startsWith("0x", ignoreCase = true) &&
            value.length > 2 &&
            value.drop(2).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }

    fun hexToBytes(value: String): ByteArray {
        val text = value.removePrefix("0x").removePrefix("0X")
        require(text.length % 2 == 0) { "十六进制长度非法" }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        bytes.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(HEX[value ushr 4])
            append(HEX[value and 0x0f])
        }
    }

    fun bytesToAddress(bytes: ByteArray): String =
        "0x" + bytesToHex(bytes.copyOfRange(bytes.size - 20, bytes.size))

    /** 解析十六进制或十进制数量，非法时返回 null。 */
    fun parseQuantity(value: String?): BigInteger? {
        val text = value?.trim() ?: return null
        if (text.isEmpty()) return null
        if (text == "0x") return BigInteger.ZERO
        return runCatching {
            if (text.startsWith("0x", ignoreCase = true)) {
                BigInteger(text.substring(2), 16)
            } else {
                BigInteger(text)
            }
        }.getOrNull()
    }

    fun isZero(value: String?): Boolean =
        value.isNullOrBlank() || value == "0x" || value == "0x0" || value == "0"

    /** 按 18 位小数展示原生币金额。 */
    fun formatNative(value: BigInteger, symbol: String): String {
        val amount = BigDecimal(value, 18).stripTrailingZeros()
        return "${amount.toPlainString()} $symbol"
    }

    /** 代币数量按最小单位展示，避免猜错精度。 */
    fun formatUnits(value: BigInteger, decimals: Int?): String =
        if (decimals == null) {
            "${value}（最小单位）"
        } else {
            BigDecimal(value, decimals).stripTrailingZeros().toPlainString()
        }

    fun isInfiniteAmount(value: BigInteger): Boolean =
        value >= BigInteger.ONE.shiftLeft(255)

    /** 读取第 [index] 个 32 字节参数。 */
    fun word(data: ByteArray, index: Int): ByteArray {
        val start = 4 + index * 32
        require(data.size >= start + 32) { "ABI 参数不足" }
        return data.copyOfRange(start, start + 32)
    }

    fun wordAddress(data: ByteArray, index: Int): String =
        bytesToAddress(word(data, index))

    fun wordUint(data: ByteArray, index: Int): BigInteger =
        BigInteger(1, word(data, index))

    fun selector(data: ByteArray): String =
        if (data.size < 4) "" else "0x" + bytesToHex(data.copyOf(data.size.coerceAtMost(4)))
}

/** 已知 EVM 链名称。 */
object EvmChains {

    private val NAMES = mapOf(
        "1" to "Ethereum",
        "10" to "OP Mainnet",
        "25" to "Cronos",
        "56" to "BNB Smart Chain",
        "61" to "Ethereum Classic",
        "137" to "Polygon",
        "143" to "Monad",
        "196" to "X Layer",
        "204" to "opBNB",
        "250" to "Fantom",
        "324" to "zkSync Era",
        "999" to "Hyperliquid",
        "5000" to "Mantle",
        "8453" to "Base",
        "9745" to "Plasma",
        "42161" to "Arbitrum One",
        "43114" to "Avalanche C-Chain",
        "57073" to "Ink",
        "59144" to "Linea",
        "81457" to "Blast",
        "534352" to "Scroll",
        "11155111" to "Sepolia"
    )

    /** 从 `eip155:1`、`1`、`0x1` 提取十进制链 ID。 */
    fun chainId(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val tail = if (text.startsWith("eip155:", ignoreCase = true)) {
            text.substringAfter(':')
        } else {
            text
        }
        return Eip155.parseQuantity(tail)?.toString()
    }

    fun name(chainId: String?): String =
        chainId?.let { NAMES[it] ?: "EVM 链 $it" } ?: "EVM"

    fun isTestnet(chainId: String?): Boolean =
        chainId == "11155111" || chainId == "17000" || chainId == "84532" ||
            chainId == "421614" || chainId == "11155420" || chainId == "80002"
}

/** 已解码的 ERC-20 / 721 / 1155 调用。 */
sealed interface EvmCall {
    val selector: String

    data class Transfer(
        override val selector: String,
        val recipient: String,
        val amount: BigInteger
    ) : EvmCall

    data class Approve(
        override val selector: String,
        val spender: String,
        val amount: BigInteger
    ) : EvmCall

    data class TransferFrom(
        override val selector: String,
        val from: String,
        val recipient: String,
        val amount: BigInteger
    ) : EvmCall

    data class SetApprovalForAll(
        override val selector: String,
        val operator: String,
        val approved: Boolean
    ) : EvmCall

    data class NftTransfer(
        override val selector: String,
        val from: String,
        val recipient: String,
        val tokenId: BigInteger
    ) : EvmCall

    data class Erc1155Transfer(
        override val selector: String,
        val from: String,
        val recipient: String,
        val tokenId: BigInteger,
        val amount: BigInteger
    ) : EvmCall

    /** ERC-20Votes 委托投票权。 */
    data class Delegate(
        override val selector: String,
        val delegatee: String
    ) : EvmCall

    /** Governor 治理投票。 */
    data class GovernorVote(
        override val selector: String,
        val proposalId: BigInteger,
        val support: Int
    ) : EvmCall

    /** 以太坊信标链存款（含验证者公钥与提款凭证）。 */
    data class Eth2Deposit(
        override val selector: String,
        val valueWei: BigInteger,
        val validatorKeyHex: String
    ) : EvmCall

    /** Safe 多签执行；delegateCall 为高危。 */
    data class SafeExec(
        override val selector: String,
        val to: String,
        val valueWei: BigInteger,
        val dataBytes: Int,
        val delegateCall: Boolean
    ) : EvmCall

    /** ERC-4337 批量执行。 */
    data class HandleOps(
        override val selector: String,
        val entries: Int,
        val beneficiary: String
    ) : EvmCall

    /** Permit2 授权；结构动态，仅标记风险。 */
    data class Permit2Permit(
        override val selector: String,
        val dataBytes: Int
    ) : EvmCall

    data class Unknown(override val selector: String) : EvmCall

    companion object {

        fun decode(data: ByteArray): EvmCall {
            val selector = Eip155.selector(data)
            return runCatching {
                when (selector) {
                    "0xa9059cbb" -> Transfer(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordUint(data, 1)
                    )
                    "0x095ea7b3", "0x39509351" -> Approve(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordUint(data, 1)
                    )
                    "0x23b872dd" -> TransferFrom(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordAddress(data, 1),
                        Eip155.wordUint(data, 2)
                    )
                    "0xa22cb465" -> SetApprovalForAll(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordUint(data, 1) != BigInteger.ZERO
                    )
                    "0x42842e0e", "0xb88d4fde" -> NftTransfer(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordAddress(data, 1),
                        Eip155.wordUint(data, 2)
                    )
                    "0xf242432a" -> Erc1155Transfer(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordAddress(data, 1),
                        Eip155.wordUint(data, 2),
                        Eip155.wordUint(data, 3)
                    )
                    "0x5c19a95c" -> Delegate(
                        selector,
                        Eip155.wordAddress(data, 0)
                    )
                    "0x56781388" -> GovernorVote(
                        selector,
                        Eip155.wordUint(data, 0),
                        Eip155.wordUint(data, 1).toInt()
                    )
                    "0x856e0168" -> {
                        // 官方信标链存款 deposit(bytes pubkey, bytes credentials, bytes signature, uint64 value)
                        val pubkeyOffset = Eip155.wordUint(data, 0).toInt()
                        val pubkeyLength = if (pubkeyOffset + 4 <= data.size) {
                            data[pubkeyOffset].toInt() and 0xff
                        } else {
                            0
                        }
                        val validatorHex = if (pubkeyLength in 48..96 && pubkeyOffset + 4 + pubkeyLength <= data.size) {
                            "0x" + Eip155.bytesToHex(
                                data.copyOfRange(pubkeyOffset + 4, pubkeyOffset + 4 + 48)
                            )
                        } else {
                            ""
                        }
                        Eth2Deposit(selector, BigInteger.ZERO, validatorHex)
                    }
                    "0x0d03e10e" -> {
                        // 通用质押合约 deposit(address,uint256,bytes,bytes)
                        Eth2Deposit(
                            selector,
                            Eip155.wordUint(data, 1),
                            ""
                        )
                    }
                    "0x6a761202" -> SafeExec(
                        selector,
                        Eip155.wordAddress(data, 0),
                        Eip155.wordUint(data, 1),
                        Eip155.wordUint(data, 2).toInt(),
                        Eip155.wordUint(data, 3) != BigInteger.ZERO
                    )
                    "0x1fad948c" -> HandleOps(
                        selector,
                        Eip155.wordUint(data, 0).toInt(),
                        Eip155.wordAddress(data, 1)
                    )
                    "0x3d366bf0", "0xc59d68da" -> Permit2Permit(selector, data.size)
                    else -> Unknown(selector)
                }
            }.getOrElse { Unknown(selector) }
        }
    }
}
