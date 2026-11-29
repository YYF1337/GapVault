package org.gapvault.core.ur

import org.gapvault.core.util.Base64Codec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SignQrTest {

    @Test
    fun `区分 psbt 与文本 UR`() {
        val psbt = Base64Codec.encode(ByteArray(200) { it.toByte() })
        val psbtDecoder = SignQrDecoder()
        var psbtResult: SignQrPayload? = null
        PsbtUr.encode(psbt, maxFragmentLen = 40).forEach { part ->
            psbtResult = psbtDecoder.receive(part) ?: psbtResult
        }
        assertEquals(psbt, assertIs<SignQrPayload.Psbt>(psbtResult).base64)

        val textDecoder = SignQrDecoder()
        var textResult: SignQrPayload? = null
        TextUr.encode("GVD1-test-payload", maxFragmentLen = 20).forEach { part ->
            textResult = textDecoder.receive(part) ?: textResult
        }
        assertEquals("GVD1-test-payload", assertIs<SignQrPayload.Text>(textResult).value)
    }
}
