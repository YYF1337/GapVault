package org.gapvault.cold.auth

import android.os.SystemClock

/** 需要双因素授权的敏感操作。 */
enum class SensitiveAction {
    EXPORT_SEED,
    EXPORT_PRIVATE_KEY,
    DELETE_SEED,
    DELETE_WALLET,
    DELETE_PRIVATE_KEY,
    DELETE_ADDRESS,
    WIPE_VAULT
}

/**
 * 自定义密码校验通过的短期凭证。
 *
 * 构造器私有，仅由 VaultSession 在口令校验成功后签发；
 * 敏感操作授权必须携带该凭证，防止界面直接伪造授权。
 */
class PasswordProof private constructor(private val issuedAt: Long) {

    private var consumed = false

    fun isFresh(now: Long = SystemClock.elapsedRealtime()): Boolean =
        !consumed && now - issuedAt in 0..TTL_MILLIS

    fun consume(now: Long = SystemClock.elapsedRealtime()) {
        require(isFresh(now)) { "密码验证结果已过期" }
        consumed = true
    }

    companion object {
        private const val TTL_MILLIS = 30_000L

        internal fun verified(
            clock: () -> Long = { SystemClock.elapsedRealtime() }
        ): PasswordProof = PasswordProof(clock())
    }
}

/**
 * 敏感操作认证结果。
 *
 * 密码凭证必填；第二因素为生物识别凭证，或在无第二因素设备上的显式风险确认。
 */
class SensitiveAuthProof private constructor(
    val action: SensitiveAction,
    val secondFactor: SecondFactor,
    private val issuedAt: Long
) {

    enum class SecondFactor {
        BIOMETRIC,
        PASSWORD_ONLY_FALLBACK
    }

    private var consumed = false

    fun isFresh(now: Long): Boolean =
        !consumed && now - issuedAt in 0..TTL_MILLIS

    internal fun consume(now: Long) {
        require(isFresh(now)) { "敏感操作认证已过期" }
        consumed = true
    }

    companion object {
        private const val TTL_MILLIS = 30_000L

        internal fun verified(
            action: SensitiveAction,
            password: PasswordProof,
            biometric: BiometricProof? = null,
            fallbackAcknowledged: Boolean = false,
            clock: () -> Long = { SystemClock.elapsedRealtime() }
        ): SensitiveAuthProof {
            require(biometric != null || fallbackAcknowledged) {
                "敏感操作需要第二因素或显式风险确认"
            }
            val now = clock()
            require(password.isFresh(now)) { "密码验证结果已过期" }
            biometric?.let { require(it.isFresh(now)) { "生物识别认证已过期" } }
            password.consume(now)
            biometric?.consume(now)
            return SensitiveAuthProof(
                action = action,
                secondFactor = if (biometric != null) {
                    SecondFactor.BIOMETRIC
                } else {
                    SecondFactor.PASSWORD_ONLY_FALLBACK
                },
                issuedAt = now
            )
        }
    }
}

/**
 * 敏感操作授权令牌。
 *
 * 由 [SensitiveAuthProof] 签发；绑定具体操作、两分钟有效、一次性使用。
 */
class AuthGrant private constructor(
    val action: SensitiveAction,
    private val expiresAt: Long,
    private val clock: () -> Long
) {
    private var consumed = false

    fun isValidFor(expected: SensitiveAction): Boolean =
        !consumed && action == expected && clock() <= expiresAt

    fun consume(expected: SensitiveAction) {
        require(isValidFor(expected)) { "敏感操作授权无效或已过期" }
        consumed = true
    }

    companion object {
        private const val TTL_MILLIS = 120_000L

        /** 仅接受通过密码与第二因素检查的认证结果。 */
        internal fun issue(
            proof: SensitiveAuthProof,
            clock: () -> Long = { SystemClock.elapsedRealtime() }
        ): AuthGrant {
            val now = clock()
            require(proof.isFresh(now)) { "敏感操作认证已过期" }
            proof.consume(now)
            return AuthGrant(proof.action, now + TTL_MILLIS, clock)
        }
    }
}
