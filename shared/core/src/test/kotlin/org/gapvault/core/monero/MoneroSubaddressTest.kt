package org.gapvault.core.monero

import org.gapvault.core.chain.Hashes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Monero 子地址派生测试。
 *
 * 向量取自 dan-da/subaddress-derive-xmr README（与 monero-wallet-cli `address new` 对照）：
 * 同一组 view 私钥 + spend 公钥，账户 0/1、索引 0/1/2 的地址。
 */
class MoneroSubaddressTest {

    private val viewPrivate =
        "25d014a444fb7a1e6836c680d3ec1b6eed628a29c3c85e0379fb89f53c4c610a"
    private val spendPublic =
        "dce90ff7304d8b648bfbac69624b4c6562340c5c748a8a6d2c84bad3b76fe974"

    private val vectors = listOf(
        Triple(0, 0, "49zf2PF7nLSHpRwWcPG8ePHxYnR6eFmYuKG8Akpq5vFALTzZzMdv3kC36fCSP3UfFdMrY51QAs5NGiGuwXK6YMa3Nk7549x"),
        Triple(0, 1, "87i7kA61fNvMboXiYWHVygPAggKJPETFqLXXcdH4mQTrECvrTxZMtt6e6owj1k8jUVjNR11eBuBMWHFBtxAwEVcm9dcSUxr"),
        Triple(0, 2, "8A9XmWsATrhfedtNhTMNKELwfCwMVAk2iVTdUJdFRb2AC4tV4VeBjsCLYR9cSQTwnvLo4MAuQFMLP6Si4xp6t6BS788db3t"),
        Triple(1, 0, "87G36SRd8Ru9YG9xXjq3i7hAiHTEpVfRdjZEqn5KcWk28oFbEaNWDCiJTcL9BqrZQ8cFtonzJY3zz3LsTT95wdunQhRqW5g"),
        Triple(1, 1, "88jg9HNvkisAYFz9J3gr9H4jsz4kMA1yu4Pm8qrwoieuRtarWNX5a2ac5pAwxz3Kphgn1391RgKPe5oZ1uuWmbnwMiVkkaZ"),
        Triple(1, 2, "86V9FP5VWUc3dSrAKuJHp1AotL6CU41z3fjBUDetGzpGK8jDW7bPeVL6BJNjK8SVrf1795oPMmw78HbK1JoH1cqtKoQuPyj")
    )

    @Test
    fun `matches official subaddress vectors`() {
        for ((major, minor, expected) in vectors) {
            val derived = MoneroSubaddress.derive(
                Hashes.hexToBytes(viewPrivate),
                Hashes.hexToBytes(spendPublic),
                MoneroNetwork.MAINNET,
                major,
                minor
            )
            assertEquals(expected, derived.address, "subaddress ($major,$minor)")
        }
    }

    @Test
    fun `index zero zero is the primary address`() {
        val primary = MoneroSubaddress.derive(
            Hashes.hexToBytes(viewPrivate),
            Hashes.hexToBytes(spendPublic),
            MoneroNetwork.MAINNET,
            0,
            0
        )
        val decoded = MoneroAddress.decode(primary.address)!!
        assertEquals(MoneroAddressType.STANDARD, decoded.type)
        assertTrue(decoded.spend.contentEquals(Hashes.hexToBytes(spendPublic)))
    }

    @Test
    fun `subaddress addresses parse as subaddress type`() {
        for ((major, minor, expected) in vectors.drop(1)) {
            val decoded = MoneroAddress.decode(expected)!!
            assertEquals(MoneroAddressType.SUBADDRESS, decoded.type, "($major,$minor)")
            assertEquals(MoneroNetwork.MAINNET, decoded.network)
        }
    }

    @Test
    fun `subaddresses differ from each other and from primary`() {
        val primary = MoneroSubaddress.derive(
            Hashes.hexToBytes(viewPrivate), Hashes.hexToBytes(spendPublic)
        ).address
        val first = MoneroSubaddress.derive(
            Hashes.hexToBytes(viewPrivate), Hashes.hexToBytes(spendPublic), minor = 1
        ).address
        val second = MoneroSubaddress.derive(
            Hashes.hexToBytes(viewPrivate), Hashes.hexToBytes(spendPublic), major = 1
        ).address
        assertNotEquals(primary, first)
        assertNotEquals(primary, second)
        assertNotEquals(first, second)
    }

    @Test
    fun `testnet subaddress uses testnet prefix`() {
        val derived = MoneroSubaddress.derive(
            Hashes.hexToBytes(viewPrivate),
            Hashes.hexToBytes(spendPublic),
            MoneroNetwork.TESTNET,
            0,
            1
        )
        assertEquals(MoneroNetwork.TESTNET, MoneroAddress.decode(derived.address)!!.network)
    }

    @Test
    fun `rejects invalid inputs`() {
        assertThrows(IllegalArgumentException::class.java) {
            MoneroSubaddress.derive(ByteArray(31), Hashes.hexToBytes(spendPublic))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MoneroSubaddress.derive(Hashes.hexToBytes(viewPrivate), ByteArray(31))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MoneroSubaddress.derive(Hashes.hexToBytes(viewPrivate), Hashes.hexToBytes(spendPublic), minor = -1)
        }
    }
}
