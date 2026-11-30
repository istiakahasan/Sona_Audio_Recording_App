# Background Audio Recorder

An Android app that keeps recording audio even when the screen is locked or the app is in the background.

## Why This App Is Not Killed by the System

Android places strict limits on background microphone access. A normal background app cannot keep recording after a short period. This app uses a **`microphone`-type foreground service**, which is the officially supported Android mechanism for "recording tools."

Key configuration:

- Declares `android:foregroundServiceType="microphone"` in `AndroidManifest.xml`
- Declares permission `FOREGROUND_SERVICE_MICROPHONE`
- Requests `RECORD_AUDIO` permission **before** calling `startForeground()`
- Returns `START_STICKY` so the system prioritizes keeping the service alive under memory pressure

## Project Structure

```
app/
  build.gradle.kts
  src/main/AndroidManifest.xml
  src/main/java/com/sona/audiorecorder/
    MainActivity.kt        permission flow + Start/Stop Recording UI
    RecordingService.kt    foreground service, notification, MediaStore output
    WavRecorder.kt         AudioRecord capture + WAV header writer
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

See [docs/USAGE.md](docs/USAGE.md) for run steps and troubleshooting.

## Branching and Contribution Workflow

1. `main` is the stable branch. It is never committed to directly.
2. A long-lived `feature` branch is cut from `main` for development.
3. All changes are made on `feature`.
4. When work is ready, open a pull request from `feature` into `main`.
5. The pull request is reviewed, then merged into `main`.
6. After merge, `feature` is synced with `main` before the next round of work.
