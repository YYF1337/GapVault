package org.gapvault.view.dapp

import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals

/** Monero LWS 数值解析与余额估算；不访问网络。 */
class MoneroLwsTest {

    @Test
    fun `parses uint64 strings and rejects garbage`() {
        assertEquals(BigInteger("123456789012"), MoneroLws.parseAmount("123456789012"))
        assertEquals(BigInteger.ZERO, MoneroLws.parseAmount(""))
        assertEquals(BigInteger.ZERO, MoneroLws.parseAmount("abc"))
        assertEquals(BigInteger.ZERO, MoneroLws.parseAmount("-5"))
        assertEquals(BigInteger.ZERO, MoneroLws.parseAmount("1.5"))
    }

    @Test
    fun `balance subtracts spent and locked funds`() {
        val info = MoneroLws.AddressInfo(
            totalReceived = BigInteger("5000000000000"),
            totalSent = BigInteger("1000000000000"),
            lockedFunds = BigInteger("500000000000"),
            scannedHeight = 100,
            blockchainHeight = 120
        )
        assertEquals(BigInteger("3500000000000"), info.balance)
    }

    @Test
    fun `balance never goes negative`() {
        val info = MoneroLws.AddressInfo(
            totalReceived = BigInteger("100"),
            totalSent = BigInteger("200"),
            lockedFunds = BigInteger("0"),
            scannedHeight = 1,
            blockchainHeight = 2
        )
        assertEquals(BigInteger.ZERO, info.balance)
    }
}
