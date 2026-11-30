package com.sona.audiorecorder

import android.telecom.Call
import android.telecom.CallAudioState

/**
 * Holds the live telecom calls handed to us by [SonaInCallService] (only happens while Sona is the
 * default phone app). The in-call screen reads from here. All access is on the main thread.
 */
object CallManager {

    /** The bound InCallService, used for mute / audio route. Null when no call is active. */
    var service: SonaInCallService? = null

    private val _calls = mutableListOf<Call>()
    val calls: List<Call> get() = _calls

    private val listeners = mutableListOf<() -> Unit>()

    /** The call the UI shows: a ringing one first, otherwise the oldest. */
    @Suppress("DEPRECATION") // Call.state: Call.Details.getState() needs API 31, we support 26+.
    fun primary(): Call? = _calls.firstOrNull { it.state == Call.STATE_RINGING } ?: _calls.firstOrNull()

    fun add(call: Call) { _calls += call; changed() }
    fun remove(call: Call) { _calls -= call; changed() }

    @Suppress("DEPRECATION") // callAudioState is replaced by CallEndpoint on API 34, still works.
    val isSpeakerOn: Boolean
        get() = service?.callAudioState?.route == CallAudioState.ROUTE_SPEAKER

    @Suppress("DEPRECATION")
    val isMuted: Boolean
        get() = service?.callAudioState?.isMuted == true

    @Suppress("DEPRECATION")
    fun setSpeaker(on: Boolean) {
        service?.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE)
    }

    fun setMuted(muted: Boolean) { service?.setMuted(muted) }

    fun addListener(l: () -> Unit) { if (l !in listeners) listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    fun changed() { listeners.toList().forEach { it() } }
}
