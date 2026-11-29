package org.gapvault.core.monero

import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.Hashes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull

/** Monero 地址编解码与校验；向量来自官方钱包可导出地址与本地派生结果。 */
class MoneroAddressTest {

    /** 官方项目公开募捐地址（主网标准地址）。 */
    private val donation =
        "44AFFq5kSiGBoZ4NMDwYtN18obc8AemS33DBLWs3H7otXft3XjrpDtQGv7SqSsaBYBb98uNbr2VBBEt7f2wfn3RVGQBEP3A"

    /** 由 25 词 spend key 派生的地址（与 ChainAccountTest 同一向量）。 */
    private val derived =
        "43A8A4fqgD698bedTnjaqBdF9MgHEiiCq2nNXNMtqzNj3t1Fv2VsDc9i8zyFh6srcgdkQs5bhpwrvHPY646xu8ijSyeWRnJ"

    @Test
    fun `decodes official mainnet address`() {
        val info = assertNotNull(MoneroAddress.decode(donation))
        assertEquals(MoneroNetwork.MAINNET, info.network)
        assertEquals(MoneroAddressType.STANDARD, info.type)
        assertEquals(32, info.spend.size)
        assertEquals(32, info.view.size)
        assertNull(info.paymentId)
    }

    @Test
    fun `derived address roundtrips with same public keys`() {
        val info = assertNotNull(MoneroAddress.decode(derived))
        val keys = ChainAddresses.moneroKeys(Hashes.hexToBytes(SPEND_KEY))
        assertTrue(info.spend.contentEquals(keys.spend))
        assertTrue(info.view.contentEquals(keys.view))
        assertEquals(derived, MoneroAddress.encode(info.network, info.type, info.spend, info.view))
    }

    @Test
    fun `rejects tampered checksum`() {
        val tampered = donation.dropLast(1) + if (donation.last() == 'A') "B" else "A"
        assertNull(MoneroAddress.decode(tampered))
        assertFalse(MoneroAddress.isValid(tampered))
    }

    @Test
    fun `rejects wrong length and non base58 characters`() {
        assertNull(MoneroAddress.decode(donation.dropLast(1)))
        assertNull(MoneroAddress.decode(donation + "A"))
        assertNull(MoneroAddress.decode(donation.replaceRange(10, 11, "0")))
        assertNull(MoneroAddress.decode(""))
    }

    @Test
    fun `integrated address carries payment id`() {
        val info = assertNotNull(MoneroAddress.decode(donation))
        val paymentId = ByteArray(8) { (it + 1).toByte() }
        val integrated = MoneroAddress.encode(
            MoneroNetwork.MAINNET, MoneroAddressType.INTEGRATED,
            info.spend, info.view, paymentId
        )
        assertEquals(MoneroAddress.INTEGRATED_LENGTH, integrated.length)
        val decoded = assertNotNull(MoneroAddress.decode(integrated))
        assertEquals(MoneroAddressType.INTEGRATED, decoded.type)
        assertTrue(decoded.paymentId!!.contentEquals(paymentId))
        assertTrue(MoneroAddress.isValid(integrated))
    }

    @Test
    fun `subaddress roundtrips across networks`() {
        val info = assertNotNull(MoneroAddress.decode(donation))
        for (network in listOf(MoneroNetwork.MAINNET, MoneroNetwork.TESTNET, MoneroNetwork.STAGENET)) {
            val sub = MoneroAddress.encode(
                network, MoneroAddressType.SUBADDRESS, info.spend, info.view
            )
            val decoded = assertNotNull(MoneroAddress.decode(sub))
            assertEquals(network, decoded.network)
            assertEquals(MoneroAddressType.SUBADDRESS, decoded.type)
            assertEquals(MoneroAddress.STANDARD_LENGTH, sub.length)
        }
    }

    @Test
    fun `network prefix must match`() {
        val info = assertNotNull(MoneroAddress.decode(donation))
        val testnet = MoneroAddress.encode(
            MoneroNetwork.TESTNET, MoneroAddressType.STANDARD, info.spend, info.view
        )
        assertFalse(MoneroAddress.isValid(testnet, MoneroNetwork.MAINNET))
        assertTrue(MoneroAddress.isValid(testnet, MoneroNetwork.TESTNET))
        assertTrue(MoneroAddress.isValid(donation, MoneroNetwork.MAINNET))
    }

    @Test
    fun `view key derives the matching view public key`() {
        val spend = Hashes.hexToBytes(SPEND_KEY)
        val viewKey = ChainAddresses.moneroViewKey(spend)
        assertEquals(32, viewKey.size)
        assertTrue(viewKey.contentEquals(ChainAddresses.moneroViewKey(spend)), "派生必须确定")
        val keys = ChainAddresses.moneroKeys(spend)
        assertTrue(
            keys.view.contentEquals(ChainAddresses.moneroAddressPublicKey(viewKey)),
            "view 公钥必须由同一标量导出"
        )
    }

    private companion object {
        const val SPEND_KEY = "6ee02ef8647856f4080882a1ec4fabee19ec047ca24d3abb13c0ce589a46f702"
    }
}
