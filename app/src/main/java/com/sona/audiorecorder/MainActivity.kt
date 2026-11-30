package com.sona.audiorecorder

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.text.format.Formatter
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.util.Date
import java.util.concurrent.Executors
import com.google.android.material.R as M

/**
 * Main screen: big record button, running timer, list of saved recordings, settings icon.
 * The UI is driven by [RecordingState], so it also reflects recordings started from the
 * in-call overlay.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var timer: TextView
    private lateinit var status: TextView
    private lateinit var recordButton: MaterialButton
    private lateinit var empty: TextView
    private val adapter = RecordingsAdapter { open(it) }

    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private val ticker = object : Runnable {
        override fun run() {
            renderTimer()
            if (RecordingState.isRecording) ui.postDelayed(this, 500)
        }
    }

    private val stateListener: () -> Unit = {
        render()
        if (!RecordingState.isRecording) loadRecordings() // A new file was just published.
    }

    // Permissions are requested in one batch, but we only start the service after the result
    // confirms RECORD_AUDIO is granted (starting the mic service without it crashes on Android 14+).
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.RECORD_AUDIO] == true || AppPermissions.hasMic(this)) {
                // Denied notification permission doesn't block recording, only hides the notification UI.
                RecordingService.start(this)
            } else {
                status.text = "Microphone permission is required to record."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(buildContent())
    }

    override fun onStart() {
        super.onStart()
        RecordingState.addListener(stateListener)
        render()
        loadRecordings()
    }

    override fun onResume() {
        super.onResume()
        resumeCallDetectionIfEnabled()
    }

    override fun onStop() {
        RecordingState.removeListener(stateListener)
        ui.removeCallbacks(ticker)
        super.onStop()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    /** The activity is visible here, which is what allows starting a foreground service. */
    private fun resumeCallDetectionIfEnabled() {
        if (!AppPermissions.isCallDetectionEnabled(this)) return
        if (AppPermissions.hasPhoneState(this)) {
            CallMonitorService.start(this)
        } else {
            Log.w("SonaCall", "Call detection is on but READ_PHONE_STATE is missing; not starting.")
        }
    }

    // ---- UI construction ----------------------------------------------------------------------

    private fun buildContent(): View {
        val primary = themeColor(M.attr.colorPrimary)
        val onSurface = themeColor(M.attr.colorOnSurface)
        val onSurfaceVariant = themeColor(M.attr.colorOnSurfaceVariant)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(M.attr.colorSurface))
        }
        // Edge-to-edge is enforced on Android 15, so keep content clear of system bars.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Header: title + settings icon.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(8), dp(8), 0)
        }
        header.addView(
            TextView(this).apply {
                text = "Sona"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(primary)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_dialpad)
                imageTintList = ColorStateList.valueOf(onSurfaceVariant)
                setBackgroundResource(selectableBorderlessRes())
                contentDescription = "Dial pad"
                setOnClickListener { startActivity(Intent(this@MainActivity, DialerActivity::class.java)) }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        header.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_settings)
                imageTintList = ColorStateList.valueOf(onSurfaceVariant)
                setBackgroundResource(selectableBorderlessRes())
                contentDescription = "Settings"
                setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        root.addView(header)

        // Timer.
        timer = TextView(this).apply {
            text = "00:00"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            fontFeatureSettings = "tnum" // Equal-width digits so the timer does not jitter.
            setTextColor(onSurface)
        }
        root.addView(
            timer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        )

        // Large circular record button.
        recordButton = MaterialButton(this).apply {
            text = ""
            cornerRadius = dp(56)
            insetTop = 0
            insetBottom = 0
            setPadding(0, 0, 0, 0)
            iconPadding = 0
            iconSize = dp(44)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconTint = ColorStateList.valueOf(Color.WHITE)
            elevation = dp(6).toFloat()
            setOnClickListener { onRecordClicked() }
        }
        root.addView(
            recordButton,
            LinearLayout.LayoutParams(dp(112), dp(112)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(16)
            }
        )

        status = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        }
        root.addView(
            status,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16); marginStart = dp(24); marginEnd = dp(24) }
        )

        // File list.
        root.addView(
            TextView(this).apply {
                text = "Recordings"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(primary)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(28); marginStart = dp(24); bottomMargin = dp(4) }
        )

        empty = TextView(this).apply {
            text = "No recordings yet"
            gravity = Gravity.CENTER
            setTextColor(onSurfaceVariant)
            visibility = View.GONE
        }
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
        }
        val listHolder = FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, dp(96)))
        }
        root.addView(listHolder, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    // ---- behaviour ----------------------------------------------------------------------------

    private fun onRecordClicked() {
        if (RecordingState.isRecording) RecordingService.stop(this) else requestPermissionsThenStart()
    }

    private fun requestPermissionsThenStart() {
        val needed = mutableListOf<String>()
        if (!AppPermissions.hasMic(this)) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !AppPermissions.hasNotifications(this)) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isEmpty()) RecordingService.start(this) else permissionLauncher.launch(needed.toTypedArray())
    }

    private fun render() {
        val recording = RecordingState.isRecording
        val primary = themeColor(M.attr.colorPrimary)
        recordButton.setIconResource(if (recording) R.drawable.ic_stop else R.drawable.ic_mic)
        recordButton.backgroundTintList = ColorStateList.valueOf(
            if (recording) getColor(R.color.sona_recording) else primary
        )
        recordButton.contentDescription = if (recording) "Stop recording" else "Start recording"
        status.text = when (RecordingState.mode) {
            RecordingState.Mode.NONE -> "Tap to record"
            RecordingState.Mode.MANUAL -> "Recording from the microphone"
            // Honest label: never claim both sides of the call are captured.
            RecordingState.Mode.CALL_MIC_ONLY ->
                "Recording call - microphone only. The other person is captured only if speakerphone is on."
        }
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    private fun renderTimer() {
        val elapsed = if (RecordingState.isRecording) {
            SystemClock.elapsedRealtime() - RecordingState.startedAtElapsed
        } else 0L
        timer.text = formatElapsed(elapsed)
    }

    private fun loadRecordings() {
        if (io.isShutdown) return
        io.execute {
            val files = RecordingsRepository.load(applicationContext)
            ui.post {
                adapter.submit(files)
                empty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun open(file: RecordingFile) {
        val uri = file.uri
        if (uri == null) {
            Toast.makeText(this, "Saved at ${file.path}", Toast.LENGTH_LONG).show()
            return
        }
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "audio/wav")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app found to play this file", Toast.LENGTH_SHORT).show()
        }
    }
}

private class RecordingsAdapter(private val onClick: (RecordingFile) -> Unit) :
    RecyclerView.Adapter<RecordingsAdapter.Holder>() {

    private var items: List<RecordingFile> = emptyList()

    @Suppress("NotifyDataSetChanged")
    fun submit(list: List<RecordingFile>) {
        items = list
        notifyDataSetChanged()
    }

    class Holder(val row: LinearLayout, val title: TextView, val subtitle: TextView) :
        RecyclerView.ViewHolder(row)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val ctx = parent.context
        val title = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ctx.themeColor(M.attr.colorOnSurface))
        }
        val subtitle = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ctx.themeColor(M.attr.colorOnSurfaceVariant))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(24), ctx.dp(12), ctx.dp(24), ctx.dp(12))
            layoutParams = RecyclerView.LayoutParams(-1, -2)
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            addView(title)
            addView(subtitle)
        }
        return Holder(row, title, subtitle)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val f = items[position]
        val ctx = holder.row.context
        holder.title.text = f.name.removeSuffix(".wav")
        val whenText = DateFormat.format("d MMM, HH:mm", Date(f.dateMs))
        val tag = if (f.isCallMicOnly) "  |  Call - mic only" else ""
        holder.subtitle.text =
            "${formatElapsed(f.durationMs)}  |  ${Formatter.formatShortFileSize(ctx, f.sizeBytes)}  |  $whenText$tag"
        holder.row.setOnClickListener { onClick(f) }
    }

    override fun getItemCount() = items.size
}
