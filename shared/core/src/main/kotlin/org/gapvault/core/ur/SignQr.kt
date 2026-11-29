package org.gapvault.core.ur

import com.gorunjinian.bcur.Cbor
import com.gorunjinian.bcur.ResultType
import com.gorunjinian.bcur.URDecoder
import org.gapvault.core.util.Base64Codec

/** 统一签名二维码解码结果：BTC PSBT 或 dApp 文本请求。 */
sealed interface SignQrPayload {
    data class Psbt(val base64: String) : SignQrPayload
    data class Text(val value: String) : SignQrPayload
}

/**
 * 逐帧接收 BC-UR v2，根据 UR 类型区分 `crypto-psbt` 与 `bytes`。
 *
 * 不修改帧内容，也不猜测类型；未知类型直接拒绝。
 */
class SignQrDecoder {

    private val decoder = URDecoder()

    val progress: Double
        get() = decoder.estimatedPercentComplete

    fun receive(part: String): SignQrPayload? {
        if (!decoder.receivePart(part)) return null
        val result = decoder.result ?: return null
        if (result.type != ResultType.SUCCESS) return null
        val ur = result.ur ?: return null
        return when (ur.type) {
            PsbtUr.TYPE -> SignQrPayload.Psbt(
                Base64Codec.encode(Cbor.unwrapByteString(ur.cborData))
            )
            TextUr.TYPE -> SignQrPayload.Text(
                String(Cbor.unwrapByteString(ur.cborData), Charsets.UTF_8)
            )
            else -> throw IllegalArgumentException("不支持的签名二维码类型: ${ur.type}")
        }
    }
}
