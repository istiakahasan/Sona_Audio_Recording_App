# Architecture

Diagrams use [Mermaid](https://mermaid.js.org/), which GitHub renders automatically.

## 1. Layers

```
UI layer        MainActivity, SettingsActivity, OverlayButton
State layer     RecordingState, AppPermissions
Service layer   RecordingService (microphone), CallMonitorService (phoneCall)
Capture layer   WavRecorder
Android         AudioRecord, MediaStore, WindowManager, TelephonyManager, NotificationManager
```

The UI never touches `AudioRecord`. The recorder knows nothing about notifications, permissions or calls.

## 2. Component map

```mermaid
flowchart TB
    subgraph UI["UI layer"]
        MA[MainActivity]
        SA[SettingsActivity]
        OB[OverlayButton]
    end

    subgraph STATE["Shared state"]
        RST{{RecordingState<br/>NONE / MANUAL / CALL_MIC_ONLY}}
        AP[AppPermissions<br/>checks + preference]
    end

    subgraph SVC["Services"]
        CMS[CallMonitorService<br/>type: phoneCall]
        RS[RecordingService<br/>type: microphone]
    end

    subgraph CAP["Capture"]
        WR[WavRecorder<br/>AudioRecord thread]
    end

    subgraph OS["Android"]
        TM[TelephonyManager]
        WM[WindowManager]
        MS[(MediaStore<br/>Music/RecordingApp)]
    end

    MA -- start / stop --> RS
    SA -- enable / disable --> CMS
    MA -. resumes if enabled .-> CMS
    TM -- call state --> CMS
    CMS -- show / hide --> OB
    OB --> WM
    OB -- tap --> CMS
    CMS -- start / stop --> RS
    RS --> WR
    WR --> MS
    RS -- set mode --> RST
    RST -- listener --> MA
    RST -- listener --> OB
    AP -. checked by .-> CMS
    AP -. checked by .-> MA
    AP -. shown in .-> SA
    MS -- RecordingsRepository --> MA
```

## 3. Call flow

What happens from "call goes off-hook" to "file saved".

```mermaid
sequenceDiagram
    actor User
    participant Tel as TelephonyManager
    participant CMS as CallMonitorService
    participant OB as OverlayButton
    participant RS as RecordingService
    participant WR as WavRecorder
    participant MS as MediaStore

    User->>CMS: Settings: enable call detection
    CMS->>Tel: register call-state callback
    Tel-->>CMS: OFFHOOK
    CMS->>CMS: all 3 permissions granted?
    alt a permission is missing
        CMS-->>CMS: Log warning, no overlay
    else all granted
        CMS->>OB: show()
        User->>OB: tap
        CMS->>CMS: re-check permissions
        opt speakerphone looks off
            CMS-->>User: Toast "Enable speakerphone to capture the other person's voice."
        end
        CMS->>RS: start(callMicOnly = true)
        RS->>WR: start (MIC source)
        RS-->>OB: RecordingState = CALL_MIC_ONLY (red ring)
        WR->>MS: write call_mic_only_*.wav
    end
    Tel-->>CMS: IDLE (call ended)
    CMS->>OB: hide()
    CMS->>RS: stop()
    RS->>WR: stop, finalise WAV header
    RS->>MS: IS_PENDING = 0 (file visible)
    RS-->>CMS: RecordingState = NONE
```

## 4. Recording state

```mermaid
stateDiagram-v2
    [*] --> NONE
    NONE --> MANUAL: record button (MainActivity)
    NONE --> CALL_MIC_ONLY: overlay tap during a call
    MANUAL --> NONE: stop button
    CALL_MIC_ONLY --> NONE: overlay tap again
    CALL_MIC_ONLY --> NONE: call ends (IDLE)
    NONE --> NONE: start fails or permission missing
```

`RecordingState` is set by `RecordingService` only: to a recording mode once the recorder is running, and
back to `NONE` after the file has been published. The main screen, timer and overlay ring all read it.

## 5. Permission gate for the in-call button

```mermaid
flowchart TD
    A[Call goes OFFHOOK] --> B{RECORD_AUDIO<br/>granted?}
    B -- no --> X[No overlay, no recording<br/>Logcat: SonaCall warning]
    B -- yes --> C{READ_PHONE_STATE<br/>granted?}
    C -- no --> X
    C -- yes --> D{Display over other apps<br/>granted?}
    D -- no --> X
    D -- yes --> E[Show floating button]
    E --> F[User taps]
    F --> G{Re-check all three}
    G -- missing --> X
    G -- ok --> H{Speakerphone on?}
    H -- no --> I[Toast warning, then record own voice only]
    H -- yes --> J[Record via mic]
    I --> K[call_mic_only_*.wav]
    J --> K
```

## 6. Components

### MainActivity
- Large circular record button, timer (updates twice a second), list of recordings, settings icon.
- Driven entirely by `RecordingState`, so it also reflects recordings started from the overlay.
- Requests `RECORD_AUDIO` (and `POST_NOTIFICATIONS` on Android 13+) and starts the service **only after** the microphone permission is confirmed.
- On resume, restarts `CallMonitorService` if call detection is switched on. The activity is visible then, which is what allows starting a foreground service.

### SettingsActivity
- Call-detection switch, permission rows with Grant buttons, and the "Speaker required for call recording" notice.
- Runtime permissions use the Activity Result API. "Display over other apps" opens `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`; the screen refreshes on resume.

### RecordingService (foreground, type `microphone`)
- Re-checks `RECORD_AUDIO`, then calls `startForeground()` within five seconds of `startForegroundService()`.
- Chooses the file prefix: `rec_` (manual) or `call_mic_only_` (from the overlay).
- Android 10+: inserts into MediaStore with `IS_PENDING=1` and clears it after the WAV header is final. Android 8-9: writes to the app's Music folder.
- Notification has Open and Stop actions; for call recordings it says "microphone only".

### WavRecorder
- `AudioRecord`, `MIC` source, 44.1 kHz, mono, 16-bit PCM, buffer twice the minimum size.
- A dedicated thread runs the blocking `read()` loop. A 44-byte placeholder header is written first and rewritten at offset 0 when recording stops, so the file plays directly.

### CallMonitorService (foreground, type `phoneCall`)
- Listens for call state with `TelephonyCallback` (Android 12+) or `PhoneStateListener` (earlier).
- `OFFHOOK`: show the overlay if all permissions are granted. `IDLE`: hide it and stop a recording that came from the overlay.
- Best-effort speakerphone check via `AudioManager`.
- If `startForeground()` is refused (for example Android 14+ without the phoneCall prerequisites) it logs the error and stops.

### OverlayButton
- `WindowManager` view of type `TYPE_APPLICATION_OVERLAY`, flags `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`, so it never steals focus or touches from the dialer.
- 56 dp circle, semi-transparent dark fill, white mic icon, thin red ring while recording.
- Starts at the right edge about 30% down, and can be dragged. A tap below the touch-slop distance counts as a click.

### RecordingState / AppPermissions / RecordingsRepository
- `RecordingState`: process-wide mode and start time, with main-thread listeners.
- `AppPermissions`: permission checks, the list of what is missing for call recording, and the saved on/off preference.
- `RecordingsRepository`: queries MediaStore (or the app folder on Android 8-9) for saved files. Duration is computed from file size, which is exact for this WAV format.

## 7. Design decisions

| Decision | Reason |
|---|---|
| `MIC` audio source only | `VOICE_CALL` is blocked for third-party apps on Android 10+. Pretending otherwise would mislead users. |
| Foreground service per job | `microphone` for recording, `phoneCall` for call detection: the supported way to keep working in the background. |
| `MANAGE_OWN_CALLS` declared | Android 14+ requires it (or the default dialer role) for the `phoneCall` service type. |
| Permissions re-checked on each tap | Users can revoke permissions mid-call. |
| Overlay can start the mic service | A visible overlay window is a background-start exemption on Android 12+. Not yet verified on a device. |
| Recording stops when the call ends | Avoids silently recording the user's surroundings after the call. |
| Single `RecordingState` | One source of truth for the screen, timer and overlay ring. |
| Programmatic UI | No layout XML to maintain; theme and icons are the only resources. |
| WAV with deferred header | Sizes are unknown until the end, so the header is rewritten via a `FileChannel`. |

## 8. Build and CI

```mermaid
flowchart LR
    P[git push or manual dispatch] --> W[GitHub Actions<br/>build-apk.yml]
    W --> J[JDK 17 + Gradle 9.9.3]
    J --> B[gradle assembleDebug]
    B --> AR[(Artifact<br/>sona-audio-recorder-debug)]
    B --> RL[(Pre-release<br/>app-debug.apk, on push only)]
```

## 9. Default phone app mode

When the user makes Sona the default phone app (`RoleManager.ROLE_DIALER`), the system binds
`SonaInCallService` for every call and Sona draws the call UI.

```mermaid
flowchart LR
    SYS[Android Telecom] -- bind, onCallAdded --> ICS[SonaInCallService]
    ICS -- add / remove --> CM[CallManager]
    ICS -- ringing: full-screen notification<br/>otherwise: start activity --> ICA[InCallActivity]
    CM -- listener --> ICA
    ICA -- answer / reject / disconnect --> CALL[(telecom Call)]
    ICA -- mute / speaker --> ICS
    ICA -- Record: speaker on, then start --> RS[RecordingService<br/>MIC source]
    DA[DialerActivity<br/>dial pad, tel: links] -- placeCall --> SYS
    ICS -- last call removed --> RS
```

- Needs: an activity for `ACTION_DIAL` with `tel:` (`DialerActivity`) and an `InCallService` declaring
  `IN_CALL_SERVICE_UI` (`SonaInCallService`). Without both the system will not offer Sona as a phone app.
- Incoming calls use a full-screen-intent notification; the system plays the ringtone
  (`IN_CALL_SERVICE_RINGING=false`).
- **Limit:** this gives control of the call UI and audio route only. Call-audio capture still requires a
  privileged system app, so recording stays microphone only and the other party is heard only via speaker.
- `CallMonitorService` skips the floating overlay when Sona is the default phone app.
