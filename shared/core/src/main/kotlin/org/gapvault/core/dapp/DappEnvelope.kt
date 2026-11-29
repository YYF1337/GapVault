package org.gapvault.core.dapp

import org.gapvault.core.util.Base64Codec

/** 观察端转发给冷端的 dApp 请求载荷。 */
data class DappEnvelopePayload(
    val protocol: DappProtocol,
    val raw: String
)

/** 冷端签名结果；[signature] 为签名十六进制或已签名原始交易。 */
data class DappSignature(
    val address: String,
    val chain: String,
    val method: String,
    val signature: String
)

/**
 * dApp 请求二维码载荷。
 *
 * 格式：`GVD1|<协议>|<Base64 原始请求>`，可用通用文本 UR 分帧。
 */
object DappEnvelope {

    private const val PREFIX = "GVD1"
    private const val SIGNATURE_PREFIX = "GVS1"

    fun encode(request: DappRequest): String =
        encode(request.protocol, request.raw)

    fun encode(protocol: DappProtocol, raw: String): String =
        listOf(PREFIX, protocol.name, Base64Codec.encode(raw.toByteArray(Charsets.UTF_8)))
            .joinToString("|")

    fun isEnvelope(text: String): Boolean = text.startsWith("$PREFIX|")

    fun decode(text: String): DappEnvelopePayload {
        val parts = text.trim().split('|')
        require(parts.size == 3 && parts[0] == PREFIX) { "不是 GapVault dApp 请求" }
        val protocol = runCatching { DappProtocol.valueOf(parts[1]) }
            .getOrElse { throw DappDecodeException("未知协议: ${parts[1]}") }
        val raw = runCatching {
            String(Base64Codec.decode(parts[2]), Charsets.UTF_8)
        }.getOrElse { throw DappDecodeException("dApp 请求编码损坏") }
        return DappEnvelopePayload(protocol, raw)
    }

    fun encodeSignature(result: DappSignature): String = listOf(
        SIGNATURE_PREFIX,
        result.address,
        result.chain,
        result.method,
        result.signature
    ).joinToString("|")

    fun isSignature(text: String): Boolean = text.startsWith("$SIGNATURE_PREFIX|")

    fun decodeSignature(text: String): DappSignature {
        val parts = text.trim().split('|')
        require(parts.size == 5 && parts[0] == SIGNATURE_PREFIX) {
            "不是 GapVault 签名结果"
        }
        return DappSignature(
            address = parts[1],
            chain = parts[2],
            method = parts[3],
            signature = parts[4]
        )
    }
}
