package org.gapvault.core.ur

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PsbtUrTest {

    @Test
    fun `单帧与多帧均可还原原始字节`() {
        val payload = ByteArray(600) { (it * 7).toByte() }
        val encoded = Base64.getEncoder().encodeToString(payload)

        val single = PsbtUr.encode(encoded, maxFragmentLen = 2000)
        assertEquals(1, single.size)

        val multi = PsbtUr.encode(encoded, maxFragmentLen = 100)
        assertTrue(multi.size > 1)

        val decoder = PsbtUrDecoder()
        var restored: String? = null
        for (part in multi) {
            restored = decoder.receive(part) ?: restored
        }
        assertNotNull(restored)
        assertEquals(encoded, restored)
    }

    @Test
    fun `二维码帧均以 UR 前缀开头`() {
        val encoded = Base64.getEncoder().encodeToString(ByteArray(300) { 1 })
        PsbtUr.encode(encoded, maxFragmentLen = 80).forEach {
            assertTrue(it.startsWith("ur:crypto-psbt/"), it)
        }
    }

    @Test
    fun `不同余数字节可完成 Base64 往返`() {
        for (size in 1..5) {
            val payload = ByteArray(size) { it.toByte() }
            val encoded = Base64.getEncoder().encodeToString(payload)
            val frames = PsbtUr.encode(encoded, maxFragmentLen = 2000)
            assertEquals(encoded, PsbtUrDecoder().receive(frames.single()))
        }
    }
}
