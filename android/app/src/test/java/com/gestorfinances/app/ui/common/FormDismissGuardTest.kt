package com.gestorfinances.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormDismissGuardTest {
    @Test
    fun swipeAndCancelAskBeforeDiscardingEdits() {
        var changed = true
        var prompts = 0
        var discards = 0
        val guard = FormDismissGuard({ changed }, { prompts++ }, { discards++ })

        assertFalse(guard.confirmDismiss())
        guard.requestDismiss()
        assertEquals(2, prompts)
        assertEquals(0, discards)

        changed = false
        assertTrue(guard.confirmDismiss())
        assertEquals(0, discards)
        guard.requestDismiss()
        assertEquals(1, discards)
        assertEquals(2, prompts)
    }
}
