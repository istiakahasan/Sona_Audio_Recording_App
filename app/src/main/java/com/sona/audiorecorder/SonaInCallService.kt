package com.sona.audiorecorder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Bound by the system while a call exists, but ONLY if Sona is the default phone app (dialer role).
 * Sona then owns the call screen ([InCallActivity]) and the audio route (speaker / mute).
 *
 * LIMIT (same as the rest of the app): being the default dialer does NOT unlock call-audio capture.
 * The VOICE_CALL / CAPTURE_AUDIO_OUTPUT sources need a privileged, system-signed app. Recording here is
 * still the MICROPHONE, so the other person is only captured via speakerphone.
 */
class SonaInCallService : InCallService() {

    companion object {
        private const val TAG = "SonaCall"
        private const val CHANNEL_ID = "incoming_call"
        private const val NOTIFICATION_ID = 3
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = CallManager.changed()
        override fun onDetailsChanged(call: Call, details: Call.Details) = CallManager.changed()
    }

    override fun onCreate() {
        super.onCreate()
        CallManager.service = this
    }

    override fun onDestroy() {
        if (CallManager.service === this) CallManager.service = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onCallAdded(call: Call) {
        call.registerCallback(callback)
        CallManager.add(call)
        if (call.state == Call.STATE_RINGING) showIncomingNotification() else openCallScreen()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        CallManager.remove(call)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        // A recording started from the call screen ends with the call.
        if (CallManager.calls.isEmpty() && RecordingState.mode == RecordingState.Mode.CALL_MIC_ONLY) {
            RecordingService.stop(this)
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) = CallManager.changed()

    private fun callScreenIntent() =
        Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun openCallScreen() {
        try {
            startActivity(callScreenIntent())
        } catch (e: Exception) {
            Log.w(TAG, "Could not open the call screen directly: $e")
        }
    }

    /** Incoming calls use a full-screen-intent notification, the supported way to take over the screen. */
    private fun showIncomingNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Incoming calls", NotificationManager.IMPORTANCE_HIGH)
        )
        val pi = PendingIntent.getActivity(
            this, 3, callScreenIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val who = CallManager.primary()?.details?.handle?.schemeSpecificPart ?: "Unknown number"
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle("Incoming call")
                .setContentText(who)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .build()
        )
        openCallScreen() // Also try directly; harmless if the system blocks it.
    }
}
