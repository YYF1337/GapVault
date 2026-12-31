package org.gapvault.core.chain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddressEncodingTest {
    @Test
    fun filecoinSecpVectorAndLegacyUpgrade() {
        // filecoin-project/go-address, TestVectorSecp256k1Address
        val key = "049402fac37e6432a416a3a0ca5426b5185ab3b24f6134efa25ce487c82d2e4e13bf452511e0d2245421f8613bc10d72fa216666a96c3bc13920d3ff233fd0bc05"
        val expected = "f15ihq5ibzwki2b4ep2f46avlkrqzhpqgtga7pdrq"
        assertEquals(expected, ChainAddresses.filecoin(Hashes.hexToBytes(key)))
        assertTrue(ChainAddresses.isFilecoinAddress(expected))
        val legacy = ChainAccount(Chain.FILECOIN, "f1ahva6dvahgzjdihqr7ixtycvnkgde56a2mdde2cg", "imported", key)
        assertEquals(legacy.copy(address = expected), ChainAddresses.upgradeLegacyAddress(legacy))
        val manual = legacy.copy(publicKeyHex = "")
        assertEquals(manual, ChainAddresses.upgradeLegacyAddress(manual))
    }

    @Test
    fun ckbFullAddressMatchesRfc0021() {
        val address = "ckb1qzda0cr08m85hc8jlnfp3zer7xulejywt49kt2rr0vthywaa50xwsqdnnw7qkdnnclfkg59uzn8umtfd2kwxceqxwquc4"
        assertEquals(address, ChainAddresses.ckbSecpAddress(Hashes.hexToBytes("b39bbc0b3673c7d36450bc14cfcdad2d559c6c64")))
        val decoded = Bech32.decode(address, maxLength = 1023)
        assertEquals(Bech32.Variant.BECH32M, decoded.variant)
        assertEquals(Bech32.Variant.BECH32, Bech32.decode("A12UEL5L").variant)
        assertEquals(Bech32.Variant.BECH32M, Bech32.decode("A1LQFN3A").variant)
    }

    @Test
    fun ckbUsesPersonalizedHashAndUpgradesOnlyMatchingKeys() {
        val key = "0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
        val publicKey = Hashes.hexToBytes(key)
        val address = ChainAddresses.ckb(publicKey)
        assertEquals("75178f34549c5fe9cd1a0c57aebd01e7ddf9249e", Hashes.bytesToHex(Bech32.decode(address, 1023).data.copyOfRange(34, 54)))
        val old = Bech32.encode("ckb", byteArrayOf(0, 0) + Hashes.blake2b(publicKey, 160), true)
        val legacy = ChainAccount(Chain.CKB, old, "imported", key)
        assertEquals(legacy.copy(address = address), ChainAddresses.upgradeLegacyAddress(legacy))
        val unrelated = legacy.copy(publicKeyHex = "03" + key.drop(2))
        assertEquals(unrelated, ChainAddresses.upgradeLegacyAddress(unrelated))
    }
}
