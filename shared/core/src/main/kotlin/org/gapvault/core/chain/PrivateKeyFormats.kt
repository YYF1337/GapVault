package org.gapvault.core.chain

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import java.math.BigInteger

/**
 * 导入私钥解析结果。
 *
 * 私钥以字节驻留，[close] 时清零；[compressed] 仅对 secp256k1 WIF 有意义。
 */
class ParsedPrivateKey(
    val chain: Chain,
    private val secret: ByteArray,
    val compressed: Boolean
) : AutoCloseable {

    fun secret(): ByteArray = secret.copyOf()

    fun zeroize() = secret.fill(0)

    override fun close() = zeroize()
}

/**
 * 按链解析常见私钥格式。
 *
 * 支持十六进制、WIF、Base58、Solana JSON 数组与 64 字节 seed||pubkey。
 * 任何长度、曲线或校验不匹配均拒绝，不做截断。
 */
object PrivateKeyFormats {

    fun parse(chain: Chain, text: String): ParsedPrivateKey {
        require(chain.importable) { "${chain.displayName} 暂不支持私钥导入" }
        val raw = text.trim()
        require(raw.isNotEmpty()) { "私钥不能为空" }

        if (chain == Chain.XMR) {
            // 仅接受官方 25 词助记词；十六进制私钥、24 词及其他词数一律拒绝。
            val tokens = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            require(tokens.size == 25) { "Monero 仅支持 25 词官方助记词，其他格式拒绝" }
            val spendKey = org.gapvault.core.backup.monero.MoneroMnemonic.decode(tokens)
            return ParsedPrivateKey(chain, spendKey, compressed = true)
        }

        if (chain == Chain.SOLANA && raw.startsWith("[")) {
            val bytes = parseJsonArray(raw)
            return ed25519(chain, bytes)
        }

        val hex = if (HEX_32.matches(raw) || HEX_64.matches(raw)) {
            Hashes.hexToBytes(raw)
        } else {
            null
        }
        if (hex != null) {
            return when (chain.family) {
                ChainFamily.SECP256K1 -> secp256k1(chain, hex, compressed = true)
                ChainFamily.ED25519 -> ed25519(chain, hex)
                ChainFamily.NONE -> error("${chain.displayName} 暂不支持私钥导入")
            }
        }

        if (chain.family == ChainFamily.SECP256K1) {
            val wif = runCatching { parseWif(raw) }.getOrNull()
            if (wif != null) {
                return secp256k1(chain, wif.first, wif.second)
            }
            throw IllegalArgumentException("私钥需为 32 字节十六进制或 WIF")
        }

        val bytes = runCatching { Base58.decode(raw) }.getOrElse {
            throw IllegalArgumentException("私钥需为十六进制或 Base58")
        }
        return ed25519(chain, bytes)
    }

    private fun secp256k1(chain: Chain, bytes: ByteArray, compressed: Boolean): ParsedPrivateKey {
        require(bytes.size == 32) {
            if (chain == Chain.BTC) "BTC 私钥需为 32 字节十六进制或 WIF" else "私钥必须为 32 字节"
        }
        val value = BigInteger(1, bytes)
        require(value.signum() > 0 && value < org.gapvault.core.evm.Secp256k1.n) {
            "私钥超出 secp256k1 范围"
        }
        return ParsedPrivateKey(chain, bytes, compressed)
    }

    private fun ed25519(chain: Chain, bytes: ByteArray): ParsedPrivateKey {
        require(bytes.size == 32 || bytes.size == 64) {
            "Ed25519 私钥需为 32 字节种子或 64 字节 seed||pubkey"
        }
        val seed = if (bytes.size == 64) {
            val derived = ed25519PublicKey(bytes.copyOfRange(0, 32))
            require(derived.contentEquals(bytes.copyOfRange(32, 64))) {
                "64 字节私钥中的公钥部分与种子不匹配"
            }
            bytes.copyOfRange(0, 32)
        } else {
            bytes
        }
        return ParsedPrivateKey(chain, seed, compressed = true)
    }

    private fun parseWif(text: String): Pair<ByteArray, Boolean> {
        val payload = Base58.decodeCheck(text)
        require(payload.size == 33 || payload.size == 34) { "WIF 长度非法" }
        require(payload[0] == 0x80.toByte()) { "WIF 版本字节非法" }
        val compressed = payload.size == 34
        if (compressed) require(payload[33] == 0x01.toByte()) { "WIF 压缩标志非法" }
        return payload.copyOfRange(1, 33) to compressed
    }

    private fun parseJsonArray(text: String): ByteArray {
        val body = text.trim().removePrefix("[").removeSuffix("]")
        if (body.isBlank()) return ByteArray(0)
        val values = body.split(',').map { it.trim() }
        require(values.size <= 64) { "私钥数组过长" }
        return ByteArray(values.size) { index ->
            val value = values[index].toIntOrNull()
            require(value != null && value in 0..255) { "私钥数组元素非法" }
            value.toByte()
        }
    }

    fun ed25519PublicKey(seed: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 种子必须为 32 字节" }
        return Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    }

    private val HEX_32 = Regex("^(0x)?[0-9a-fA-F]{64}$")
    private val HEX_64 = Regex("^(0x)?[0-9a-fA-F]{128}$")
}
