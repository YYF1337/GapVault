package org.gapvault.core.chain

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ChainRegistry 与内置适配器测试：适配器派生结果必须与派生器一致。 */
class ChainAdapterTest {

    private val mnemonic = "abandon abandon abandon abandon abandon abandon " +
        "abandon abandon abandon abandon abandon about"

    @Test
    fun `registry exposes builtin adapters`() {
        val all = ChainRegistry.all
        assertTrue(all.size >= 5, "内置适配器数量不足")
        assertNotNull(ChainRegistry.forChain(Chain.LTC))
        assertNotNull(ChainRegistry.forChain(Chain.DOGE))
        assertNotNull(ChainRegistry.forChain(Chain.BCH))
        assertNotNull(ChainRegistry.forChain(Chain.ZEC))
        assertNotNull(ChainRegistry.forChain(Chain.XLM))
        assertEquals(null, ChainRegistry.forChain(Chain.BTC))
    }

    @Test
    fun `adapter derivation matches deriver`() {
        val seed = org.gapvault.core.evm.Bip32.seedFromMnemonic(mnemonic.split(' '))
        try {
            listOf(Chain.LTC, Chain.DOGE, Chain.BCH, Chain.ZEC, Chain.XLM).forEach { chain ->
                val adapter = ChainRegistry.forChain(chain)!!
                val viaAdapter = adapter.deriveFromSeed(seed, 0)
                val viaDeriver = ChainAccountDeriver.derive(mnemonic.split(' '), chain)
                assertEquals(viaDeriver.address, viaAdapter.address, "${chain.displayName} 地址不一致")
                assertEquals(viaDeriver.path, viaAdapter.path)
            }
        } finally {
            seed.fill(0)
        }
    }

    @Test
    fun `adapter supports address index derivation`() {
        val seed = org.gapvault.core.evm.Bip32.seedFromMnemonic(mnemonic.split(' '))
        try {
            val adapter = ChainRegistry.forChain(Chain.LTC)!!
            val index1 = adapter.deriveFromSeed(seed, 1)
            assertEquals("m/84'/2'/0'/0/1", index1.path)
            val viaDeriver = ChainAccountDeriver.deriveAtIndex(mnemonic.split(' '), Chain.LTC, 1)
            assertEquals(viaDeriver.address, index1.address)
        } finally {
            seed.fill(0)
        }
    }
}
