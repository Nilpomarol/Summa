package com.gestorfinances.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisChartsTest {
    @Test
    fun aScaleTopsAtARoundAmountAboveTheHighest() {
        assertEquals(100L, niceCeiling(0L))
        assertEquals(250_000L, niceCeiling(215_100L))
        assertEquals(200_000L, niceCeiling(200_000L))
        assertEquals(500_000L, niceCeiling(250_001L))
        assertEquals(1_000_000L, niceCeiling(834_000L))
    }
}
