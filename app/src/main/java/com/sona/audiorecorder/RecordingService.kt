package com.sona.audiorecorder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.IOException
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground service that owns the recording. Running as a foreground service (type microphone)
 * with a visible notification is what stops Android from killing us when the app is backgrounded.
 */
class RecordingService : Service() {

    companion object {
        const val ACTION_START = "com.sona.audiorecorder.START"
        const val ACTION_STOP = "com.sona.audiorecorder.STOP"
        private const val CHANNEL_ID = "recording"
        private const val EXTRA_CALL_MIC_ONLY = "call_mic_only"
        private const val NOTIFICATION_ID = 1

        /**
         * @param callMicOnly true when started from the in-call overlay. The audio source is still
         * MIC (Android 10+ blocks VOICE_CALL for third-party apps), so such files are labelled
         * "mic only" and must never be described as containing both sides of the call.
         */
        fun start(context: Context, callMicOnly: Boolean = false) {
            // startForegroundService: we must call startForeground() within ~5s of this.
            ContextCompat.startForegroundService(
                context,
                Intent(context, RecordingService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_CALL_MIC_ONLY, callMicOnly)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }

    private var recorder: WavRecorder? = null
    private var pendingUri: Uri? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecording()
                return START_NOT_STICKY
            }
            else -> startRecording(intent?.getBooleanExtra(EXTRA_CALL_MIC_ONLY, false) == true)
        }
        // START_STICKY: ask the system to recreate the service if it is ever killed.
        return START_STICKY
    }

    private fun startRecording(callMicOnly: Boolean) {
        if (recorder?.isRecording == true) return

        // Android 14+ throws SecurityException if the microphone type is used without
        // RECORD_AUDIO already granted, so verify first and bail out cleanly.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }

        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(callMicOnly),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )

        // "call_mic_only_" makes it obvious in a file manager that this is NOT a two-sided call recording.
        val prefix = if (callMicOnly) "call_mic_only_" else "rec_"
        val name = prefix + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".wav"
        try {
            recorder = WavRecorder(openOutput(name)).also { it.start() }
            RecordingState.set(
                if (callMicOnly) RecordingState.Mode.CALL_MIC_ONLY else RecordingState.Mode.MANUAL
            )
        } catch (e: Exception) {
            e.printStackTrace()
            stopRecording()
        }
    }

    /**
     * Android 10+: insert into MediaStore under Music/RecordingApp (no storage permission needed).
     * Android 8-9 has no scoped storage, so fall back to the app's own Music folder.
     */
    private fun openOutput(name: String): ParcelFileDescriptor {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/RecordingApp")
                // Hidden from other apps until the WAV header is finalized.
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore insert failed")
            pendingUri = uri
            return contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IOException("Cannot open MediaStore file")
        }
        val dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
        return ParcelFileDescriptor.open(
            File(dir, name),
            ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE
        )
    }

    private fun stopRecording() {
        recorder?.stop() // Joins the writer thread, so the header is final after this line.
        recorder = null
        pendingUri?.let { uri ->
            // Publish the finished file so it shows up in file managers and music apps.
            contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }, null, null)
            pendingUri = null
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        RecordingState.set(RecordingState.Mode.NONE) // After the file is published, so UIs can list it.
        stopSelf()
    }

    override fun onDestroy() {
        recorder?.stop() // Make sure the WAV header is finalized even on unexpected teardown.
        recorder = null
        RecordingState.set(RecordingState.Mode.NONE)
        super.onDestroy()
    }

    private fun createChannel() {
        // minSdk 26 => channels always exist; required for notifications.
        val channel = NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(callMicOnly: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Recording audio")
            .setContentText(
                if (callMicOnly) "Microphone only - other side is captured only via speakerphone"
                else "Tap to open, or stop below"
            )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
