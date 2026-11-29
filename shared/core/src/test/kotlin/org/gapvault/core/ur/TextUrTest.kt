package org.gapvault.core.ur

import org.gapvault.core.btc.ScriptType
import org.gapvault.core.watch.ExportedWallet
import org.gapvault.core.watch.WatchExport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TextUrTest {

    @Test
    fun `多钱包导出可经多帧 UR 往返`() {
        val key = "[cfa3fdbe/48'/0'/0'/2']xpub6Eg4voGbt7QtzPyRyevpFLEyKehzPkQmTEoMsXwpb612puMxfhaGKTPgaHFaEWmjPx2YQ5iu5V32B4HwMQjQBiCGvExAXfhHvFxiMuMCHGK"
        val wallets = List(4) { index ->
            ExportedWallet("钱包 $index", ScriptType.P2WSH, 2, listOf(key, key.replace("cfa3fdbe", "66bca89d")))
        }
        val payload = WatchExport.encode(wallets)

        val frames = TextUr.encode(payload, maxFragmentLen = 60)
        assertTrue(frames.size > 1)
        assertTrue(frames.all { it.startsWith("ur:bytes/") })

        val decoder = TextUrDecoder()
        var restored: String? = null
        for (part in frames) {
            restored = decoder.receive(part) ?: restored
        }
        assertNotNull(restored)
        assertEquals(wallets, WatchExport.decode(restored))
    }
}
