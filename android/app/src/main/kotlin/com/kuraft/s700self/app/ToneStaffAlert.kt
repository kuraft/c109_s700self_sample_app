package com.kuraft.s700self.app

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import com.kuraft.s700self.app.ui.customer.StaffAlert

class ToneStaffAlert : StaffAlert {
    private val handler = Handler(Looper.getMainLooper())

    override fun ring() {
        handler.post {
            val tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull()
                ?: return@post
            tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, ALERT_MILLIS)
            handler.postDelayed({ tone.release() }, ALERT_MILLIS + 200L)
        }
    }

    private companion object {
        const val ALERT_MILLIS = 3_000
    }
}
