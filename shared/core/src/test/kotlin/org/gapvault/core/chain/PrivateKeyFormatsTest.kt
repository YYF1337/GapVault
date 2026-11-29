package org.gapvault.core.chain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** 私钥解析：格式、范围与错误键。 */
class PrivateKeyFormatsTest {

    private val xmrSpendKey =
        "6ee02ef8647856f4080882a1ec4fabee19ec047ca24d3abb13c0ce589a46f702"

    @Test
    fun `monero rejects hex spend key with keyed error`() {
        val error = assertThrows(PrivateKeyParseException::class.java) {
            PrivateKeyFormats.parse(Chain.XMR, xmrSpendKey)
        }
        assertEquals(PrivateKeyError.XMR_HEX_OR_25_WORDS, error.error)
    }

    @Test
    fun `monero rejects garbage with keyed error`() {
        val error = assertThrows(PrivateKeyParseException::class.java) {
            PrivateKeyFormats.parse(Chain.XMR, "lorem ipsum dolor sit amet")
        }
        assertEquals(PrivateKeyError.XMR_HEX_OR_25_WORDS, error.error)
    }

    @Test
    fun `secp256k1 rejects wrong size with keyed error`() {
        val error = assertThrows(PrivateKeyParseException::class.java) {
            PrivateKeyFormats.parse(Chain.BTC, "0".repeat(62))
        }
        assertEquals(PrivateKeyError.HEX_OR_WIF, error.error)
    }

    @Test
    fun `secp256k1 hex key round trips`() {
        val key = "1".repeat(64)
        PrivateKeyFormats.parse(Chain.EVM, key).use { parsed ->
            assertEquals(key, Hashes.bytesToHex(parsed.secret()))
        }
    }

    @Test
    fun `solana json array parses`() {
        val array = "[" + List(32) { "1" }.joinToString(", ") + "]"
        PrivateKeyFormats.parse(Chain.SOLANA, array).use { parsed ->
            assertEquals(32, parsed.secret().size)
        }
    }
}
