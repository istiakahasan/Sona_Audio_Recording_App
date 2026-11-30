package com.sona.audiorecorder

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide recording state shared by RecordingService (writer) and the UI / overlay (readers).
 * Listeners are always invoked on the main thread.
 */
object RecordingState {

    enum class Mode {
        NONE,
        MANUAL,

        /** Started from the in-call overlay. MICROPHONE ONLY - never contains the call's uplink/downlink. */
        CALL_MIC_ONLY,
    }

    @Volatile var mode: Mode = Mode.NONE
        private set

    /** [SystemClock.elapsedRealtime] when the current recording started. */
    @Volatile var startedAtElapsed: Long = 0L
        private set

    val isRecording: Boolean get() = mode != Mode.NONE

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun set(newMode: Mode) {
        if (newMode == mode) return
        mode = newMode
        startedAtElapsed = if (newMode == Mode.NONE) 0L else SystemClock.elapsedRealtime()
        main.post { listeners.forEach { it() } }
    }

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
}
