package org.gapvault.core.dapp

/** dApp 连接来源协议。 */
enum class DappProtocol(val displayName: String, val family: String) {
    WALLETCONNECT("WalletConnect", "EVM 多链"),
    TON_CONNECT("TON Connect", "TON"),
    TRONLINK("TronLink", "TRON"),
    KEEPER("Keeper", "Waves"),
    GENERIC("通用 JSON", "多链")
}

/** 交易识别状态；未知交易仍需展示原始数据并显式确认。 */
enum class DappRecognition {
    KNOWN,
    UNKNOWN
}

/** 规范化后的请求类型。 */
enum class DappMethod(val displayName: String) {
    SEND_TRANSACTION("发送交易"),
    SIGN_TRANSACTION("签名交易"),
    PERSONAL_SIGN("消息签名"),
    SIGN_TYPED_DATA("结构化签名"),
    CONNECT("连接请求"),
    UNKNOWN("未知方法")
}

/**
 * 签名风险项。
 *
 * [blocking] 为真时禁止签名，避免盲签。
 */
enum class DappRisk(val label: String, val detail: String, val blocking: Boolean = false) {
    UNKNOWN_METHOD("未知方法", "无法识别的方法，禁止签名", true),
    UNDECODED_CALL("未知交易", "程序无法可靠识别操作，需核对原始数据后确认", false),
    BLIND_SIGNING("盲签", "无法展示完整签名内容", true),
    MALFORMED_PAYLOAD("数据异常", "字段缺失或格式非法", true),
    TESTNET("测试网", "请求不是主网", true),
    UNLIMITED_APPROVAL("无限授权", "授权方可转走该代币全部余额"),
    APPROVAL_FOR_ALL("全部授权", "操作方可管理全部 NFT"),
    CONTRACT_CREATION("创建合约", "接收方为空，将部署新合约"),
    HIGH_VALUE("大额", "金额超过常见小额阈值"),
    PAYLOAD_PRESENT("附带数据", "交易带有未解码的附加 payload"),
    PERMISSION_CHANGE("权限变更", "将改写账户签名权限，核对新权限后谨慎签名")
}

data class DappField(
    val label: String,
    val value: String,
    val mono: Boolean = false
)

/** 一条待签名的 dApp 请求；[raw] 保留原始载荷用于转发冷端。 */
data class DappRequest(
    val protocol: DappProtocol,
    val method: DappMethod,
    val rawMethod: String,
    val chainName: String,
    val chainId: String?,
    val origin: String?,
    val from: String?,
    val to: String?,
    val amount: String?,
    val fields: List<DappField>,
    val risks: List<DappRisk>,
    val signable: Boolean,
    val raw: String,
    val recognition: DappRecognition = DappRecognition.KNOWN,
    /** 实际待签名的链上原始数据；未知交易警告页直接展示，不做改写。 */
    val rawData: String? = null
) {
    val blockingRisks: List<DappRisk>
        get() = risks.filter { it.blocking }

    val canSign: Boolean
        get() = signable && blockingRisks.isEmpty()

    val requiresAcknowledgment: Boolean
        get() = risks.any { !it.blocking }

    /** 列表标题：协议 + 请求类型。 */
    val title: String
        get() = "${protocol.displayName} · ${method.displayName}"
}

/** 无法完整解码的请求直接拒绝，不做降级展示。 */
class DappDecodeException(message: String) : IllegalArgumentException(message)
