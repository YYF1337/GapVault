package org.gapsigner.core.ur

import com.gorunjinian.bcur.Cbor
import com.gorunjinian.bcur.ResultType
import com.gorunjinian.bcur.UR
import com.gorunjinian.bcur.URDecoder
import com.gorunjinian.bcur.UREncoder
import java.util.Base64

/**
 * BC-UR v2 传输封装。
 *
 * 仅处理 `crypto-psbt` 类型，供 BTC 原生多签的 PSBT 往返使用。
 * 传输层不接触私钥。
 */
object PsbtUr {

    const val TYPE: String = "crypto-psbt"

    /** 将 base64 PSBT 编码为二维码帧序列；单帧时返回一条。 */
    fun encode(psbtBase64: String, maxFragmentLen: Int = 200): List<String> {
        require(maxFragmentLen > 0) { "分片长度必须大于 0" }
        val raw = Base64.getDecoder().decode(psbtBase64)
        val ur = UR(TYPE, Cbor.wrapInByteString(raw))
        val encoder = UREncoder(ur, maxFragmentLen)
        if (encoder.isSinglePart()) {
            return listOf(encoder.nextPart())
        }
        return List(encoder.seqLen) { encoder.nextPart() }
    }
}

/** 逐帧接收二维码内容，完成后返回 base64 PSBT。 */
class PsbtUrDecoder {

    private val decoder = URDecoder()

    val progress: Double
        get() = decoder.estimatedPercentComplete

    /**
     * 输入一帧二维码文本。
     * 未收齐返回 null；收齐且类型正确时返回 base64 PSBT。
     */
    fun receive(part: String): String? {
        if (!decoder.receivePart(part)) return null
        val result = decoder.result ?: return null
        if (result.type != ResultType.SUCCESS) return null
        val ur = result.ur ?: return null
        require(ur.type == PsbtUr.TYPE) { "UR 类型不匹配: ${ur.type}" }
        val raw = Cbor.unwrapByteString(ur.cborData)
        return Base64.getEncoder().encodeToString(raw)
    }
}
