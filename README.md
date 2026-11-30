# Sona Audio Recorder

An Android app that records audio in the background (screen locked, app minimised) and can show a
floating record button during phone calls.

> ## Read this first: what call recording can and cannot do
>
> **Sona does not record phone calls the way a system dialer does.**
>
> - Android 10+ blocks third-party apps from capturing call audio (`VOICE_CALL`). Sona records through the **microphone only**.
> - To capture the other person, the user **must turn on speakerphone**, so their voice leaks into the mic.
> - Without speakerphone, only the user's own voice is recorded.
> - Some phones mute or limit microphone access during calls, so a file may be silent or quiet even with speakerphone on.
> - Call files are named `call_mic_only_*.wav`, and the app never describes them as two-sided recordings.

## Features

| Feature | Description |
|---|---|
| Background recording | `microphone` foreground service keeps recording with the screen off |
| WAV output | 16-bit mono PCM at 44.1 kHz, saved to `Music/RecordingApp/` via MediaStore |
| Main screen | Large record button, live timer, list of saved recordings, settings icon |
| Call detection | `phoneCall` foreground service listens for call-state changes |
| Floating record button | 56 dp overlay shown when a call goes off-hook; tap to start, tap to stop; red ring while recording |
| Honest labelling | Call files tagged "mic only"; toast warns when speakerphone appears to be off |
| Settings | Call-detection switch, permission status with Grant buttons, limitations notice |
| Theme | Material 3, deep-blue primary, light and dark |

## Default phone app mode

Sona can also be set as the **default phone app** (Settings -> *Make Sona my phone app*). It then owns the
call experience like a system dialer does:

- **Dial pad** (`DialerActivity`), also the handler for `tel:` links and `ACTION_DIAL`.
- **Call screen** (`InCallActivity`) driven by `SonaInCallService`: caller, status and duration, answer /
  decline / end, mute, speaker, and **Record**. It shows over the lock screen for incoming calls.
- **Record** switches the call to speakerphone for you, then records the microphone.

**What this does not change:** the default phone app role does not unlock call-audio capture. `VOICE_CALL` /
`CAPTURE_AUDIO_OUTPUT` stay reserved for privileged, system-signed apps (the stock dialer is one). Recordings
are still microphone only, tagged `call_mic_only_*.wav`, and capture the other person only through the speaker.
To record the real call line, Sona would have to be installed as a privileged system app (rooted phone or
custom ROM), which a normal APK cannot do.

When Sona is the default phone app the floating overlay is not used, because the call screen has its own
Record button.

## How it works (overview)

```mermaid
flowchart LR
    U([User]) --> MA[MainActivity<br/>record button, timer, file list]
    U --> SA[SettingsActivity<br/>switch, permissions, notice]
    SA -- enable --> CMS[CallMonitorService<br/>phoneCall foreground service]
    MA -- start / stop --> RS[RecordingService<br/>microphone foreground service]
    CMS -- call OFFHOOK --> OB[OverlayButton<br/>floating mic]
    OB -- tap --> CMS
    CMS -- start / stop --> RS
    RS --> WR[WavRecorder<br/>AudioRecord thread]
    WR --> MS[(MediaStore<br/>Music/RecordingApp)]
    RS -- publishes --> ST{{RecordingState}}
    ST -- updates --> MA
    ST -- updates --> OB
    MS -- listed by --> RR[RecordingsRepository]
    RR --> MA
```

More diagrams (call sequence, state machine, permission flow) are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Project structure

```
Sona_Audio_Recording_App/
├── .github/workflows/
│   └── build-apk.yml            CI: builds the debug APK, uploads it, publishes a pre-release
├── app/
│   ├── build.gradle.kts         module config and dependencies
│   └── src/main/
│       ├── AndroidManifest.xml  permissions, activities, services
│       ├── java/com/sona/audiorecorder/
│       │   ├── MainActivity.kt          main screen (record button, timer, file list)
│       │   ├── SettingsActivity.kt      call-detection switch, permissions, limitations notice
│       │   ├── DialerActivity.kt        dial pad, handles tel: / ACTION_DIAL
│       │   ├── InCallActivity.kt        call screen (answer, end, mute, speaker, record)
│       │   ├── SonaInCallService.kt     InCallService: receives calls when Sona is the default phone app
│       │   ├── CallManager.kt           live calls + audio route for the call screen
│       │   ├── DialerRole.kt            default-phone-app check and request
│       │   ├── RecordingService.kt      microphone foreground service, notification, MediaStore output
│       │   ├── WavRecorder.kt           AudioRecord capture thread + WAV header writer
│       │   ├── CallMonitorService.kt    phoneCall foreground service, call-state listener
│       │   ├── OverlayButton.kt         floating mic button drawn with WindowManager
│       │   ├── RecordingState.kt        shared state: idle / manual / call (mic only)
│       │   ├── RecordingsRepository.kt  lists saved recordings
│       │   ├── AppPermissions.kt        permission checks + call-detection preference
│       │   └── Ui.kt                    dp helper, theme colour lookup, time formatting
│       └── res/
│           ├── drawable/        ic_mic, ic_stop, ic_settings, ic_arrow_back (vector)
│           ├── values/          colors.xml, themes.xml (Material 3, light)
│           └── values-night/    colors.xml (dark palette)
├── docs/
│   ├── ARCHITECTURE.md          components, diagrams, design decisions
│   └── USAGE.md                 run steps and troubleshooting
├── build.gradle.kts             plugin versions
├── settings.gradle.kts          repositories and modules
└── gradle.properties
```

## Using the call button

1. Open **Settings** (gear icon) and turn on **Show record button during calls**.
2. Grant the three permissions listed there: **Microphone**, **Phone state**, **Display over other apps**.
3. Make or answer a call and **turn on speakerphone**.
4. Tap the floating mic to start, and tap it again to stop. The recording also stops when the call ends.

If any permission is missing, the button does not appear and nothing is recorded. A message is written to
Logcat under the tag `SonaCall`.

## Permissions

| Permission | Why | How it is granted |
|---|---|---|
| `RECORD_AUDIO` | Capture microphone audio | Runtime dialog |
| `READ_PHONE_STATE` | Detect call state (idle / ringing / off-hook) | Runtime dialog |
| `SYSTEM_ALERT_WINDOW` | Draw the floating button over the call screen | System settings screen (`ACTION_MANAGE_OVERLAY_PERMISSION`) |
| `POST_NOTIFICATIONS` | Show foreground-service notifications (Android 13+) | Runtime dialog |
| `CALL_PHONE` | Place calls from the dial pad | Runtime dialog |
| `USE_FULL_SCREEN_INTENT` | Show the incoming-call screen over the lock screen | Install time |
| `FOREGROUND_SERVICE` | Run foreground services | Install time |
| `FOREGROUND_SERVICE_MICROPHONE` | `microphone` service type (Android 14+) | Install time |
| `FOREGROUND_SERVICE_PHONE_CALL` | `phoneCall` service type (Android 14+) | Install time |
| `MANAGE_OWN_CALLS` | Prerequisite for the `phoneCall` service type on Android 14+ | Install time |

## Known limitations

- **Mic only.** See the notice at the top. There is no way around this for a normal app on Android 10+.
- **Off-hook is not "answered".** `OFFHOOK` also fires while an outgoing call is dialling, so the button can appear before the other person picks up.
- **`phoneCall` service on Android 14+.** The system only accepts this type for apps with `MANAGE_OWN_CALLS` or the default dialer role. If a device refuses, call detection logs the error and stops. This has not been tested on a real device.
- **Speakerphone check is best-effort.** Android gives apps no reliable way to read the dialer's audio route.
- **Android 8-9.** Files live in app storage, so tapping a recording shows its path instead of opening it.
- **Tested only by CI build.** The code compiles on GitHub Actions; it has not been run on a physical phone.

## Build

Requirements: JDK 17, Gradle 9.9.3 (no wrapper is committed), Android SDK 35.

```bash
gradle assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

**CI:** every push runs `.github/workflows/build-apk.yml`, which builds the debug APK, uploads it as the
`sona-audio-recorder-debug` artifact and, on pushes, attaches it to a pre-release. It can also be started
manually (`workflow_dispatch`).

## Tech stack

Kotlin, Android Gradle Plugin 9.5 (built-in Kotlin), `minSdk 26`, `targetSdk 35`, Material Components 1.12
(Material 3), RecyclerView, AndroidX Core / AppCompat / Activity.

## Further reading

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): components, diagrams, design decisions
- [docs/USAGE.md](docs/USAGE.md): run steps and troubleshooting

## Branching

Development happens on `feature/audio-recording-service`, which is the repository's default branch.
