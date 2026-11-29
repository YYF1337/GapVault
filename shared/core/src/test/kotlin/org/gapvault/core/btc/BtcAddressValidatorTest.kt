package org.gapvault.core.btc

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 地址校验：语法、校验和与网络必须同时正确。 */
class BtcAddressValidatorTest {

    private val mainnetSegwit = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"

    @Test
    fun `accepts valid mainnet addresses`() {
        assertTrue(BtcAddressValidator.isValid(mainnetSegwit))
        assertTrue(BtcAddressValidator.isValid("  $mainnetSegwit  "))
        assertTrue(
            BtcAddressValidator.isValid("1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2")
        )
    }

    @Test
    fun `rejects broken checksums and empty input`() {
        assertFalse(BtcAddressValidator.isValid(""), "empty")
        assertFalse(BtcAddressValidator.isValid("   "), "spaces")
        // 改动有效地址的最后一个字符，校验和必然不匹配
        val corrupted = mainnetSegwit.dropLast(1) +
            if (mainnetSegwit.last() == 'q') "p" else "q"
        assertFalse(BtcAddressValidator.isValid(corrupted), "broken checksum")
        assertFalse(BtcAddressValidator.isValid("not-an-address"), "garbage")
    }

    @Test
    fun `rejects address of another network`() {
        val testnet = "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"
        assertFalse(BtcAddressValidator.isValid(testnet, BtcNetwork.MAINNET))
        assertTrue(BtcAddressValidator.isValid(testnet, BtcNetwork.TESTNET))
    }
}
