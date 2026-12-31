package org.gapvault.cold.vault

import org.gapvault.cold.auth.AuthGrant
import org.gapvault.cold.auth.SensitiveAction
import org.gapvault.cold.auth.SensitiveAuthProof

/** 专用空白测试设备。通过真实密码验证，仅在 androidTest 使用明确确认的单因素流程。 */
internal fun VaultSession.testGrant(password: CharArray, action: SensitiveAction): AuthGrant {
    val proof = checkNotNull(verifyPassword(password.copyOf()))
    return AuthGrant.issue(SensitiveAuthProof.verified(action, proof, fallbackAcknowledged = true))
}
