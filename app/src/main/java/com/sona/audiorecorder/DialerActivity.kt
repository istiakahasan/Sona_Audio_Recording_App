package com.sona.audiorecorder

import android.Manifest
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.R as M

/**
 * Dial pad. Also the target of ACTION_DIAL / tel: links, which the system requires of a dialer app.
 * Calls go through TelecomManager.placeCall(); if Sona is the default phone app they open in
 * [InCallActivity], otherwise the current default dialer shows them.
 */
class DialerActivity : AppCompatActivity() {

    private lateinit var display: TextView
    private val number = StringBuilder()
    private var pendingCall = false

    private val callPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && pendingCall) placeCall()
            pendingCall = false
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // tel:+123 / ACTION_DIAL pre-fills the number.
        intent?.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart?.let { number.append(it) }
        setContentView(buildContent())
        showNumber()
    }

    private fun buildContent(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(themeColor(M.attr.colorSurface))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left + dp(24), b.top + dp(24), b.right + dp(24), b.bottom + dp(24))
            insets
        }

        display = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            setTextColor(themeColor(M.attr.colorOnSurface))
            minHeight = dp(64)
        }
        root.addView(display, LinearLayout.LayoutParams(-1, -2))
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
        keys.chunked(3).forEach { rowKeys ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowKeys.forEach { k ->
                row.addView(
                    MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
                        text = k
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                        setOnClickListener { append(k) }
                        if (k == "0") setOnLongClickListener { append("+"); true } // Long-press 0 => +
                    },
                    LinearLayout.LayoutParams(0, dp(72), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                )
            }
            root.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        bottom.addView(
            MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
                text = "Delete"
                isAllCaps = false
                setOnClickListener { if (number.isNotEmpty()) { number.setLength(number.length - 1); showNumber() } }
                setOnLongClickListener { number.setLength(0); showNumber(); true }
            },
            LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(4), dp(8), dp(4), 0) }
        )
        bottom.addView(
            MaterialButton(this).apply {
                text = "Call"
                isAllCaps = false
                backgroundTintList = ColorStateList.valueOf(getColor(R.color.sona_answer))
                setTextColor(getColor(R.color.white_text))
                setOnClickListener { onCallClicked() }
            },
            LinearLayout.LayoutParams(0, dp(56), 2f).apply { setMargins(dp(4), dp(8), dp(4), 0) }
        )
        root.addView(bottom, LinearLayout.LayoutParams(-1, -2))
        return root
    }

    private fun append(s: String) { number.append(s); showNumber() }

    private fun showNumber() { display.text = number.toString() }

    private fun onCallClicked() {
        if (number.isEmpty()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            placeCall()
        } else {
            pendingCall = true
            callPermission.launch(Manifest.permission.CALL_PHONE)
        }
    }

    private fun placeCall() {
        try {
            getSystemService(TelecomManager::class.java)
                .placeCall(Uri.fromParts("tel", number.toString(), null), Bundle())
            finish()
        } catch (e: SecurityException) {
            Log.w("SonaCall", "placeCall refused: ${e.message}")
            Toast.makeText(this, "Call permission is required to place a call.", Toast.LENGTH_SHORT).show()
        }
    }
}
