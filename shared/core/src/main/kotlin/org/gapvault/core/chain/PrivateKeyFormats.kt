package org.gapvault.core.chain

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import java.math.BigInteger

/** 导入私钥解析结果。私钥以字节驻留，[close] 时清零。 */
class ParsedPrivateKey(
    val chain: Chain,
    private val secret: ByteArray,
    val compressed: Boolean
) : AutoCloseable {

    fun secret(): ByteArray = secret.copyOf()

    fun zeroize() = secret.fill(0)

    override fun close() = zeroize()
}

/** 私钥解析失败的稳定错误键；界面据此选择本地化文案，不再直接展示内部信息。 */
enum class PrivateKeyError {
    NOT_IMPORTABLE,
    EMPTY,
    XMR_HEX_OR_25_WORDS,
    HEX_OR_WIF,
    HEX_OR_BASE58,
    SECP_SIZE,
    SECP_RANGE,
    ED_SIZE,
    ED_PUB_MISMATCH,
    WIF_LEN,
    WIF_VER,
    WIF_COMP,
    ARRAY_LEN,
    ARRAY_ELEM,
    ED_SEED_SIZE
}

class PrivateKeyParseException(
    val error: PrivateKeyError,
    detail: String
) : IllegalArgumentException(detail)

/**
 * 按链解析常见私钥格式。
 *
 * 支持十六进制、WIF、Base58、Solana JSON 数组与 64 字节 seed||pubkey；
 * Monero 支持 25 词官方助记词或 32 字节十六进制 spend key。
 * 任何长度、曲线或校验不匹配均拒绝，不做截断。
 */
object PrivateKeyFormats {

    private fun fail(error: PrivateKeyError, detail: String): Nothing =
        throw PrivateKeyParseException(error, detail)

    fun parse(chain: Chain, text: String): ParsedPrivateKey {
        if (!chain.importable) fail(PrivateKeyError.NOT_IMPORTABLE, "${chain.displayName} does not support key import")
        val raw = text.trim()
        if (raw.isEmpty()) fail(PrivateKeyError.EMPTY, "empty key")

        if (chain == Chain.XMR) {
            // 仅接受官方 25 词助记词；十六进制私钥、24 词及其他词数一律拒绝。
            val tokens = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.size == 25) {
                val spendKey = org.gapvault.core.backup.monero.MoneroMnemonic.decode(tokens)
                return ParsedPrivateKey(chain, spendKey, compressed = true)
            }
            fail(PrivateKeyError.XMR_HEX_OR_25_WORDS, "Monero requires the official 25-word mnemonic")
        }

        if (chain == Chain.SOLANA && raw.startsWith("[")) {
            val bytes = parseJsonArray(raw)
            return ed25519(chain, bytes)
        }

        val hex = if (HEX_32.matches(raw) || HEX_64.matches(raw)) {
            Hashes.hexToBytes(raw.removePrefix("0x").removePrefix("0X"))
        } else {
            null
        }
        if (hex != null) {
            return when (chain.family) {
                ChainFamily.SECP256K1 -> secp256k1(chain, hex, compressed = true)
                ChainFamily.ED25519 -> ed25519(chain, hex)
                ChainFamily.NONE -> fail(PrivateKeyError.NOT_IMPORTABLE, "${chain.displayName} does not support key import")
            }
        }

        if (chain.family == ChainFamily.SECP256K1) {
            val wif = runCatching { parseWif(raw) }.getOrNull()
            if (wif != null) {
                return secp256k1(chain, wif.first, wif.second)
            }
            fail(PrivateKeyError.HEX_OR_WIF, "key must be 32-byte hex or WIF")
        }

        val bytes = runCatching { Base58.decode(raw) }.getOrElse {
            fail(PrivateKeyError.HEX_OR_BASE58, "key must be hex or Base58")
        }
        return ed25519(chain, bytes)
    }

    private fun secp256k1(chain: Chain, bytes: ByteArray, compressed: Boolean): ParsedPrivateKey {
        if (bytes.size != 32) {
            fail(PrivateKeyError.SECP_SIZE, if (chain == Chain.BTC) "BTC key must be 32-byte hex or WIF" else "key must be 32 bytes")
        }
        val value = BigInteger(1, bytes)
        if (value.signum() <= 0 || value >= org.gapvault.core.evm.Secp256k1.n) {
            fail(PrivateKeyError.SECP_RANGE, "key out of secp256k1 range")
        }
        return ParsedPrivateKey(chain, bytes, compressed)
    }

    private fun ed25519(chain: Chain, bytes: ByteArray): ParsedPrivateKey {
        if (bytes.size != 32 && bytes.size != 64) {
            fail(PrivateKeyError.ED_SIZE, "Ed25519 key must be a 32-byte seed or 64-byte seed||pubkey")
        }
        val seed = if (bytes.size == 64) {
            val derived = ed25519PublicKey(bytes.copyOfRange(0, 32))
            if (!derived.contentEquals(bytes.copyOfRange(32, 64))) {
                fail(PrivateKeyError.ED_PUB_MISMATCH, "pubkey half does not match seed")
            }
            bytes.copyOfRange(0, 32)
        } else {
            bytes
        }
        return ParsedPrivateKey(chain, seed, compressed = true)
    }

    private fun parseWif(text: String): Pair<ByteArray, Boolean> {
        val payload = Base58.decodeCheck(text)
        if (payload.size != 33 && payload.size != 34) fail(PrivateKeyError.WIF_LEN, "bad WIF length")
        if (payload[0] != 0x80.toByte()) fail(PrivateKeyError.WIF_VER, "bad WIF version byte")
        val compressed = payload.size == 34
        if (compressed && payload[33] != 0x01.toByte()) fail(PrivateKeyError.WIF_COMP, "bad WIF compression flag")
        return payload.copyOfRange(1, 33) to compressed
    }

    private fun parseJsonArray(text: String): ByteArray {
        val body = text.trim().removePrefix("[").removeSuffix("]")
        if (body.isBlank()) return ByteArray(0)
        val values = body.split(',').map { it.trim() }
        if (values.size > 64) fail(PrivateKeyError.ARRAY_LEN, "key array too long")
        return ByteArray(values.size) { index ->
            val value = values[index].toIntOrNull()
            if (value == null || value !in 0..255) fail(PrivateKeyError.ARRAY_ELEM, "bad array element")
            value.toByte()
        }
    }

    fun ed25519PublicKey(seed: ByteArray): ByteArray {
        if (seed.size != 32) fail(PrivateKeyError.ED_SEED_SIZE, "Ed25519 seed must be 32 bytes")
        return Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    }

    private val HEX_32 = Regex("^(0x)?[0-9a-fA-F]{64}$")
    private val HEX_64 = Regex("^(0x)?[0-9a-fA-F]{128}$")
}
