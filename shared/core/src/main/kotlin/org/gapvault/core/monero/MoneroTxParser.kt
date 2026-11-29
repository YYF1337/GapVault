package org.gapvault.core.monero

import java.math.BigInteger

/**
 * Monero 共识交易（version 1/2）解析。
 *
 * 只解析冷端核对所需的字段：版本、解锁高度、输入环（key image + 环大小）、
 * 输出公钥、手续费、RingCT 类型、tx public key 与 payment id。
 *
 * 不解析 Bulletproofs 证明体与环签名本身（体积大且与金额核对无关）；
 * 也不做共识校验（环成员存在性、金额范围等由节点负责）。
 * 仅支持完整交易（pruned 交易缺少部分字段，会被拒绝）。
 */
data class MoneroTx(
    val version: Int,
    val unlockTime: Long,
    val inputs: List<Input>,
    val outputKeys: List<String>,
    val fee: BigInteger?,
    val rctType: Int,
    val txPublicKey: String?,
    val paymentId: String?,
    val extraSize: Int
) {
    data class Input(val ringSize: Int, val keyImage: String)

    /** 是否为 RingCT 交易；非 RingCT（v1 明文金额）不用于现代钱包。 */
    val isRingCt: Boolean get() = rctType > 0

    /** 环大小是否一致；不一致的交易应视为可疑。 */
    val uniformRingSize: Boolean get() = inputs.map { it.ringSize }.distinct().size <= 1
}

object MoneroTxParser {

    /** 解析十六进制交易；任何截断、长度不符或字段越界都会抛 IllegalArgumentException。 */
    fun parse(hex: String): MoneroTx {
        val bytes = decodeHex(hex)
        val reader = Reader(bytes)
        val version = reader.varint().toInt()
        require(version in 1..2) { "不支持的交易版本: $version" }
        val unlockTime = reader.varint()

        val inputCount = reader.varint().toInt()
        require(inputCount in 0..MAX_ITEMS) { "输入数量异常" }
        val inputs = ArrayList<MoneroTx.Input>(inputCount)
        repeat(inputCount) {
            val type = reader.varint().toInt()
            require(type == 2) { "不支持的输入类型: $type" }
            val amount = reader.varint()
            if (version == 1) {
                // v1 明文金额；现代交易不应出现，仍记录下来供核对。
                require(amount >= 0)
            }
            val ringSize = reader.varint().toInt()
            require(ringSize in 1..MAX_RING) { "环大小异常: $ringSize" }
            repeat(ringSize) { reader.varint() }
            inputs += MoneroTx.Input(ringSize, reader.bytes(32).toHex())
        }

        val outputCount = reader.varint().toInt()
        require(outputCount in 1..MAX_ITEMS) { "输出数量异常" }
        val outputs = ArrayList<String>(outputCount)
        repeat(outputCount) {
            reader.varint() // 金额；RingCT 下为 0
            val target = reader.varint().toInt()
            require(target == 2 || target == 3) { "不支持的输出类型: $target" }
            outputs += reader.bytes(32).toHex()
            // txout_to_tagged_key 在公钥后追加 1 字节 view tag。
            if (target == 3) reader.bytes(1)
        }

        val extraSize = reader.varint().toInt()
        require(extraSize in 0..MAX_EXTRA) { "extra 字段长度异常" }
        val extra = reader.bytes(extraSize)
        val extraInfo = parseExtra(extra)

        val rctType = if (reader.remaining() > 0) reader.varint().toInt() else 0
        var fee: BigInteger? = null
        if (rctType > 0) {
            require(rctType in 1..6) { "未知的 RingCT 类型: $rctType" }
            fee = BigInteger(reader.varint().toString())
            if (rctType >= 5) {
                // Bulletproof2 及以后（含 CLSAG）：ecdhInfo 与 outPk 不写计数，
                // 数量由输出数量隐含；ecdh 每项 8 字节，outPk 每项 32 字节。
                repeat(outputCount) { reader.bytes(8) }
                repeat(outputCount) { reader.bytes(32) }
            } else {
                val ecdhCount = reader.varint().toInt()
                require(ecdhCount == outputCount) { "RingCT 输出数量不一致" }
                repeat(ecdhCount) { reader.bytes(ECDH_ENTRY_LEGACY) }
                val outPkCount = reader.varint().toInt()
                require(outPkCount == outputCount) { "RingCT 输出承诺数量不一致" }
                repeat(outPkCount) { reader.bytes(32) }
            }
        }

        return MoneroTx(
            version = version,
            unlockTime = unlockTime,
            inputs = inputs,
            outputKeys = outputs,
            fee = fee,
            rctType = rctType,
            txPublicKey = extraInfo.first,
            paymentId = extraInfo.second,
            extraSize = extraSize
        )
    }

    /**
     * 解析 extra 字段。
     *
     * 标签取值以 monero `cryptonote_basic.h` 为准：
     * 0x00 padding / 结束、0x01 tx public key、0x02 nonce（含 payment id）、
     * 0x03 merge mining、0x04 附加 tx public keys。
     * 遇到未知标签立即停止——无法安全推断其长度，不能猜测跳过。
     */
    private fun parseExtra(extra: ByteArray): Pair<String?, String?> {
        var txPublicKey: String? = null
        var paymentId: String? = null
        val reader = Reader(extra)
        while (reader.remaining() > 0) {
            val tag = reader.varint().toInt()
            when (tag) {
                0 -> return txPublicKey to paymentId
                1 -> txPublicKey = reader.bytes(32).toHex()
                2 -> {
                    // nonce 内部还有 1 字节类型：0x00 = 明文（后续为长度），0x01 = 加密 payment id。
                    val size = reader.varint().toInt()
                    require(size in 0..MAX_EXTRA) { "nonce 长度异常" }
                    paymentId = parseNonce(reader.bytes(size)) ?: paymentId
                }
                3 -> {
                    val depth = reader.varint().toInt()
                    require(depth in 0..MAX_EXTRA_KEYS) { "merge mining 深度异常" }
                    repeat(depth) { reader.bytes(32) }
                    reader.bytes(32)
                }
                4 -> {
                    val count = reader.varint().toInt()
                    require(count in 0..MAX_EXTRA_KEYS) { "附加公钥数量异常" }
                    repeat(count) { reader.bytes(32) }
                }
                else -> return txPublicKey to paymentId
            }
        }
        return txPublicKey to paymentId
    }

    /** nonce 解析：0x01 + 8 字节 = 加密 payment id；0x00 + 长度 + 数据 = 明文（最多 32 字节）。 */
    private fun parseNonce(nonce: ByteArray): String? {
        if (nonce.isEmpty()) return null
        return when (nonce[0].toInt() and 0xff) {
            0x01 -> if (nonce.size >= 9) nonce.copyOfRange(1, 9).toHex() else null
            0x00 -> if (nonce.size >= 2) {
                val length = nonce[1].toInt() and 0xff
                if (length in 1..32 && nonce.size >= 2 + length) {
                    nonce.copyOfRange(2, 2 + length).toHex()
                } else {
                    null
                }
            } else null
            else -> null
        }
    }

    private class Reader(private val data: ByteArray) {
        private var offset = 0

        fun remaining(): Int = data.size - offset

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(offset < data.size) { "交易数据截断（varint）" }
                val byte = data[offset++].toInt() and 0xff
                result = result or ((byte.toLong() and 0x7f) shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
                require(shift <= 63) { "varint 过长" }
            }
        }

        fun bytes(count: Int): ByteArray {
            require(count >= 0 && offset + count <= data.size) { "交易数据截断" }
            val out = data.copyOfRange(offset, offset + count)
            offset += count
            return out
        }
    }

    private fun decodeHex(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0 && clean.isNotEmpty()) { "交易十六进制长度非法" }
        val out = ByteArray(clean.length / 2)
        for (index in out.indices) {
            val high = Character.digit(clean[index * 2], 16)
            val low = Character.digit(clean[index * 2 + 1], 16)
            require(high >= 0 && low >= 0) { "交易十六进制包含非法字符" }
            out[index] = ((high shl 4) or low).toByte()
        }
        return out
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private const val MAX_ITEMS = 100_000
    private const val MAX_RING = 1_024
    private const val MAX_EXTRA = 1_048_576
    private const val MAX_EXTRA_KEYS = 1_024

    /** 旧版 RingCT（type 1–4）ecdhInfo 每项为 amount + mask 共 64 字节。 */
    private const val ECDH_ENTRY_LEGACY = 64
}
