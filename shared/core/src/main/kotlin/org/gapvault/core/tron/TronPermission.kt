package org.gapvault.core.tron

import org.gapvault.core.chain.Hashes

/**
 * TRON 账户权限常量与操作位图处理。
 *
 * `operations` 为 32 字节位图，字节按小端序排列：合约类型 t 对应第 t/8 字节的第 t%8 位。
 */
object TronPermission {

    const val TYPE_OWNER = 0
    const val TYPE_WITNESS = 1
    const val TYPE_ACTIVE = 2

    /** 每个权限最多密钥数与每账户最多 active 权限数，与 java-tron 一致。 */
    const val MAX_KEYS = 5
    const val MAX_ACTIVES = 8

    /** AccountPermissionUpdateContract 类型编号；active 权限不得包含该位。 */
    const val PERMISSION_UPDATE_CONTRACT_TYPE = 46

    /** 默认 active 权限位图：允许常规操作，排除权限变更。 */
    const val DEFAULT_ACTIVE_OPERATIONS =
        "7fff1fc0033e0000000000000000000000000000000000000000000000000000"

    /** 空位图：无法识别的权限数据按最小权限处理，避免静默扩权。 */
    const val EMPTY_OPERATIONS =
        "0000000000000000000000000000000000000000000000000000000000000000"

    /** 常用合约操作；type 为 java-tron ContractType 编号，顺序与 TronLink 一致。 */
    data class Operation(val type: Int, val label: String)

    val COMMON_OPERATIONS = listOf(
        Operation(1, "TRX 转账"),
        Operation(54, "TRX 质押（2.0）"),
        Operation(55, "TRX 解押（2.0）"),
        Operation(59, "取消解押"),
        Operation(56, "提取已解押 TRX"),
        Operation(57, "代理资源"),
        Operation(58, "回收资源"),
        Operation(11, "TRX 质押（1.0）"),
        Operation(12, "TRX 解押（1.0）"),
        Operation(31, "触发智能合约"),
        Operation(30, "创建智能合约"),
        Operation(33, "更新合约参数"),
        Operation(45, "更新合约能量限制"),
        Operation(48, "清除合约 ABI"),
        Operation(0, "激活账户"),
        Operation(46, "更新账户权限"),
        Operation(10, "修改账户名称"),
        Operation(4, "投票"),
        Operation(13, "领取投票奖励"),
        Operation(16, "创建提议"),
        Operation(17, "赞成提议"),
        Operation(18, "撤销提议"),
        Operation(5, "申请成为超级代表候选人"),
        Operation(8, "更新超级代表信息"),
        Operation(49, "更新超级代表佣金比例"),
        Operation(2, "TRC10 通证转账"),
        Operation(9, "参与 TRC10 发行"),
        Operation(6, "发行 TRC10 通证"),
        Operation(15, "更新 TRC10 通证参数"),
        Operation(14, "提取 TRC10 通证"),
        Operation(44, "执行 Bancor 交易"),
        Operation(41, "创建 Bancor 交易"),
        Operation(42, "Bancor 交易注资"),
        Operation(43, "Bancor 交易撤资")
    )

    /** 空位图表示 owner 权限，拥有全部操作。 */
    fun isAllOperations(operationsHex: String): Boolean = normalize(operationsHex).isEmpty()

    /** 规范化 active 权限位图；非法输入按空位图处理，避免静默扩权。 */
    fun normalizeActiveOperations(operationsHex: String): String {
        val normalized = normalize(operationsHex)
        return if (isValidOperations(normalized)) normalized else EMPTY_OPERATIONS
    }

    fun hasOperation(operationsHex: String, type: Int): Boolean {
        val normalized = normalize(operationsHex)
        if (normalized.isEmpty()) return true
        if (!isValidOperations(normalized)) return false
        val bytes = Hashes.hexToBytes(normalized)
        val index = type / 8
        if (index >= bytes.size) return false
        return (bytes[index].toInt() shr (type % 8)) and 1 != 0
    }

    /** 位图中置位的合约类型数量；空串返回 0，由调用方表示“全部”。 */
    fun allowedOperationCount(operationsHex: String): Int {
        val normalized = normalize(operationsHex)
        if (normalized.isEmpty() || !isValidOperations(normalized)) return 0
        return Hashes.hexToBytes(normalized)
            .sumOf { Integer.bitCount(it.toInt() and 0xFF) }
    }

    /** 32 字节十六进制位图。 */
    fun isValidOperations(operationsHex: String): Boolean {
        val normalized = normalize(operationsHex)
        return normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'a'..'f' }
    }

    /** 设置或清除单个合约类型对应的位，返回完整的 32 字节位图。 */
    fun setOperation(operationsHex: String, type: Int, enabled: Boolean): String {
        if (type !in 0..255) return normalizeActiveOperations(operationsHex)
        val normalized = normalize(operationsHex)
        val base = if (isValidOperations(normalized)) {
            normalized
        } else {
            EMPTY_OPERATIONS
        }
        val bytes = Hashes.hexToBytes(base)
        val index = type / 8
        val mask = 1 shl (type % 8)
        bytes[index] = if (enabled) {
            (bytes[index].toInt() or mask).toByte()
        } else {
            (bytes[index].toInt() and (0xFF xor mask)).toByte()
        }
        return Hashes.bytesToHex(bytes)
    }

    /** 位图中已启用的常用操作名称；未识别的位由调用方按数量提示。 */
    fun operationLabels(operationsHex: String): List<String> {
        if (isAllOperations(operationsHex)) return COMMON_OPERATIONS.map { it.label }
        return COMMON_OPERATIONS.filter { hasOperation(operationsHex, it.type) }
            .map { it.label }
    }

    private fun normalize(value: String): String =
        value.trim().removePrefix("0x").removePrefix("0X").lowercase()
}
