# Architecture

## Layered Overview

```
UI layer        MainActivity          permissions, Start/Stop Recording button
Service layer   RecordingService      foreground service, notification, MediaStore output
Capture layer   WavRecorder           AudioRecord thread, WAV header
Android         AudioRecord, MediaStore, NotificationManager
```

Each layer only talks to the one below it: the activity never touches `AudioRecord`, and the
recorder knows nothing about notifications or permissions.

## Components

```
MainActivity ──(start/stop intents)──> RecordingService ──owns──> WavRecorder
     │                                        │                        │
 permission flow                    foreground + notification     AudioRecord thread
```

### MainActivity
- Requests `RECORD_AUDIO` (and `POST_NOTIFICATIONS` on Android 13+) when the user taps Start.
- Starts the service **only after** the microphone permission is confirmed granted.
  Denied notification permission does not block recording; it only hides the notification.

### RecordingService
- Declared with `foregroundServiceType="microphone"` and `exported="false"`.
- Re-checks `RECORD_AUDIO`, then calls `ServiceCompat.startForeground()` with
  `FOREGROUND_SERVICE_TYPE_MICROPHONE` within the five-second window after `startForegroundService()`.
- Returns `START_STICKY` from `onStartCommand`.
- Notification is ongoing, low importance, with Open and Stop actions.

### WavRecorder
- `AudioRecord`, 44.1 kHz, mono, 16-bit PCM, buffer of twice the minimum size to avoid overruns.
- A dedicated thread runs the blocking `read()` loop; the main thread is never blocked.
- A 44-byte placeholder header is written first. When recording stops, the real data length is
  known, so the header is rewritten at offset 0 and the file is directly playable.

## Key decisions

| Decision | Reason |
|---|---|
| Foreground service, microphone type | Keeps the app alive and mic access allowed in the background |
| Permission check before `startForeground()` | Enforced on Android 14+ |
| `AudioRecord` instead of `MediaRecorder` | Raw PCM control and a clear path to WAV |
| Header rewritten on stop | Sizes are unknown until recording ends |
| Programmatic UI | No layout resources needed for a single screen |

## Key Design Decisions

### Why a foreground service instead of WorkManager?

WorkManager is not suited for scenarios that need to continuously hold the microphone. Its design goal is "guarantee eventual completion," not "continuous real-time capture." A foreground service is the only legitimate path Android provides for "continuing microphone capture from the background."

### Why does permission ordering matter?

Starting with Android 14, the system checks the runtime permission corresponding to the foreground service type when `startForeground()` is called. If `RECORD_AUDIO` has not been granted, creating a `microphone`-type foreground service throws an exception. Therefore `MainActivity` must confirm the permission is granted before starting the Service.

### Why AudioRecord instead of MediaRecorder?

`AudioRecord` provides raw PCM data, which makes future extensions easier (noise reduction, format conversion, real-time analysis). `MediaRecorder` is simpler but more of a black box. Writing a WAV header takes only a few dozen lines and gives you a fully controllable audio pipeline.

### Data Flow

1. User taps "Start Recording"
2. `MainActivity` checks/requests `RECORD_AUDIO` (and `POST_NOTIFICATIONS` on Android 13+)
3. Permission granted → `startForegroundService()`
4. `RecordingService.onStartCommand()` re-checks `RECORD_AUDIO` and creates the notification channel
5. `ServiceCompat.startForeground()` is called with `FOREGROUND_SERVICE_TYPE_MICROPHONE`
6. The service opens the output (MediaStore entry on Android 10+) and calls `WavRecorder.start()`
7. The recording thread loops `audioRecord.read()` → writes to the file through a `FileChannel`
8. User taps "Stop Recording" → service receives the stop action → `WavRecorder.stop()` → WAV header finalized → MediaStore entry published → `stopSelf()`

## Branching Model

The project follows a two-branch model:

- `main` — stable, releasable. Never committed to directly.
- `feature` — cut from `main`, holds all in-progress development.

Workflow: develop on `feature` → open a pull request from `feature` into `main` → review → merge into `main` → sync `feature` back with `main`.

## Branching and Contribution Workflow

1. `main` is the stable branch. It is never committed to directly.
2. A long-lived `feature` branch is cut from `main` for development.
3. All changes are made on `feature`.
4. When work is ready, open a pull request from `feature` into `main`.
5. The pull request is reviewed, then merged into `main`.
6. After merge, `feature` is synced with `main` before the next round of work.

## Call detection and overlay

```
SettingsActivity --switch--> CallMonitorService --OFFHOOK--> OverlayButton --tap--> RecordingService
                              (phoneCall FGS,                 (WindowManager)        (mic FGS, MIC source)
                               TelephonyCallback)                    ^
                                                                     └── RecordingState (ring colour, timer, UI)
```

- **Limit:** MIC source only. `VOICE_CALL` is unavailable to third-party apps on Android 10+, so the other
  party is captured only acoustically via speakerphone. Call files are `call_mic_only_*.wav`.
- `CallMonitorService` re-checks `RECORD_AUDIO`, `READ_PHONE_STATE` and overlay permission before showing
  the button and again on every tap; missing permission => no button, no recording, a Logcat warning.
- The microphone service is started from the overlay tap. A visible overlay window is one of the
  background-start exemptions on Android 12+, which is why this works while the dialer is in front.
- `RecordingState` is the single source of truth read by the main screen, timer and overlay ring.
