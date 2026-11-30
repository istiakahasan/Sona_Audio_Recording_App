# Background Audio Recorder

An Android app that keeps recording audio even when the screen is locked or the app is in the background.

## Why This App Is Not Killed by the System

Android places strict limits on background microphone access. A normal background app cannot keep recording after a short period. This app uses a **`microphone`-type foreground service**, which is the officially supported Android mechanism for "recording tools."

Key configuration:

- Declares `android:foregroundServiceType="microphone"` in `AndroidManifest.xml`
- Declares permission `FOREGROUND_SERVICE_MICROPHONE`
- Requests `RECORD_AUDIO` permission **before** calling `startForeground()`
- Returns `START_STICKY` so the system prioritizes keeping the service alive under memory pressure

## Call Detection and Floating Record Button (read the limits first)

> **This is not call recording.** Android 10+ blocks third-party apps from capturing call audio
> (`VOICE_CALL`). Sona records through the **microphone only**. The user **must enable speakerphone**
> for the other person's voice to be picked up, and some phones silence mic capture during calls
> anyway. Files made this way are named `call_mic_only_*.wav` and are never described as two-sided.

When *Settings -> Show record button during calls* is on, `CallMonitorService` (foreground service,
type `phoneCall`) listens for call-state changes. On `OFFHOOK` it shows a 56dp floating mic button
(`OverlayButton`, `TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`). Tap to start,
tap again to stop; a thin red ring shows while recording. The recording also stops when the call ends.
If speakerphone appears to be off, a toast says: "Enable speakerphone to capture the other person's voice."

The button appears and recording starts **only if all three are granted**; otherwise nothing is shown
and a message is written to Logcat (tag `SonaCall`):
`RECORD_AUDIO`, `READ_PHONE_STATE`, and "Display over other apps".

Caveats: `OFFHOOK` also fires while an outgoing call is still dialling; Android 14+ only accepts
`foregroundServiceType="phoneCall"` for apps holding `MANAGE_OWN_CALLS` (declared) or the default dialer.

## Project Structure

```
app/
  build.gradle.kts
  src/main/AndroidManifest.xml
  src/main/java/com/sona/audiorecorder/
    MainActivity.kt        permission flow + Start/Stop Recording UI
    RecordingService.kt    foreground service, notification, MediaStore output
    WavRecorder.kt         AudioRecord capture + WAV header writer
    CallMonitorService.kt  call-state listener (phoneCall FGS), shows/hides the overlay
    OverlayButton.kt       floating mic button (WindowManager)
    SettingsActivity.kt    call-detection switch, permission status, limitations notice
    RecordingState.kt      shared recording state for UI + overlay
    AppPermissions.kt      permission checks + preference
    RecordingsRepository.kt  lists saved files for the main screen
docs/
  ARCHITECTURE.md         components and key decisions
  USAGE.md                run steps and troubleshooting
```

Audio is captured with `AudioRecord` as 16-bit mono PCM (44.1 kHz) and saved as `.wav`
under `Music/RecordingApp/` (via MediaStore on Android 10+).

## Build

```bash
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Capture microphone audio |
| `FOREGROUND_SERVICE` | Run a foreground service |
| `FOREGROUND_SERVICE_MICROPHONE` | Required for the microphone service type on Android 14+ |
| `POST_NOTIFICATIONS` | Show the recording notification on Android 13+ |
| `READ_PHONE_STATE` | Detect call state (idle / ringing / off-hook) |
| `SYSTEM_ALERT_WINDOW` | Draw the floating record button over the call screen |
| `FOREGROUND_SERVICE_PHONE_CALL`, `MANAGE_OWN_CALLS` | Allow the `phoneCall` foreground service type on Android 14+ |

See [docs/USAGE.md](docs/USAGE.md) for run steps and troubleshooting.

## Branching and Contribution Workflow

1. `main` is the stable branch. It is never committed to directly.
2. A long-lived `feature` branch is cut from `main` for development.
3. All changes are made on `feature`.
4. When work is ready, open a pull request from `feature` into `main`.
5. The pull request is reviewed, then merged into `main`.
6. After merge, `feature` is synced with `main` before the next round of work.
