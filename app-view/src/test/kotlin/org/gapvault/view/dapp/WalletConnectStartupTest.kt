package org.gapvault.view.dapp

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gapvault.view.dapp.WalletConnectStartup.Action

class WalletConnectStartupTest {
    @Test
    fun firstConfigurationStartsOnlyOnce() = runBlocking {
        val startup = WalletConnectStartup()
        assertEquals(Action.DISABLED, startup.configure(""))
        assertFalse(startup.awaitReady())
        assertEquals(Action.START, startup.configure("first"))
        assertEquals(Action.REUSE, startup.configure("first"))
        assertEquals(Action.RESTART, startup.configure("second"))
        assertEquals(Action.RESTART, startup.configure(""))
        assertEquals(Action.REUSE, startup.configure("first"))
    }

    @Test
    fun pendingLinkWaitsForTheWalletDelegate() = runBlocking {
        val startup = WalletConnectStartup()
        startup.configure("first")
        val pending = async(start = CoroutineStart.UNDISPATCHED) { startup.awaitReady() }
        assertFalse(pending.isCompleted)
        startup.finish(true)
        assertTrue(pending.await())
        assertTrue(startup.awaitReady())
    }

    @Test
    fun timeoutOrFailureDoesNotPair() = runBlocking {
        val startup = WalletConnectStartup()
        startup.configure("first")
        assertFalse(startup.awaitReady(0))
        startup.finish(false)
        assertFalse(startup.awaitReady())
    }
}
