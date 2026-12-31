package com.kuraft.s700self.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TapCounterTest {
    @Test
    fun triggersOnTenthConsecutiveTap() {
        val counter = TapCounter()
        val results = (1..10).map { counter.tap(it * 300L) }
        assertEquals(listOf(false, false, false, false, false, false, false, false, false, true), results)
    }

    @Test
    fun pauseResetsCount() {
        val counter = TapCounter()
        repeat(9) { counter.tap(it * 300L) }
        assertEquals(false, counter.tap(9 * 300L + 2_000))
    }
}
