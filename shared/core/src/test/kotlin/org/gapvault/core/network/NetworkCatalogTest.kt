package org.gapvault.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NetworkCatalogTest {

    @Test
    fun defaultOrderContainsAllNetworks() {
        assertEquals(40, NetworkCatalog.all.size)
        assertEquals(NetworkCatalog.all.map { it.networkKey }, NetworkCatalog.defaultOrder)
        assertEquals(12, NetworkCatalog.hot.size)
        assertEquals(40, NetworkCatalog.all.map { it.networkKey }.distinct().size)
    }

    @Test
    fun orderedKeepsSavedOrderAndAppendsNewNetworks() {
        val ordered = NetworkCatalog.ordered(listOf("TON", "EVM:56", "UNKNOWN"))
        assertEquals("TON", ordered[0].networkKey)
        assertEquals("EVM:56", ordered[1].networkKey)
        assertEquals(40, ordered.size)
        assertEquals("BTC", ordered[2].networkKey)
    }

    @Test
    fun evmNetworksExposeChainId() {
        val hyperliquid = NetworkCatalog.byKey("EVM:999")
        assertEquals("Hyperliquid", hyperliquid?.displayName)
        assertEquals(999L, hyperliquid?.evmChainId)
        assertEquals(true, hyperliquid?.supportsSigning)
    }

    @Test
    fun evmChainIdsCoverCatalog() {
        val expected = NetworkCatalog.all.mapNotNull { it.evmChainId }.toSet()
        assertEquals(20, expected.size)
        assertEquals(expected, NetworkCatalog.evmChainIds)
        assertTrue(999L in NetworkCatalog.evmChainIds)
    }
}
