package org.gapvault.cold.auth

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuthGrantTest {

    @Test
    fun grantBindsActionAndExpires() {
        var now = 1_000L
        val grant = issueGrant(SensitiveAction.DELETE_SEED) { now }
        assertTrue(grant.isValidFor(SensitiveAction.DELETE_SEED))
        assertFalse(grant.isValidFor(SensitiveAction.WIPE_VAULT))
        now += 120_001L
        assertFalse(grant.isValidFor(SensitiveAction.DELETE_SEED))
    }

    @Test
    fun grantIsSingleUse() {
        val grant = issueGrant(SensitiveAction.EXPORT_SEED) { 0L }
        grant.consume(SensitiveAction.EXPORT_SEED)
        assertFalse(grant.isValidFor(SensitiveAction.EXPORT_SEED))
        assertFailsWith<IllegalArgumentException> {
            grant.consume(SensitiveAction.EXPORT_SEED)
        }
    }

    @Test
    fun expiredProofIsRejected() {
        var now = 1_000L
        val password = PasswordProof.verified { now }
        val proof = SensitiveAuthProof.verified(
            action = SensitiveAction.EXPORT_SEED,
            password = password,
            fallbackAcknowledged = true,
            clock = { now }
        )
        now += 31_000L
        assertFailsWith<IllegalArgumentException> {
            AuthGrant.issue(proof) { now }
        }
    }

    @Test
    fun proofIsSingleUse() {
        var now = 1_000L
        val proof = SensitiveAuthProof.verified(
            action = SensitiveAction.DELETE_WALLET,
            password = PasswordProof.verified { now },
            fallbackAcknowledged = true,
            clock = { now }
        )
        AuthGrant.issue(proof) { now }
        assertFailsWith<IllegalArgumentException> {
            AuthGrant.issue(proof) { now }
        }
    }

    private fun issueGrant(action: SensitiveAction, clock: () -> Long): AuthGrant {
        val proof = SensitiveAuthProof.verified(
            action = action,
            password = PasswordProof.verified(clock),
            fallbackAcknowledged = true,
            clock = clock
        )
        return AuthGrant.issue(proof, clock)
    }
}
