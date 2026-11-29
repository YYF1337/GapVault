package org.gapvault.cold.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 口令状态：替换、比较与擦除行为。可观察性由 mutableStateOf 保证。 */
class PasswordCharsStateTest {

    @Test
    fun `tracks length and text`() {
        val state = PasswordCharsState()
        assertEquals(0, state.length)
        state.update("correct horse")
        assertEquals(13, state.length)
        assertEquals("correct horse", state.text())
    }

    @Test
    fun `matches compares content`() {
        val a = PasswordCharsState()
        val b = PasswordCharsState()
        a.update("abc12345")
        b.update("abc12345")
        assertTrue(a.matches(b))
        b.update("abc12346")
        assertFalse(a.matches(b))
    }

    @Test
    fun `wipe clears everything`() {
        val state = PasswordCharsState()
        state.update("secret")
        state.wipe()
        assertEquals(0, state.length)
        assertEquals("", state.text())
    }
}
