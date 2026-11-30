# Architecture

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

## Branching and Contribution Workflow

1. `main` is the stable branch. It is never committed to directly.
2. A long-lived `feature` branch is cut from `main` for development.
3. All changes are made on `feature`.
4. When work is ready, open a pull request from `feature` into `main`.
5. The pull request is reviewed, then merged into `main`.
6. After merge, `feature` is synced with `main` before the next round of work.
