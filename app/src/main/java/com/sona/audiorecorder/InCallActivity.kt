package com.sona.audiorecorder

import android.Manifest
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.telecom.Call
import android.telecom.VideoProfile
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.R as M

/**
 * Call screen shown when Sona is the default phone app: caller, status/duration, answer / decline /
 * end, mute, speaker, and Record.
 *
 * Record is MICROPHONE ONLY. Because the other person is only audible to the mic through the
 * speaker, tapping Record switches the call to speakerphone (and tells the user). The UI never
 * claims the file contains both sides of the call.
 */
class InCallActivity : AppCompatActivity() {

    private lateinit var who: TextView
    private lateinit var statusText: TextView
    private lateinit var recordNote: TextView
    private lateinit var answerBtn: MaterialButton
    private lateinit var declineBtn: MaterialButton
    private lateinit var endBtn: MaterialButton
    private lateinit var muteBtn: MaterialButton
    private lateinit var speakerBtn: MaterialButton
    private lateinit var recordBtn: MaterialButton
    private lateinit var controls: View

    private val ui = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { render() }
    private val ticker = object : Runnable {
        override fun run() { render(); ui.postDelayed(this, 1000) }
    }

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCallRecording()
            else Toast.makeText(this, "Microphone permission is required to record.", Toast.LENGTH_SHORT).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true) // Incoming call must be visible over the lock screen.
            setTurnScreenOn(true)
        }
        setContentView(buildContent())
    }

    override fun onStart() {
        super.onStart()
        CallManager.addListener(listener)
        RecordingState.addListener(listener)
        ui.post(ticker)
    }

    override fun onStop() {
        CallManager.removeListener(listener)
        RecordingState.removeListener(listener)
        ui.removeCallbacks(ticker)
        super.onStop()
    }

    private fun buildContent(): View {
        val onSurface = themeColor(M.attr.colorOnSurface)
        val onSurfaceVariant = themeColor(M.attr.colorOnSurfaceVariant)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(themeColor(M.attr.colorSurface))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left + dp(24), b.top + dp(48), b.right + dp(24), b.bottom + dp(24))
            insets
        }

        who = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(onSurface)
        }
        statusText = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(onSurfaceVariant)
        }
        recordNote = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(getColor(R.color.sona_recording))
        }
        root.addView(who, wrap(top = 0))
        root.addView(statusText, wrap(top = 8))
        root.addView(recordNote, wrap(top = 16))

        // Spacer pushes controls to the bottom.
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        muteBtn = toggle("Mute") { CallManager.setMuted(!CallManager.isMuted) }
        speakerBtn = toggle("Speaker") { CallManager.setSpeaker(!CallManager.isSpeakerOn) }
        recordBtn = toggle("Record (mic only)") { onRecordClicked() }
        val toggles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            listOf(muteBtn, speakerBtn, recordBtn).forEach {
                addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(4); marginEnd = dp(4) })
            }
        }
        controls = toggles
        root.addView(toggles, LinearLayout.LayoutParams(-1, -2))

        answerBtn = action("Answer", R.color.sona_answer) { primary()?.answer(VideoProfile.STATE_AUDIO_ONLY) }
        declineBtn = action("Decline", R.color.sona_recording) { primary()?.reject(false, null) }
        endBtn = action("End call", R.color.sona_recording) { primary()?.disconnect() }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            listOf(declineBtn, answerBtn, endBtn).forEach {
                addView(it, LinearLayout.LayoutParams(0, dp(56), 1f)
                    .apply { marginStart = dp(4); marginEnd = dp(4) })
            }
        }
        root.addView(actions, wrap(top = 16, match = true))

        root.addView(
            TextView(this).apply {
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(onSurfaceVariant)
                text = "Recording uses the microphone only. The other person is captured only through the speaker; " +
                    "Android does not let apps record the call line itself."
            },
            wrap(top = 16, match = true)
        )
        return root
    }

    @Suppress("DEPRECATION") // Call.state: Call.Details.getState() needs API 31.
    private fun render() {
        val call = primary()
        if (call == null) { finish(); return }

        val state = call.state
        val ringing = state == Call.STATE_RINGING
        val number = call.details.handle?.schemeSpecificPart
        who.text = call.details.callerDisplayName?.takeIf { it.isNotBlank() } ?: number ?: "Unknown number"

        statusText.text = when (state) {
            Call.STATE_RINGING -> "Incoming call"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling..."
            Call.STATE_ACTIVE -> {
                val start = call.details.connectTimeMillis
                if (start > 0) formatElapsed(System.currentTimeMillis() - start) else "Connected"
            }
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Call ended"
            else -> ""
        }

        answerBtn.visibility = if (ringing) View.VISIBLE else View.GONE
        declineBtn.visibility = if (ringing) View.VISIBLE else View.GONE
        endBtn.visibility = if (ringing) View.GONE else View.VISIBLE
        controls.visibility = if (ringing) View.GONE else View.VISIBLE

        muteBtn.text = if (CallManager.isMuted) "Unmute" else "Mute"
        speakerBtn.text = if (CallManager.isSpeakerOn) "Speaker: on" else "Speaker: off"

        val recording = RecordingState.mode == RecordingState.Mode.CALL_MIC_ONLY
        recordBtn.text = if (recording) "Stop recording" else "Record (mic only)"
        recordBtn.backgroundTintList =
            if (recording) ColorStateList.valueOf(getColor(R.color.sona_recording)) else null
        recordBtn.setTextColor(if (recording) getColor(R.color.white_text) else themeColor(M.attr.colorPrimary))
        recordNote.text = if (recording) {
            "Recording " + formatElapsed(android.os.SystemClock.elapsedRealtime() - RecordingState.startedAtElapsed) +
                " - microphone only"
        } else ""
    }

    private fun onRecordClicked() {
        if (RecordingState.isRecording) {
            RecordingService.stop(this)
        } else if (!AppPermissions.hasMic(this)) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            startCallRecording()
        }
    }

    private fun startCallRecording() {
        if (!CallManager.isSpeakerOn) {
            CallManager.setSpeaker(true)
            Toast.makeText(
                this,
                "Speaker turned on so the microphone can pick up the other person's voice.",
                Toast.LENGTH_LONG
            ).show()
        }
        RecordingService.start(this, callMicOnly = true)
    }

    private fun primary() = CallManager.primary()

    private fun wrap(top: Int, match: Boolean = false) = LinearLayout.LayoutParams(
        if (match) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun toggle(label: String, onClick: () -> Unit) =
        MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
            text = label
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun action(label: String, color: Int, onClick: () -> Unit) = MaterialButton(this).apply {
        text = label
        isAllCaps = false
        backgroundTintList = ColorStateList.valueOf(getColor(color))
        setTextColor(getColor(R.color.white_text))
        setOnClickListener { onClick() }
    }
}
