package com.sona.audiorecorder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private var recording = false

    // Permissions are requested in one batch, but we only start the service after the result
    // confirms RECORD_AUDIO is granted (starting the mic service without it crashes on Android 14+).
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()) {
                // Denied notification permission doesn't block recording, only hides the notification UI.
                beginRecording()
            } else {
                status.text = "Microphone permission is required to record."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Simple programmatic UI keeps the project free of layout/resource files.
        status = TextView(this).apply { text = "Idle"; textSize = 18f }
        val button = Button(this).apply { text = "Start" }
        button.setOnClickListener {
            if (recording) {
                RecordingService.stop(this)
                recording = false
                button.text = "Start"
                status.text = "Saved. Idle"
            } else {
                requestPermissionsThenStart()
                // UI state is updated in beginRecording() once permissions are confirmed.
            }
            updateButton(button)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(status)
            addView(button)
        })
    }

    private fun updateButton(button: Button) {
        button.text = if (recording) "Stop" else "Start"
    }

    private fun hasMicPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestPermissionsThenStart() {
        val needed = mutableListOf<String>()
        if (!hasMicPermission()) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) needed += Manifest.permission.POST_NOTIFICATIONS

        if (needed.isEmpty()) beginRecording() else permissionLauncher.launch(needed.toTypedArray())
    }

    private fun beginRecording() {
        RecordingService.start(this)
        recording = true
        status.text = "Recording…"
        (findViewById<LinearLayout>(android.R.id.content).getChildAt(0) as? LinearLayout)
            ?.let { (it.getChildAt(1) as? Button)?.text = "Stop" }
    }
}
