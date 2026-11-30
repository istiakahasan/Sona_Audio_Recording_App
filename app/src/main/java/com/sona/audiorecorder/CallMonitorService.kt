package com.sona.audiorecorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * ===================================== REALITY CHECK =====================================
 * Android 10+ blocks third-party apps from recording phone call audio via the VOICE_CALL
 * audio source. This app can only record via MIC. The user MUST enable speakerphone for the
 * other party's voice to be captured (it then leaks acoustically into the microphone).
 * Do not pretend full call recording works:
 *   - Without speakerphone you record only the user's own voice.
 *   - Even with speakerphone, some devices/OEMs silence or restrict third-party mic capture
 *     during a call, so the file may contain silence or very quiet audio.
 *   - Quality is that of a room recording, not a line recording.
 * Every call recording is therefore labelled "mic only" (file name + notification) and the UI
 * never claims it contains both sides.
 * =========================================================================================
 *
 * What this service does:
 *  - Runs as a foreground service (type phoneCall) while "call detection" is switched on.
 *  - Listens for call-state changes (TelephonyCallback on API 31+, PhoneStateListener before).
 *  - On OFFHOOK shows [OverlayButton] if ALL required permissions are granted; on IDLE hides it
 *    and stops a recording that was started from the overlay.
 *
 * Notes / caveats:
 *  - OFFHOOK is also reported while an OUTGOING call is still dialling (before it is answered);
 *    the platform gives no "answered" signal to apps without call-log/telecom privileges.
 *  - Android 14+ only allows foregroundServiceType="phoneCall" for apps that hold
 *    MANAGE_OWN_CALLS or are the default dialer. We declare MANAGE_OWN_CALLS in the manifest to
 *    meet that prerequisite; if the OS still refuses, startForeground() fails and we log it and stop.
 *  - Needs READ_PHONE_STATE to receive call state at all.
 */
class CallMonitorService : Service() {

    companion object {
        private const val TAG = "SonaCall"
        private const val CHANNEL_ID = "call_monitor"
        private const val NOTIFICATION_ID = 2

        /** Must be called while the app is visible (e.g. from an Activity). */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CallMonitorService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallMonitorService::class.java))
        }

        /**
         * Best-effort speakerphone check. Android gives non-system apps no guaranteed way to read the
         * dialer's audio route, so a false negative is possible; we treat it as a warning, not a block.
         */
        fun isSpeakerphoneOn(context: Context): Boolean {
            val am = context.getSystemService(AudioManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            ) return true
            @Suppress("DEPRECATION")
            return am.isSpeakerphoneOn
        }
    }

    private var overlay: OverlayButton? = null
    private var telephony: TelephonyManager? = null
    private var callback: Any? = null // TelephonyCallback (API 31+) or PhoneStateListener

    private val recordingListener: () -> Unit = {
        overlay?.setRecording(RecordingState.isRecording)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
            )
        } catch (e: Exception) {
            // SecurityException if the phoneCall prerequisites are not met, or
            // ForegroundServiceStartNotAllowedException if started from the background.
            Log.e(TAG, "Call detection NOT started: foreground service (phoneCall) refused: $e")
            stopSelf()
            return
        }

        if (!AppPermissions.hasPhoneState(this)) {
            Log.w(TAG, "Call detection NOT started: READ_PHONE_STATE is not granted.")
            stopSelf()
            return
        }

        overlay = OverlayButton(this) { onOverlayTapped() }
        RecordingState.addListener(recordingListener)
        registerCallStateCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        unregisterCallStateCallback()
        RecordingState.removeListener(recordingListener)
        overlay?.hide()
        overlay = null
        super.onDestroy()
    }

    // ---- call state -------------------------------------------------------------------------

    private fun registerCallStateCallback() {
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        telephony = tm
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = StateCallback()
                tm.registerTelephonyCallback(ContextCompat.getMainExecutor(this), cb)
                callback = cb
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) = onCallState(state)
                }
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                callback = l
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Call detection NOT started: READ_PHONE_STATE refused: ${e.message}")
            stopSelf()
        }
    }

    private fun unregisterCallStateCallback() {
        val tm = telephony ?: return
        val cb = callback ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            tm.unregisterTelephonyCallback(cb as TelephonyCallback)
        } else {
            @Suppress("DEPRECATION")
            tm.listen(cb as PhoneStateListener, PhoneStateListener.LISTEN_NONE)
        }
        callback = null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private inner class StateCallback : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = onCallState(state)
    }

    private fun onCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> showOverlayIfAllowed()
            TelephonyManager.CALL_STATE_IDLE -> {
                overlay?.hide()
                // A recording that came from the in-call button ends with the call.
                if (RecordingState.mode == RecordingState.Mode.CALL_MIC_ONLY) RecordingService.stop(this)
            }
            else -> Unit // RINGING: not answered yet, nothing to show.
        }
    }

    // ---- overlay ----------------------------------------------------------------------------

    private fun showOverlayIfAllowed() {
        if (DialerRole.isDefault(this)) {
            // Sona's own call screen has a Record button; the floating one would just sit on top of it.
            Log.i(TAG, "Sona is the default phone app: using the in-call screen instead of the overlay.")
            return
        }
        val missing = AppPermissions.missingForCallRecording(this)
        if (missing.isNotEmpty()) {
            Log.w(TAG, "Call answered but overlay NOT shown, missing permission(s): ${missing.joinToString()}")
            return
        }
        overlay?.show()
    }

    private fun onOverlayTapped() {
        // Re-check on every tap: permissions can be revoked while the call is going on.
        val missing = AppPermissions.missingForCallRecording(this)
        if (missing.isNotEmpty()) {
            Log.w(TAG, "Recording NOT started, missing permission(s): ${missing.joinToString()}")
            overlay?.hide()
            return
        }

        if (RecordingState.isRecording) {
            RecordingService.stop(this)
            return
        }

        if (!isSpeakerphoneOn(this)) {
            // Honest warning: we still record (the check is best-effort) but it is only the user's voice.
            Toast.makeText(this, "Enable speakerphone to capture the other person's voice.", Toast.LENGTH_LONG).show()
        }
        RecordingService.start(this, callMicOnly = true)
    }

    // ---- notification -----------------------------------------------------------------------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Call detection", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, SettingsActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Call detection on")
            .setContentText("Shows a record button during calls (microphone only)")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
