package org.gapsigner.core.btc

/** 多签脚本类型。 */
enum class ScriptType {
    /** 原生隔离见证，bc1q/tb1q 地址。 */
    P2WSH,

    /** 嵌套隔离见证，3 开头地址。 */
    P2SH_P2WSH,

    /** 传统 P2SH 多签，3 开头地址。 */
    P2SH
}

/**
 * 单个共同签名方的密钥表达式。
 *
 * @param publicKey 形如 `[73c5da0a/84'/0'/0']xpub...`，不含末尾通配分支。
 * @param secretKey 冷端持有的私钥表达式，形如 `[73c5da0a/84'/0'/0']xprv...`；仅观察端可留空。
 */
data class CosignerKey(
    val publicKey: String,
    val secretKey: String? = null
)

/**
 * 描述符式原生多签。
 *
 * 生成 `wsh(sortedmulti(m, ...))`、`sh(wsh(sortedmulti(m, ...)))` 或 `sh(sortedmulti(m, ...))`，
 * 并附加 BIP-380 校验和。
 */
class MultisigDescriptor(
    val threshold: Int,
    val cosigners: List<CosignerKey>,
    val scriptType: ScriptType = ScriptType.P2WSH
) {

    init {
        require(cosigners.size in 2..15) { "共同签名方数量应在 2 到 15 之间" }
        require(threshold in 1..cosigners.size) { "阈值应在 1 到共同签名方数量之间" }
        cosigners.forEach {
            require(!it.publicKey.contains("#")) { "密钥表达式不应包含校验和" }
            require(it.secretKey?.contains("#") != true) { "私钥表达式不应包含校验和" }
        }
    }

    val hasSecret: Boolean
        get() = cosigners.any { it.secretKey != null }

    /** 收款描述符。 */
    fun receive(useSecrets: Boolean = false): String = build(0, useSecrets)

    /** 找零描述符。 */
    fun change(useSecrets: Boolean = false): String = build(1, useSecrets)

    private fun build(branch: Int, useSecrets: Boolean): String {
        val keys = cosigners.joinToString(",") { cosigner ->
            val key = if (useSecrets) cosigner.secretKey ?: cosigner.publicKey else cosigner.publicKey
            "${normalize(key)}/$branch/*"
        }
        val multi = "sortedmulti($threshold,$keys)"
        val body = when (scriptType) {
            ScriptType.P2WSH -> "wsh($multi)"
            ScriptType.P2SH_P2WSH -> "sh(wsh($multi))"
            ScriptType.P2SH -> "sh($multi)"
        }
        return "$body#${DescriptorChecksum.compute(body)}"
    }

    /** 去除密钥表达式末尾的通配分支，统一由 build 追加。 */
    private fun normalize(expression: String): String {
        var base = expression
        listOf("/0/*", "/1/*", "/*").forEach { suffix ->
            if (base.endsWith(suffix)) base = base.dropLast(suffix.length)
        }
        return base
    }
}
