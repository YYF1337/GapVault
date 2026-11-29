package org.gapvault.core.ur

import com.gorunjinian.bcur.Cbor
import com.gorunjinian.bcur.ResultType
import com.gorunjinian.bcur.UR
import com.gorunjinian.bcur.URDecoder
import com.gorunjinian.bcur.UREncoder

/**
 * 通用 UTF-8 文本的 BC-UR v2 传输。
 *
 * 使用标准 `bytes` 类型，承载钱包导出等非 PSBT 数据。
 */
object TextUr {

    const val TYPE: String = "bytes"

    fun encode(text: String, maxFragmentLen: Int = 120): List<String> {
        require(maxFragmentLen > 0) { "分片长度必须大于 0" }
        val ur = UR(TYPE, Cbor.wrapInByteString(text.toByteArray(Charsets.UTF_8)))
        val encoder = UREncoder(ur, maxFragmentLen)
        if (encoder.isSinglePart()) return listOf(encoder.nextPart())
        return List(encoder.seqLen) { encoder.nextPart() }
    }
}

/** 逐帧接收文本 UR，收齐后返回原始 UTF-8 文本。 */
class TextUrDecoder {

    private val decoder = URDecoder()

    val progress: Double
        get() = decoder.estimatedPercentComplete

    fun receive(part: String): String? {
        if (!decoder.receivePart(part)) return null
        val result = decoder.result ?: return null
        if (result.type != ResultType.SUCCESS) return null
        val ur = result.ur ?: return null
        require(ur.type == TextUr.TYPE) { "UR 类型不匹配: ${ur.type}" }
        return String(Cbor.unwrapByteString(ur.cborData), Charsets.UTF_8)
    }
}
