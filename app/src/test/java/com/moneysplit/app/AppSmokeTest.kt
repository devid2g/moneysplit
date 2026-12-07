package com.moneysplit.app

import com.moneysplit.core.Settlement
import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifica che :app veda :core; i test di dominio veri stanno in core/src/test. */
class AppSmokeTest {
    @Test
    fun `app module links core`() {
        assertEquals(2, Settlement.splitEqualCents(1000L, listOf("a", "b")).size)
    }
}
