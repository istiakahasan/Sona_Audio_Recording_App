package com.sona.audiorecorder

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Small floating mic button drawn over other apps (the call screen) with WindowManager.
 *
 * - 56dp circle, semi-transparent dark fill, white mic icon.
 * - A thin red ring is drawn while recording is active.
 * - Tap = [onTap] (the caller toggles start/stop). Drag = move it out of the way.
 *
 * Requires "Display over other apps" (SYSTEM_ALERT_WINDOW). Callers must check
 * [AppPermissions.canDrawOverlay] first; [show] also guards against a refused addView().
 */
class OverlayButton(private val context: Context, private val onTap: () -> Unit) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private val background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.argb(0xB3, 0x20, 0x20, 0x20)) // semi-transparent dark
    }

    val isShowing: Boolean get() = root != null

    fun show() {
        if (root != null) return
        val size = context.dp(56)
        val metrics = context.resources.displayMetrics

        val lp = WindowManager.LayoutParams(
            size, size,
            // TYPE_APPLICATION_OVERLAY is the only overlay type allowed on Android 8+ (minSdk is 26).
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE: never take input focus, so the dialer keeps its keyboard/back handling.
            // NOT_TOUCH_MODAL: touches outside our 56dp circle go straight through to the dialer.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Right edge, ~30% down: in-call screens keep their controls at the bottom and the
            // caller name at the top centre, so this strip is normally empty.
            x = metrics.widthPixels - size - context.dp(8)
            y = (metrics.heightPixels * 0.30f).toInt()
        }

        val view = FrameLayout(context).apply {
            this.background = this@OverlayButton.background
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_mic)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                FrameLayout.LayoutParams(context.dp(28), context.dp(28), Gravity.CENTER)
            )
            setOnTouchListener(DragOrTapListener(lp))
        }

        try {
            windowManager.addView(view, lp)
            root = view
            setRecording(RecordingState.isRecording)
        } catch (e: Exception) {
            // BadTokenException / SecurityException when the overlay permission was revoked.
            Log.w(TAG, "Could not show overlay button: ${e.message}")
        }
    }

    fun hide() {
        root?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        root = null
    }

    /** Thin red ring while recording, none otherwise. */
    fun setRecording(recording: Boolean) {
        if (recording) {
            background.setStroke(context.dp(2), ContextCompat.getColor(context, R.color.sona_recording))
        } else {
            background.setStroke(0, Color.TRANSPARENT)
        }
        root?.contentDescription = if (recording) "Stop recording" else "Record microphone"
    }

    private inner class DragOrTapListener(private val lp: WindowManager.LayoutParams) :
        View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0
        private var startY = 0
        private var touchX = 0f
        private var touchY = 0f
        private var dragging = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y
                    touchX = e.rawX; touchY = e.rawY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        try { windowManager.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) { v.performClick(); onTap() }
            }
            return true
        }
    }

    companion object { private const val TAG = "SonaCall" }
}
