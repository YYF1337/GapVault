package org.gapvault.core.ton.connect

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NaclBoxTest {

    /** libsodium `crypto_box` 测试向量：curve25519xsalsa20poly1305。 */
    @Test
    fun matchesLibsodiumBoxVector() {
        val alicePrivate = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bobPublic = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val nonce = hex("69696ee955b62b73cd62bda875fc73d68219e0036b7a0b37")
        val message = "ton-connect test payload".toByteArray()

        val expected = "fdd41e99e5cf159eef05757bc96cc60844f10a7717868ec868e1378cad7209c13a6b8af436403c14"

        val boxed = NaclBox.sealRaw(message, nonce, bobPublic, alicePrivate)
        assertEquals(expected, boxed.toHex())

        val shared = NaclBox.beforeNm(bobPublic, alicePrivate)
        assertEquals(
            "1b27556473e985d462cd51197a9a46c76009549eac6474f206c4ee0844f68389",
            shared.toHex()
        )
    }

    @Test
    fun roundTripAndTamperDetection() {
        val (alicePrivate, alicePublic) = NaclBox.generateKeyPair()
        val (bobPrivate, bobPublic) = NaclBox.generateKeyPair()
        val message = "GapVault TON Connect 会话".toByteArray()

        val boxed = NaclBox.seal(message, bobPublic, alicePrivate)
        assertContentEquals(message, NaclBox.open(boxed, alicePublic, bobPrivate))

        val tampered = boxed.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }
        assertNull(NaclBox.open(tampered, alicePublic, bobPrivate))

        val wrongKey = NaclBox.generateKeyPair().first
        assertNull(NaclBox.open(boxed, alicePublic, wrongKey))
    }

    @Test
    fun base64RoundTrip() {
        val (privateKey, publicKey) = NaclBox.generateKeyPair()
        val boxed = NaclBox.seal("payload".toByteArray(), publicKey, privateKey)
        val encoded = Base64.getEncoder().encodeToString(boxed)
        assertNotNull(NaclBox.open(Base64.getDecoder().decode(encoded), publicKey, privateKey))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun hex(value: String): ByteArray =
        ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}

class TonConnectLinkTest {

    private val manifest = "https://example.com/tonconnect-manifest.json"
    private val request = "{\"manifestUrl\":\"$manifest\",\"items\":[{\"name\":\"ton_addr\"}]}"
    private val clientId = "a".repeat(64)

    @Test
    fun parsesUnifiedScheme() {
        val link = "tc://?v=2&id=$clientId&r=${encode(request)}&ret=back&trace_id=trace-1"
        assertTrue(TonConnectLinks.isTonConnect(link))
        val parsed = TonConnectLinks.parse(link)
        assertEquals(clientId, parsed.clientId)
        assertEquals(manifest, parsed.manifestUrl)
        assertEquals("back", parsed.returnStrategy)
        assertEquals("trace-1", parsed.traceId)
        assertEquals(1, parsed.items.size)
        assertEquals(null, (parsed.items.first() as TonConnectItem.Address).network)
    }

    @Test
    fun parsesTonconnectSchemeAndProof() {
        val withProof = "{\"manifestUrl\":\"$manifest\",\"items\":[{\"name\":\"ton_addr\",\"network\":\"-239\"},{\"name\":\"ton_proof\",\"payload\":\"nonce\"}]}"
        val link = "tonconnect://?v=2&id=$clientId&r=${encode(withProof)}"
        val parsed = TonConnectLinks.parse(link)
        assertTrue(parsed.requestsProof)
        assertEquals("-239", parsed.requestedNetwork)
    }

    @Test
    fun parsesWalletUniversalLink() {
        val link = "https://app.tonkeeper.com/ton-connect?v=2&id=$clientId&r=${encode(request)}"
        assertTrue(TonConnectLinks.isTonConnect(link))
        assertEquals(manifest, TonConnectLinks.parse(link).manifestUrl)
    }

    @Test
    fun rejectsUnsupportedVersionAndMissingFields() {
        assertFailsWith<TonConnectLinkException> {
            TonConnectLinks.parse("tc://?v=1&id=$clientId&r=${encode(request)}")
        }
        assertFailsWith<TonConnectLinkException> {
            TonConnectLinks.parse("tc://?v=2&r=${encode(request)}")
        }
        assertFailsWith<TonConnectLinkException> {
            TonConnectLinks.parse("tc://?v=2&id=abcd&r=${encode(request)}")
        }
        assertFailsWith<TonConnectLinkException> {
            TonConnectLinks.parse("tc://?v=2&id=$clientId&r=${encode("{}")}")
        }
    }

    @Test
    fun ignoresUnrelatedUrls() {
        assertTrue(!TonConnectLinks.isTonConnect("https://example.com/tonconnect-manifest.json"))
        assertTrue(!TonConnectLinks.isTonConnect("wc:topic@2?relay-protocol=irn"))
    }

    @Test
    fun parsesManifest() {
        val parsed = TonConnectLinks.parseManifest(
            "{\"url\":\"https://example.com\",\"name\":\"Example\",\"iconUrl\":\"https://example.com/icon.png\"}"
        )
        assertEquals("Example", parsed.name)
        assertEquals("example.com", parsed.host)
        assertFailsWith<TonConnectLinkException> {
            TonConnectLinks.parseManifest("{\"name\":\"x\"}")
        }
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")
}
