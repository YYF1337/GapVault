package org.gapvault.core.monero

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.gapvault.core.util.Base64Codec

/** 未签名交易集中的单个收款输出。 */
data class MoneroTransferDestination(
    val address: String,
    val amount: Long,
    val change: Boolean
)

/** 冷端核对所需的单笔交易摘要。 */
data class MoneroTransferReview(
    val inputs: Int,
    val ringSize: Int,
    val fee: Long,
    val unlockTime: Long,
    val ringct: Boolean,
    val destinations: List<MoneroTransferDestination>
) {
    val paymentTotal: Long
        get() = destinations.filterNot { it.change }.sumOf { it.amount }

    val changeTotal: Long
        get() = destinations.filter { it.change }.sumOf { it.amount }
}

/** 未签名交易集摘要；可能包含多笔交易。 */
data class MoneroUnsignedReview(val txs: List<MoneroTransferReview>) {
    val totalFee: Long
        get() = txs.sumOf { it.fee }

    val paymentTotal: Long
        get() = txs.sumOf { it.paymentTotal }
}

/** 冷端签名结果：交易 ID、可直接广播的原始交易与手续费。 */
data class MoneroSignedResult(
    val txids: List<String>,
    val raw: List<String>,
    val fees: List<Long>
)

/**
 * wallet2 未签名交易集的离线签名器。
 *
 * 完整私钥只在原生层驻留；[close] 会删除临时钱包文件。
 */
class MoneroSigner internal constructor(private var handle: Long) : AutoCloseable {

    fun address(): String = MoneroNative.nativeAddress(handle)

    fun review(unsignedSet: ByteArray): MoneroUnsignedReview =
        MoneroJson.parseReview(MoneroNative.nativeDescribeUnsigned(handle, unsignedSet))

    fun sign(unsignedSet: ByteArray): MoneroSignedResult =
        MoneroJson.parseSigned(MoneroNative.nativeSignUnsigned(handle, unsignedSet))

    @Synchronized
    override fun close() {
        val current = handle
        if (current != 0L) {
            handle = 0
            MoneroNative.nativeClose(current)
        }
    }

    companion object {

        /** 由保险库中的 Monero spend key 创建离线钱包；[workDir] 必须是应用私有目录。 */
        fun fromSpendKey(
            network: MoneroNetwork,
            spendKey: ByteArray,
            password: ByteArray,
            workDir: String
        ): MoneroSigner {
            requireNative()
            require(spendKey.size == 32) { "Monero spend key 必须为 32 字节" }
            val handle = MoneroNative.nativeCreateFromSpendKey(
                MoneroNative.networkId(network), spendKey, password, workDir
            )
            check(handle != 0L) { "Monero 钱包创建失败" }
            return MoneroSigner(handle)
        }
    }
}

/**
 * 观察端 wallet2 观察钱包。
 *
 * 只持有地址与 view key；同步与构造交易需要可达的 monerod。
 */
class MoneroWatchWallet internal constructor(private var handle: Long) : AutoCloseable {

    fun setDaemon(url: String, trusted: Boolean): Boolean =
        MoneroNative.nativeSetDaemon(handle, url, trusted)

    /** 阻塞同步；调用方须放在后台线程。返回已扫描高度。 */
    fun sync(): Long = MoneroNative.nativeSync(handle)

    fun height(): Long = MoneroNative.nativeHeight(handle)

    /** 构造未签名交易集；金额单位为 piconero。 */
    fun createTransfer(
        destinations: List<Pair<String, Long>>,
        mixin: Int = 15,
        priority: Int = 0
    ): ByteArray {
        require(destinations.isNotEmpty()) { "至少需要一个收款地址" }
        destinations.forEach { (address, amount) ->
            require(MoneroAddress.isValid(address)) { "Monero 收款地址无效" }
            require(MoneroAddress.decode(address)?.type != MoneroAddressType.INTEGRATED) {
                "暂不支持 Monero 集成地址"
            }
            require(amount > 0) { "Monero 转账金额必须大于 0" }
        }
        val text = destinations.joinToString("\n") { (address, amount) -> "$address|$amount" }
        return MoneroNative.nativeCreateTransfer(handle, text, mixin, priority)
    }

    @Synchronized
    override fun close() {
        val current = handle
        if (current != 0L) {
            handle = 0
            MoneroNative.nativeClose(current)
        }
    }

    companion object {

        fun watchOnly(
            network: MoneroNetwork,
            address: String,
            viewKeyHex: String,
            password: ByteArray,
            workDir: String,
            restoreHeight: Long
        ): MoneroWatchWallet {
            requireNative()
            require(MoneroAddress.isValid(address, network)) { "Monero 地址或网络无效" }
            require(viewKeyHex.length == 64 && viewKeyHex.all { it.isHexDigit() }) {
                "Monero view key 必须为 64 位十六进制"
            }
            val handle = MoneroNative.nativeCreateWatchOnly(
                MoneroNative.networkId(network), address, viewKeyHex, password, workDir, restoreHeight
            )
            check(handle != 0L) { "Monero 观察钱包创建失败" }
            return MoneroWatchWallet(handle)
        }
    }
}

/** 冷端与观察端之间的 Monero 二维码文本协议。 */
object MoneroQr {

    const val UNSIGNED_PREFIX: String = "GVM1:"
    const val SIGNED_PREFIX: String = "GVM2:"

    fun encodeUnsigned(
        address: String,
        txSet: ByteArray,
        network: MoneroNetwork = MoneroNetwork.MAINNET
    ): String {
        require(MoneroAddress.isValid(address, network)) { "Monero 地址或网络无效" }
        return UNSIGNED_PREFIX + address + ":" + Base64Codec.encode(txSet)
    }

    fun decodeUnsigned(
        text: String,
        network: MoneroNetwork = MoneroNetwork.MAINNET
    ): Pair<String, ByteArray>? {
        if (!text.startsWith(UNSIGNED_PREFIX)) return null
        val rest = text.removePrefix(UNSIGNED_PREFIX)
        val separator = rest.indexOf(':')
        if (separator <= 0) return null
        val address = rest.substring(0, separator)
        if (!MoneroAddress.isValid(address, network)) return null
        val payload = runCatching { Base64Codec.decode(rest.substring(separator + 1)) }.getOrNull()
            ?: return null
        val magic = "Monero unsigned tx set".toByteArray(Charsets.US_ASCII)
        if (payload.size < magic.size || magic.indices.any { payload[it] != magic[it] }) return null
        return address to payload
    }

    fun encodeSigned(result: MoneroSignedResult): String {
        val root = JsonObject().apply {
            add("txids", JsonArray().apply { result.txids.forEach { add(it) } })
            add("raw", JsonArray().apply { result.raw.forEach { add(it) } })
            add("fees", JsonArray().apply { result.fees.forEach { add(it) } })
        }
        return SIGNED_PREFIX + Gson().toJson(root)
    }

    fun decodeSigned(text: String): MoneroSignedResult? {
        if (!text.startsWith(SIGNED_PREFIX)) return null
        return runCatching { MoneroJson.parseSigned(text.removePrefix(SIGNED_PREFIX)) }.getOrNull()
    }
}

/** wallet2 JNI 返回的 JSON 解析与校验。 */
object MoneroJson {

    fun parseReview(json: String): MoneroUnsignedReview {
        val root = JsonParser.parseString(json).asJsonObject
        val txs = root.getAsJsonArray("txs") ?: throw IllegalArgumentException("缺少交易列表")
        require(txs.size() > 0) { "未签名交易集为空" }
        return MoneroUnsignedReview(txs.map { parseTx(it.asJsonObject) })
    }

    fun parseSigned(json: String): MoneroSignedResult {
        val root = JsonParser.parseString(json).asJsonObject
        val txids = root.stringList("txids")
        val raw = root.stringList("raw")
        val fees = root.getAsJsonArray("fees")?.map { it.asLong } ?: emptyList()
        require(txids.isNotEmpty()) { "签名结果为空" }
        require(txids.size == raw.size && txids.size == fees.size) { "签名结果字段数量不一致" }
        txids.forEach { require(it.isHex(64)) { "交易 ID 格式非法" } }
        raw.forEach { require(it.isHexEven()) { "原始交易格式非法" } }
        fees.forEach { require(it >= 0) { "手续费不能为负数" } }
        return MoneroSignedResult(txids, raw, fees)
    }

    private fun parseTx(tx: JsonObject): MoneroTransferReview {
        val inputs = tx.int("inputs")
        val ringSize = tx.int("ringSize")
        val fee = tx.long("fee")
        val unlockTime = tx.long("unlockTime")
        val ringct = tx.get("ringct")?.asBoolean ?: false
        require(inputs > 0) { "交易没有输入" }
        require(ringSize > 0) { "环大小非法" }
        require(fee >= 0) { "手续费不能为负数" }
        require(unlockTime >= 0) { "解锁高度非法" }
        val destinations = tx.getAsJsonArray("destinations")
            ?: throw IllegalArgumentException("缺少收款输出")
        require(destinations.size() > 0) { "交易没有输出" }
        val parsed = destinations.map { element ->
            val destination = element.asJsonObject
            val address = destination.get("address")?.asString
                ?: throw IllegalArgumentException("缺少收款地址")
            val amount = destination.long("amount")
            val change = destination.get("change")?.asBoolean ?: false
            require(MoneroAddress.isValid(address)) { "收款地址无效" }
            require(amount >= 0) { "收款金额不能为负数" }
            MoneroTransferDestination(address, amount, change)
        }
        val total = parsed.sumOf { it.amount }
        require(total >= 0) { "输出总额溢出" }
        return MoneroTransferReview(inputs, ringSize, fee, unlockTime, ringct, parsed)
    }

    private fun JsonObject.int(name: String): Int =
        get(name)?.asInt ?: throw IllegalArgumentException("缺少字段 $name")

    private fun JsonObject.long(name: String): Long =
        get(name)?.asLong ?: throw IllegalArgumentException("缺少字段 $name")

    private fun JsonObject.stringList(name: String): List<String> =
        getAsJsonArray(name)?.map { it.asString } ?: emptyList()

    private fun String.isHex(length: Int): Boolean =
        this.length == length && all { it.isHexDigit() }

    private fun String.isHexEven(): Boolean =
        isNotEmpty() && length % 2 == 0 && all { it.isHexDigit() }
}

private fun Char.isHexDigit(): Boolean =
    this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

private fun requireNative() {
    check(MoneroNative.isAvailable()) { "当前 APK 未包含 Monero 原生库" }
}
