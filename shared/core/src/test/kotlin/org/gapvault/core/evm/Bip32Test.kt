package org.gapvault.core.evm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class Bip32Test {

    private val abandonMnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    @Test
    fun `BIP39 官方种子向量`() {
        val seed = Bip32.seedFromMnemonic(abandonMnemonic, "TREZOR")
        try {
            assertEquals(
                "c55257c360c07c72029aebc1b53c05ed0362ada38ead3e3e9efa3708e5349553" +
                    "1f09a6987599d18264c1e1c92f2cf141630c7a3c4ab7c81b2f001698e7463b04",
                hex(seed)
            )
            assertEquals(64, seed.size)
        } finally {
            seed.fill(0)
        }
    }

    @Test
    fun `BIP32 向量一主密钥`() {
        val seed = hexBytes("000102030405060708090a0b0c0d0e0f")
        Bip32.fromSeed(seed).use { master ->
            assertEquals(
                "e8f32e723decf4051aefac8e2c93c9c5b214313817cdb01a1494b917c8436b35",
                hex(master.privateKey())
            )
            assertEquals(
                "873dff81c02f525623fd1fe5167eac3a55a049de3d314bb42ee227ffed37d508",
                hex(master.chainCode())
            )
            assertEquals(
                "0339a36013301597daef41fbe593a02cc513d0b55527ec2df1050e2e8ff49c85c2",
                hex(master.publicKey())
            )
        }
    }

    @Test
    fun `BIP32 向量一硬化子密钥`() {
        val seed = hexBytes("000102030405060708090a0b0c0d0e0f")
        Bip32.fromSeed(seed).use { master ->
            master.derive(0, hardened = true).use { child ->
                assertEquals(
                    "edb2e14f9ee77d26dd93b4ecede8d16ed408ce149b6cd80b0715a2d911a0afea",
                    hex(child.privateKey())
                )
                assertEquals(
                    "47fdacbd0f1097043b78c63c20c34ef4ed9a111d980047ad16282c7ae6236141",
                    hex(child.chainCode())
                )
                assertEquals(
                    "035a784662a4a20a65bf6aab9ae98a6c068a81c52e4b032c0fb5400c706cfccc56",
                    hex(child.publicKey())
                )
            }
            master.derivePath("m/0'").use { byPath ->
                assertEquals(
                    "edb2e14f9ee77d26dd93b4ecede8d16ed408ce149b6cd80b0715a2d911a0afea",
                    hex(byPath.privateKey())
                )
            }
        }
    }

    @Test
    fun `硬化与普通派生索引不同`() {
        val seed = hexBytes("000102030405060708090a0b0c0d0e0f")
        Bip32.fromSeed(seed).use { master ->
            master.derive(0, hardened = false).use { normal ->
                master.derive(0, hardened = true).use { hardened ->
                    assertFalse(normal.privateKey().contentEquals(hardened.privateKey()))
                }
            }
        }
    }

    @Test
    fun `非法路径被拒绝`() {
        assertFailsWith<IllegalArgumentException> {
            Bip32.fromSeed(hexBytes("000102030405060708090a0b0c0d0e0f")).use {
                it.derivePath("44'/60'/0'")
            }
        }
        assertFailsWith<IllegalArgumentException> {
            Bip32.fromSeed(hexBytes("000102030405060708090a0b0c0d0e0f")).use {
                it.derivePath("m/x")
            }
        }
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun hexBytes(value: String): ByteArray =
        ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
