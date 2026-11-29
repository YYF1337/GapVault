package org.gapvault.core.tron

import com.google.gson.JsonArray
import com.google.gson.JsonParser

/**
 * TRON 多签交易签名合并。
 *
 * 交易 JSON 的 `signature` 为 65 字节 secp256k1 签名数组；
 * 合并时保留链上或前序签名方已有项，并按小写 hex 去重。
 */
object TronMultisig {

    fun mergeSignatures(txJson: String, signatureHex: String): String {
        val root = JsonParser.parseString(txJson).asJsonObject
        val merged = root.deepCopy()
        val signatures = JsonArray()
        val seen = linkedSetOf<String>()
        root.getAsJsonArray("signature")?.forEach { element ->
            val item = element.asString.removePrefix("0x").lowercase()
            if (item.isNotBlank() && seen.add(item)) signatures.add(item)
        }
        val added = signatureHex.removePrefix("0x").lowercase()
        if (added.isNotBlank() && seen.add(added)) signatures.add(added)
        merged.add("signature", signatures)
        return merged.toString()
    }
}
