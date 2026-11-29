package org.gapvault.core.monero

import org.gapvault.core.chain.ChainAddresses
import org.gapvault.core.chain.Hashes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 冷端子地址路径：由 spend key 派生，0/0 必须等于主地址。 */
class MoneroSubaddressFromKeyTest {

    private val spendKey = "6ee02ef8647856f4080882a1ec4fabee19ec047ca24d3abb13c0ce589a46f702"

    /** 同一 spend key 在 ChainAccountTest 中验证过的主地址。 */
    private val primary =
        "43A8A4fqgD698bedTnjaqBdF9MgHEiiCq2nNXNMtqzNj3t1Fv2VsDc9i8zyFh6srcgdkQs5bhpwrvHPY646xu8ijSyeWRnJ"

    @Test
    fun `index 0 0 returns the primary address`() {
        val derived = MoneroSubaddress.fromSpendKey(Hashes.hexToBytes(spendKey))
        assertEquals(primary, derived.address)
        assertEquals(MoneroAddressType.STANDARD, MoneroAddress.decode(derived.address)!!.type)
        // 主地址的 spend/view 公钥必须与独立派生结果一致
        val keys = ChainAddresses.moneroKeys(Hashes.hexToBytes(spendKey))
        assertEquals(Hashes.bytesToHex(keys.spend), Hashes.bytesToHex(derived.spend))
        assertEquals(Hashes.bytesToHex(keys.view), Hashes.bytesToHex(derived.view))
    }

    @Test
    fun `other indices produce subaddresses`() {
        val first = MoneroSubaddress.fromSpendKey(Hashes.hexToBytes(spendKey), minor = 1)
        val second = MoneroSubaddress.fromSpendKey(Hashes.hexToBytes(spendKey), major = 1)
        assertEquals(MoneroAddressType.SUBADDRESS, MoneroAddress.decode(first.address)!!.type)
        assertEquals(MoneroAddressType.SUBADDRESS, MoneroAddress.decode(second.address)!!.type)
        assertEquals(95, first.address.length)
        assert(first.address != primary)
        assert(first.address != second.address)
    }

    @Test
    fun `derivation is deterministic`() {
        val a = MoneroSubaddress.fromSpendKey(Hashes.hexToBytes(spendKey), major = 2, minor = 3).address
        val b = MoneroSubaddress.fromSpendKey(Hashes.hexToBytes(spendKey), major = 2, minor = 3).address
        assertEquals(a, b)
    }
}
