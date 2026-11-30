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
    private lateinit var button: Button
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
        button = Button(this).apply { text = "Start Recording" }
        button.setOnClickListener {
            if (recording) {
                RecordingService.stop(this)
                recording = false
                button.text = "Start Recording"
                status.text = "Saved to Music/RecordingApp"
            } else {
                // UI state is updated in beginRecording() once permissions are confirmed.
                requestPermissionsThenStart()
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(status)
            addView(button)
        })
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
        button.text = "Stop Recording"
    }
}
