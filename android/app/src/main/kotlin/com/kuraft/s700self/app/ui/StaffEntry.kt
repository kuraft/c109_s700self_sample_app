package com.kuraft.s700self.app.ui

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

private const val ENTRY_TAPS = 10
private const val MAX_TAP_GAP_MILLIS = 1_000L

fun Modifier.staffEntry(onEnter: () -> Unit): Modifier = composed {
    val counter = remember { TapCounter() }
    clickable(remember { MutableInteractionSource() }, indication = null) {
        if (counter.tap(SystemClock.elapsedRealtime())) onEnter()
    }
}

internal class TapCounter(private val required: Int = ENTRY_TAPS, private val maxGapMillis: Long = MAX_TAP_GAP_MILLIS) {
    private var count = 0
    private var last = Long.MIN_VALUE

    fun tap(now: Long): Boolean {
        count = if (last != Long.MIN_VALUE && now - last <= maxGapMillis) count + 1 else 1
        last = now
        if (count < required) return false
        count = 0
        return true
    }
}
