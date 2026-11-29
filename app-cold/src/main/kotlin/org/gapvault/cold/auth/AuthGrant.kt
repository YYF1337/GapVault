package org.gapvault.cold.auth

import android.os.SystemClock
import java.util.UUID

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
 * 敏感操作授权令牌。
 *
 * 仅由双因素认证界面签发；绑定具体操作、两分钟有效、一次性使用。
 */
class AuthGrant private constructor(
    val action: SensitiveAction,
    private val expiresAt: Long,
    private val nonce: String,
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

        /** 由认证通过后的界面调用；不对外暴露构造器。 */
        internal fun issue(
            action: SensitiveAction,
            clock: () -> Long = { SystemClock.elapsedRealtime() }
        ): AuthGrant {
            val now = clock()
            return AuthGrant(action, now + TTL_MILLIS, UUID.randomUUID().toString(), clock)
        }
    }
}
