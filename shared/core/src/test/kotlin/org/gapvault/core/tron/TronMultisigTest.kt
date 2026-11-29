package org.gapvault.core.tron

import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals

class TronMultisigTest {

    private val tx = """
        {"txID":"ab","raw_data_hex":"00","raw_data":{},"signature":["0xaa","0xbb"]}
    """.trimIndent()

    @Test
    fun keepsExistingSignaturesAndAppends() {
        val merged = JsonParser.parseString(
            TronMultisig.mergeSignatures(tx, "0xcc")
        ).asJsonObject
        val signatures = merged.getAsJsonArray("signature").map { it.asString }
        assertEquals(listOf("aa", "bb", "cc"), signatures)
    }

    @Test
    fun deduplicatesRepeatedSignature() {
        val merged = JsonParser.parseString(
            TronMultisig.mergeSignatures(tx, "0xAA")
        ).asJsonObject
        val signatures = merged.getAsJsonArray("signature").map { it.asString }
        assertEquals(listOf("aa", "bb"), signatures)
    }

    @Test
    fun addsSignatureWhenAbsent() {
        val merged = JsonParser.parseString(
            TronMultisig.mergeSignatures("""{"txID":"ab","raw_data_hex":"00","raw_data":{}}""", "cc")
        ).asJsonObject
        val signatures = merged.getAsJsonArray("signature").map { it.asString }
        assertEquals(listOf("cc"), signatures)
    }
}
