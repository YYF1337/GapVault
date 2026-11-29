package org.gapvault.cold.auth

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuthGrantTest {

    @Test
    fun grantBindsActionAndExpires() {
        var now = 1_000L
        val grant = AuthGrant.issue(SensitiveAction.DELETE_SEED) { now }
        assertTrue(grant.isValidFor(SensitiveAction.DELETE_SEED))
        assertFalse(grant.isValidFor(SensitiveAction.WIPE_VAULT))
        now += 120_001L
        assertFalse(grant.isValidFor(SensitiveAction.DELETE_SEED))
    }

    @Test
    fun grantIsSingleUse() {
        val grant = AuthGrant.issue(SensitiveAction.EXPORT_SEED) { 0L }
        grant.consume(SensitiveAction.EXPORT_SEED)
        assertFalse(grant.isValidFor(SensitiveAction.EXPORT_SEED))
        assertFailsWith<IllegalArgumentException> {
            grant.consume(SensitiveAction.EXPORT_SEED)
        }
    }
}
