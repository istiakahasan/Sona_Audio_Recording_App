package com.sona.audiorecorder

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.R as M

/**
 * Settings: call-detection switch, permission status/grant buttons, and the limitations notice.
 *
 * Permission flow for the in-call button:
 *   1. RECORD_AUDIO        (runtime dialog)
 *   2. READ_PHONE_STATE    (runtime dialog)  - needed to detect calls
 *   3. Display over apps   (system settings screen via Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
 * If any is missing the overlay button does not appear and recording does not start.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var callSwitch: MaterialSwitch
    private lateinit var permissionRows: LinearLayout
    private var updatingSwitch = false
    private lateinit var dialerStatus: TextView
    private lateinit var dialerButton: MaterialButton
    private lateinit var dialerOffButton: MaterialButton

    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(buildContent())
    }

    override fun onResume() {
        super.onResume()
        refresh() // Also runs when returning from the system "Display over other apps" screen.
    }

    private fun buildContent(): View {
        val primary = themeColor(M.attr.colorPrimary)
        val onSurface = themeColor(M.attr.colorOnSurface)
        val onSurfaceVariant = themeColor(M.attr.colorOnSurfaceVariant)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }

        // Header with back arrow.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        header.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ColorStateList.valueOf(onSurface)
                setBackgroundResource(selectableBorderlessRes())
                contentDescription = "Back"
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        header.addView(
            TextView(this).apply {
                text = "Settings"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(onSurface)
                setPadding(dp(8), 0, 0, 0)
            }
        )
        column.addView(header)

        // Limitations notice. Kept visible at the top so nobody mistakes this for real call recording.
        val warnBg = getColor(R.color.sona_warning_container)
        val warnFg = getColor(R.color.sona_on_warning_container)
        column.addView(
            card(warnBg).apply {
                (getChildAt(0) as LinearLayout).apply {
                    addView(label("Speaker required for call recording", warnFg, 16f, bold = true))
                    addView(
                        label(
                            "Android 10+ blocks apps like this one from recording phone call audio directly. " +
                                "Sona can only use the microphone. Turn on speakerphone during the call so the other " +
                                "person's voice is picked up by the mic.\n\n" +
                                "Without speakerphone you will only record your own voice. Some phones also mute or " +
                                "limit microphone access during calls, so a recording may be silent or quiet. " +
                                "Call recordings are saved as \"call_mic_only_...\" and are never a two-sided recording.",
                            warnFg, 14f
                        ).apply { setPadding(0, dp(8), 0, 0) }
                    )
                }
            },
            cardParams()
        )

        // Call detection switch.
        callSwitch = MaterialSwitch(this).apply {
            text = "Show record button during calls"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(onSurface)
            setOnCheckedChangeListener { _, checked -> if (!updatingSwitch) onCallSwitch(checked) }
        }
        column.addView(
            card(themeColor(M.attr.colorSurfaceVariant)).apply {
                (getChildAt(0) as LinearLayout).apply {
                    addView(callSwitch)
                    addView(
                        label(
                            "Watches for answered calls and shows a small floating mic button. " +
                                "Needs the three permissions below; if one is missing the button stays hidden.",
                            onSurfaceVariant, 13f
                        ).apply { setPadding(0, dp(4), 0, 0) }
                    )
                }
            },
            cardParams()
        )

        // Default phone app.
        dialerStatus = label("", onSurface, 15f, bold = true)
        dialerOffButton = MaterialButton(this, null, M.attr.materialButtonOutlinedStyle).apply {
            text = "Stop using Sona as phone app"
            isAllCaps = false
            setOnClickListener { openDefaultAppsSettings() }
        }
        dialerButton = MaterialButton(this).apply {
            text = "Make Sona my phone app"
            isAllCaps = false
            setOnClickListener {
                try {
                    roleLauncher.launch(DialerRole.requestIntent(this@SettingsActivity))
                } catch (e: Exception) {
                    Log.w("SonaCall", "Cannot request the phone app role: $e")
                    Toast.makeText(this@SettingsActivity, "This device cannot change the phone app.", Toast.LENGTH_LONG).show()
                }
            }
        }
        column.addView(
            card(themeColor(M.attr.colorSurfaceVariant)).apply {
                (getChildAt(0) as LinearLayout).apply {
                    addView(label("Phone app", primary, 14f, bold = true))
                    addView(dialerStatus.apply { setPadding(0, dp(4), 0, 0) })
                    addView(
                        label(
                            "As the default phone app Sona shows the call screen and can switch to speaker when you " +
                                "tap Record. It still cannot capture the call line: Android reserves that for the " +
                                "system dialer. Recordings stay microphone only.",
                            onSurfaceVariant, 13f
                        ).apply { setPadding(0, dp(4), 0, dp(8)) }
                    )
                    addView(dialerButton)
                    addView(dialerOffButton)
                }
            },
            cardParams()
        )

        // Permission rows (rebuilt in refresh()).
        column.addView(
            label("Permissions", primary, 14f, bold = true).apply { setPadding(dp(8), dp(16), 0, dp(4)) }
        )
        permissionRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(
            card(themeColor(M.attr.colorSurfaceVariant)).apply {
                (getChildAt(0) as LinearLayout).apply {
                    addView(
                        label(
                            "You stay in control: every permission can be switched off again with Turn off, " +
                                "which opens Android's settings. Without a permission, the matching feature stops.",
                            onSurfaceVariant, 13f
                        ).apply { setPadding(0, 0, 0, dp(8)) }
                    )
                    addView(permissionRows)
                }
            },
            cardParams()
        )

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(themeColor(M.attr.colorSurface))
            addView(column)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        return scroll
    }

    // ---- behaviour ----------------------------------------------------------------------------

    private fun onCallSwitch(checked: Boolean) {
        AppPermissions.setCallDetectionEnabled(this, checked)
        if (!checked) {
            CallMonitorService.stop(this)
            return
        }
        val missing = AppPermissions.missingForCallRecording(this)
        if (missing.isNotEmpty()) {
            Log.w("SonaCall", "Call detection enabled but permission(s) missing: ${missing.joinToString()}")
            Toast.makeText(this, "Grant the permissions below, then the button will appear during calls.", Toast.LENGTH_LONG).show()
        }
        // The service can run as soon as call state is readable; the overlay itself still checks everything.
        if (AppPermissions.hasPhoneState(this)) CallMonitorService.start(this)
    }

    /** Re-reads permission state; called on resume and after each grant. */
    private fun refresh() {
        updatingSwitch = true
        callSwitch.isChecked = AppPermissions.isCallDetectionEnabled(this)
        updatingSwitch = false

        if (AppPermissions.isCallDetectionEnabled(this) && AppPermissions.hasPhoneState(this)) {
            CallMonitorService.start(this) // e.g. READ_PHONE_STATE was just granted.
        }

        val isDefault = DialerRole.isDefault(this)
        dialerStatus.text = if (isDefault) "Sona is your default phone app" else "Sona is not your default phone app"
        dialerButton.visibility = if (isDefault) View.GONE else View.VISIBLE
        dialerOffButton.visibility = if (isDefault) View.VISIBLE else View.GONE

        permissionRows.removeAllViews()
        permissionRows.addView(
            permissionRow("Microphone", AppPermissions.hasMic(this), manage = ::openAppSettings) {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        )
        permissionRows.addView(
            permissionRow("Phone state (detect calls)", AppPermissions.hasPhoneState(this), manage = ::openAppSettings) {
                permissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            }
        )
        val canCall = androidx.core.content.ContextCompat.checkSelfPermission(
            this, Manifest.permission.CALL_PHONE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        permissionRows.addView(
            permissionRow("Make calls (dial pad)", canCall, manage = ::openAppSettings) {
                permissionLauncher.launch(Manifest.permission.CALL_PHONE)
            }
        )
        permissionRows.addView(
            permissionRow("Display over other apps", AppPermissions.canDrawOverlay(this), manage = ::openOverlaySettings) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            }
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionRows.addView(
                permissionRow("Notifications", AppPermissions.hasNotifications(this), manage = ::openAppSettings) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            )
        }
    }

    /** App info screen: Permissions -> switch any runtime permission off again. */
    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }

    /** The "Display over other apps" toggle for this app. */
    private fun openOverlaySettings() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    /** Default apps screen: pick another phone app to stop using Sona as the phone app. */
    private fun openDefaultAppsSettings() {
        Toast.makeText(this, "Choose a different Phone app to stop using Sona.", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    // ---- small view helpers -------------------------------------------------------------------

    private fun permissionRow(
        name: String,
        granted: Boolean,
        manage: (() -> Unit)? = null,
        onGrant: () -> Unit
    ): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(name, themeColor(M.attr.colorOnSurface), 15f))
                addView(
                    label(
                        if (granted) "Granted" else "Not granted",
                        if (granted) themeColor(M.attr.colorPrimary) else getColor(R.color.sona_recording),
                        13f
                    )
                )
            }
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!granted) {
                addView(MaterialButton(context).apply {
                    text = "Grant"
                    setOnClickListener { onGrant() }
                })
            } else if (manage != null) {
                // Android does not let an app revoke its own permission, so this opens the system
                // screen where the user can switch it off again.
                addView(MaterialButton(context, null, M.attr.materialButtonOutlinedStyle).apply {
                    text = "Turn off"
                    isAllCaps = false
                    setOnClickListener { manage() }
                })
            }
        }

    private fun label(text: String, color: Int, sp: Float, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    /** Flat rounded card whose child 0 is a vertical LinearLayout for content. */
    private fun card(background: Int) = MaterialCardView(this).apply {
        setCardBackgroundColor(background)
        radius = dp(16).toFloat()
        cardElevation = 0f
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        })
    }

    private fun cardParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(8); bottomMargin = dp(8) }
}
