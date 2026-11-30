# Sona Audio Recorder

An Android app (Kotlin, minSdk 26, targetSdk 35) that records microphone audio to `.wav`
and keeps recording when the app is in the background or the screen is off.

## How background recording survives

- `RecordingService` is a **foreground service** with `foregroundServiceType="microphone"`.
  The persistent notification and the service type tell Android the work is user-visible,
  so the process is not killed and microphone access stays allowed in the background.
- `RECORD_AUDIO` is granted **before** `ServiceCompat.startForeground()` is called.
  Android 14+ throws a `SecurityException` otherwise.
- `onStartCommand` returns `START_STICKY` so the system recreates the service if it is ever killed.
- Audio is captured with `AudioRecord` on a dedicated thread and written as 16-bit mono PCM
  with a 44-byte WAV header, so files play directly.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Capture microphone audio |
| `FOREGROUND_SERVICE` | Run a foreground service |
| `FOREGROUND_SERVICE_MICROPHONE` | Required for the microphone service type on Android 14+ |
| `POST_NOTIFICATIONS` | Show the recording notification on Android 13+ |

## Project layout

```
app/
  build.gradle.kts
  src/main/AndroidManifest.xml
  src/main/java/com/sona/audiorecorder/
    MainActivity.kt        permission flow + Start/Stop UI
    RecordingService.kt    foreground service + notification
    WavRecorder.kt         AudioRecord capture + WAV writer
docs/ARCHITECTURE.md
```

Recordings are saved to the app's external files directory as `rec_yyyyMMdd_HHmmss.wav`.

## Branching and Contribution Workflow

1. `main` is the stable branch. It is never committed to directly.
2. A long-lived `feature` branch is cut from `main` for development.
3. All changes are made on `feature`.
4. When work is ready, open a pull request from `feature` into `main`.
5. The pull request is reviewed, then merged into `main`.
6. After merge, `feature` is synced with `main` before the next round of work.
