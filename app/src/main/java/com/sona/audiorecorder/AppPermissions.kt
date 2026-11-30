package com.sona.audiorecorder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Central place for permission checks and the "call detection enabled" preference. */
object AppPermissions {

    private const val PREFS = "sona"
    private const val KEY_CALL_DETECTION = "call_detection_enabled"

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun hasMic(ctx: Context) = granted(ctx, Manifest.permission.RECORD_AUDIO)
    fun hasPhoneState(ctx: Context) = granted(ctx, Manifest.permission.READ_PHONE_STATE)
    fun canDrawOverlay(ctx: Context) = Settings.canDrawOverlays(ctx)
    fun hasNotifications(ctx: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            granted(ctx, Manifest.permission.POST_NOTIFICATIONS)

    /**
     * Human-readable list of what is still missing for the in-call button.
     * Empty list == the overlay may be shown and recording may start.
     */
    fun missingForCallRecording(ctx: Context): List<String> = buildList {
        if (!hasMic(ctx)) add("RECORD_AUDIO (microphone)")
        if (!hasPhoneState(ctx)) add("READ_PHONE_STATE (call detection)")
        if (!canDrawOverlay(ctx)) add("Display over other apps (SYSTEM_ALERT_WINDOW)")
    }

    fun isCallDetectionEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CALL_DETECTION, false)

    fun setCallDetectionEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CALL_DETECTION, enabled).apply()
    }
}
