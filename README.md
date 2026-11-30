# Sona Audio Recorder

An Android app that records audio in the background, and can also act as your phone app with a call
screen that has a built-in Record button.

[![Build APK](https://github.com/istiakahasan/Sona_Audio_Recording_App/actions/workflows/build-apk.yml/badge.svg?branch=feature/audio-recording-service)](https://github.com/istiakahasan/Sona_Audio_Recording_App/actions/workflows/build-apk.yml)

> ## Read this first: what call recording can and cannot do
>
> **Sona does not record phone calls the way the system dialer does.**
>
> - Android 10+ blocks third-party apps from capturing call audio (`VOICE_CALL`). That access is reserved for privileged, system-signed apps. **Becoming the default phone app does not change this.**
> - Sona records through the **microphone only**. To capture the other person, the **speakerphone must be on**, so their voice reaches the mic. The Record button on the call screen turns it on for you.
> - Without speakerphone, only your own voice is recorded.
> - Some phones mute or limit microphone access during calls, so a file may be silent or quiet even with speakerphone on.
> - Call files are named `call_mic_only_*.wav` and are labelled "mic only" in the app. They are never described as two-sided recordings.
> - Call recording laws differ by country and region, and many require the other person's consent.

## Download

Every push builds a debug APK on GitHub Actions.

1. Open the [Releases page](https://github.com/istiakahasan/Sona_Audio_Recording_App/releases) and take the newest `Debug build` (highest number).
2. Download `app-debug.apk` and install it. It is signed with the debug key, so you only need to allow installs from unknown sources.

The APK can also be downloaded from the **Actions** tab (artifact `sona-audio-recorder-debug`).

> Status: the code compiles on CI. It has **not yet been tested on a physical phone**. See [Known limitations](#known-limitations).

## Features

| Area | What it does |
|---|---|
| Background recording | `microphone` foreground service keeps recording with the screen off |
| Output | 16-bit mono PCM WAV, 44.1 kHz, saved to `Music/RecordingApp/` via MediaStore |
| Main screen | Large record button, live timer, list of saved recordings (duration, size, date), dial-pad and settings icons |
| Phone app mode | Dial pad, call screen (answer, decline, end, mute, speaker, record), incoming-call screen over the lock screen |
| Overlay mode | When Sona is **not** the phone app: a floating mic button appears over the dialer once a call is off-hook |
| Honest labelling | Call files tagged "mic only"; a toast or notice explains the speakerphone requirement |
| Settings | Call-detection switch, phone-app status and button, permission status with Grant buttons, limitations notice |
| Theme | Material 3, deep-blue primary, light and dark |

## Two ways to record a call

| | **Phone app mode** (recommended) | **Overlay mode** |
|---|---|---|
| Setup | Settings -> *Make Sona my phone app* | Settings -> *Show record button during calls* |
| Who shows the call screen | Sona (`InCallActivity`) | The system dialer |
| Record button | On Sona's call screen | Floating 56 dp mic button over the dialer |
| Speakerphone | Turned on automatically when you tap Record | You must turn it on yourself; a toast warns you if it looks off |
| Stops when | You tap Stop, or the call ends | You tap the button again, or the call ends |
| Permissions | Mic, Phone state, Make calls | Mic, Phone state, Display over other apps |
| Audio captured | Microphone only | Microphone only |

If Sona is the phone app, overlay mode switches itself off, because the call screen already has a Record button.

### Using phone app mode

1. Open **Settings** (gear icon) and tap **Make Sona my phone app**. Confirm in the system dialog.
2. Grant the permissions listed in Settings.
3. Place a call from the dial pad, or answer an incoming call.
4. Tap **Record (mic only)**. Speaker turns on, a red "Recording ... microphone only" line appears.
5. Tap **Stop recording** or end the call. The file appears in the list on the main screen.

### Using overlay mode

1. In **Settings**, turn on **Show record button during calls**.
2. Grant **Microphone**, **Phone state** and **Display over other apps**.
3. Make or answer a call and **turn on speakerphone**.
4. Tap the floating mic to start and tap it again to stop. A thin red ring shows while recording. You can drag the button out of the way.

If any of the three permissions is missing, the button does not appear and nothing is recorded. A message is written to Logcat under the tag `SonaCall`.

## Turning permissions off again

Every permission is optional and reversible. In **Settings**, a granted permission shows a **Turn off**
button. Android does not let an app revoke its own permission, so the button opens the right system screen:

| Item | Where Turn off takes you |
|---|---|
| Microphone, Phone state, Make calls, Notifications | App info -> Permissions |
| Display over other apps | "Display over other apps" toggle for Sona |
| Default phone app | Default apps -> pick a different Phone app (**Stop using Sona as phone app**) |
| Call detection | The in-app switch (**Show record button during calls**) |

Without a permission the matching feature simply stops: no microphone means no recording, no phone state or
overlay permission means no floating button, and so on. The app does not nag or break; it logs a message
(Logcat tag `SonaCall`) and waits until the permission is granted again.

## How it works (overview)

```mermaid
flowchart LR
    U([User]) --> MA[MainActivity<br/>record button, timer, file list]
    U --> SA[SettingsActivity<br/>switch, permissions, phone app]
    U --> DA[DialerActivity<br/>dial pad]

    subgraph PHONE["Phone app mode"]
        SYS[Android Telecom] --> ICS[SonaInCallService]
        ICS --> ICA[InCallActivity<br/>call screen + Record]
    end

    subgraph OVER["Overlay mode"]
        CMS[CallMonitorService<br/>phoneCall foreground service] --> OB[OverlayButton<br/>floating mic]
    end

    DA -- placeCall --> SYS
    SA -- make default --> SYS
    SA -- enable --> CMS
    MA -- start / stop --> RS
    ICA -- start / stop, speaker on --> RS
    OB -- tap --> CMS
    CMS -- start / stop --> RS

    RS[RecordingService<br/>microphone foreground service] --> WR[WavRecorder<br/>AudioRecord, MIC source]
    WR --> MS[(MediaStore<br/>Music/RecordingApp)]
    RS -- publishes --> ST{{RecordingState}}
    ST --> MA
    ST --> ICA
    ST --> OB
    MS -- RecordingsRepository --> MA
```

Sequence diagrams, the state machine and the permission flow are in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Project structure

```
Sona_Audio_Recording_App/
├── .github/workflows/
│   └── build-apk.yml             CI: build debug APK, upload artifact, publish pre-release
├── app/
│   ├── build.gradle.kts          module config and dependencies
│   └── src/main/
│       ├── AndroidManifest.xml   permissions, activities, services, dialer-role declarations
│       ├── java/com/sona/audiorecorder/
│       │   │  -- screens --
│       │   ├── MainActivity.kt          record button, timer, recordings list
│       │   ├── SettingsActivity.kt      switches, permissions, phone-app status, limitations notice
│       │   ├── DialerActivity.kt        dial pad; handles tel: links and ACTION_DIAL
│       │   ├── InCallActivity.kt        call screen: answer, decline, end, mute, speaker, record
│       │   │  -- recording --
│       │   ├── RecordingService.kt      microphone foreground service, notification, MediaStore output
│       │   ├── WavRecorder.kt           AudioRecord capture thread + WAV header writer
│       │   ├── RecordingState.kt        shared state: idle / manual / call (mic only)
│       │   ├── RecordingsRepository.kt  lists saved recordings
│       │   │  -- phone app mode --
│       │   ├── SonaInCallService.kt     InCallService: receives calls when Sona is the phone app
│       │   ├── CallManager.kt           live calls, mute and speaker route for the call screen
│       │   ├── DialerRole.kt            default-phone-app check and request
│       │   │  -- overlay mode --
│       │   ├── CallMonitorService.kt    phoneCall foreground service, call-state listener
│       │   ├── OverlayButton.kt         floating mic button drawn with WindowManager
│       │   │  -- shared --
│       │   ├── AppPermissions.kt        permission checks + call-detection preference
│       │   └── Ui.kt                    dp helper, theme colours, time formatting
│       └── res/
│           ├── drawable/         ic_mic, ic_stop, ic_settings, ic_arrow_back, ic_dialpad
│           ├── values/           colors.xml, themes.xml (Material 3, light)
│           └── values-night/     colors.xml (dark palette)
├── docs/
│   ├── ARCHITECTURE.md           components, diagrams, design decisions
│   └── USAGE.md                  run steps and troubleshooting
├── build.gradle.kts              plugin versions
├── settings.gradle.kts           repositories and modules
└── gradle.properties
```

## Permissions

| Permission | Why | How it is granted |
|---|---|---|
| `RECORD_AUDIO` | Capture microphone audio | Runtime dialog |
| `READ_PHONE_STATE` | Detect call state (overlay mode) | Runtime dialog |
| `CALL_PHONE` | Place calls from the dial pad | Runtime dialog |
| `POST_NOTIFICATIONS` | Show foreground-service notifications (Android 13+) | Runtime dialog |
| `SYSTEM_ALERT_WINDOW` | Draw the floating button (overlay mode) | System settings screen (`ACTION_MANAGE_OVERLAY_PERMISSION`) |
| Dialer role (`ROLE_DIALER`) | Be the phone app and show the call screen | System confirmation dialog |
| `USE_FULL_SCREEN_INTENT` | Show the incoming-call screen over the lock screen | Install time |
| `FOREGROUND_SERVICE` | Run foreground services | Install time |
| `FOREGROUND_SERVICE_MICROPHONE` | `microphone` service type (Android 14+) | Install time |
| `FOREGROUND_SERVICE_PHONE_CALL` | `phoneCall` service type (Android 14+) | Install time |
| `MANAGE_OWN_CALLS` | Prerequisite for the `phoneCall` service type on Android 14+ | Install time |

## Known limitations

- **Mic only.** See the notice at the top. A normal app cannot get the call line on Android 10+.
- **Not tested on a phone yet.** CI proves it compiles, nothing more. Please test: mic capture during a call, incoming-call screen over the lock screen, and the `phoneCall` service on Android 14+.
- **Off-hook is not "answered"** (overlay mode). `OFFHOOK` also fires while an outgoing call is dialling.
- **`phoneCall` service on Android 14+.** The system only accepts this type for apps with `MANAGE_OWN_CALLS` or the dialer role. If a device refuses, call detection logs the error and stops.
- **Speakerphone check is best-effort** (overlay mode). Android gives apps no reliable way to read the dialer's audio route.
- **Phone app mode is basic.** No contacts, call log, call waiting or conference handling, and only the primary call is shown.
- **Android 8-9.** Files live in app storage, so tapping a recording shows its path instead of opening it.
- **Real two-sided recording** would need Sona installed as a privileged system app (rooted phone or custom ROM), which this APK is not.

## Build

Requirements: JDK 17, Gradle 9.9.3 (no wrapper is committed), Android SDK 35.

```bash
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

**CI:** `.github/workflows/build-apk.yml` runs on every push and pull request, and can be started manually
(`workflow_dispatch`). On pushes it also attaches the APK to a pre-release named `Debug build N`.

## Tech stack

Kotlin, Android Gradle Plugin 9.5 (built-in Kotlin), `minSdk 26`, `targetSdk 35`, Material Components 1.12
(Material 3), RecyclerView, AndroidX Core / AppCompat / Activity. UI is built in code, with no layout XML.

## Further reading

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): components, diagrams, design decisions
- [docs/USAGE.md](docs/USAGE.md): run steps and troubleshooting

## Branching

Development happens on `feature/audio-recording-service`, which is the repository's default branch.
