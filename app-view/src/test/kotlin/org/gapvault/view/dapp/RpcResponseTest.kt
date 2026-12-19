package org.gapvault.view.dapp

import org.gapvault.core.network.NetworkCatalog
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RpcResponseTest {
    @Test
    fun boundsDecodedBytesForPlainAndGzipStreams() {
        val plain = "余额".repeat(2048).toByteArray()
        val compressed = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(plain) }
        }.toByteArray()
        for ((bytes, gzip) in listOf(plain to false, compressed to true)) {
            assertEquals(String(plain), RpcHttp.readBody(bytes.inputStream(), gzip, plain.size))
            assertFailsWith<IllegalStateException> {
                RpcHttp.readBody(bytes.inputStream(), gzip, plain.size - 1)
            }
        }
    }

    @Test
    fun bitcoinAmountsNeverRoundDownOrOverflow() {
        assertEquals(1L, UtxoRpc.parseUnits("0.00000001"))
        assertEquals(100000000L, UtxoRpc.parseUnits("1.000000000"))
        for (raw in listOf("1.000000001", "-1", "1e20", "9223372036854775808")) {
            assertNull(UtxoRpc.parseUnits(raw))
        }
    }

    @Test
    fun evmQuantitiesAreUnsignedAndBounded() {
        assertEquals(BigInteger.ZERO, EvmRpc.parseQuantity("0x0"))
        assertEquals(BigInteger.TEN, EvmRpc.parseQuantity("0x0a"))
        assertEquals(BigInteger.ONE.shiftLeft(256) - BigInteger.ONE, EvmRpc.parseQuantity("0x" + "f".repeat(64)))
        for (raw in listOf("", "0x", "0x-1", "-2", "+1", "null", "0x" + "f".repeat(65))) {
            assertNull(EvmRpc.parseQuantity(raw))
        }
    }

    @Test
    fun evmNetworksUseTheirOwnNativeAssetPrice() {
        fun id(key: String) = FiatPrice.priceId(NetworkCatalog.byKey(key)!!)
        assertEquals("ethereum", id("EVM:8453"))
        assertEquals("binancecoin", id("EVM:56"))
        assertEquals("avalanche-2", id("EVM:43114"))
        assertEquals("ethereum-classic", id("EVM:61"))
        assertEquals("stellar", id("XLM"))
    }
}
