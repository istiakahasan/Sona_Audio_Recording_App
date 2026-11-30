# Usage Guide

## Requirements
- Android Studio Ladybug or newer
- JDK 17
- A physical Android 8.0+ device (emulator microphone permission behavior may differ from real devices)

## First Run Steps

1. Open the project root in Android Studio.
2. Wait for Gradle sync to finish.
3. Connect a physical device and click Run.
4. After the app opens, tap "Start Recording".
5. The system will prompt for microphone and notification permissions (Android 13+). Allow both.
6. A persistent notification appears at the top of the screen, indicating the foreground service is running.
7. Press the Home button to go to the home screen. Recording will NOT stop.
8. Return to the app and tap "Stop Recording". The file is saved under `Music/RecordingApp/` (on Android 10+, written via MediaStore).

## Troubleshooting

**Recording gets killed in the background?**
Check whether `POST_NOTIFICATIONS` permission was granted. On Android 13+, without notification permission the foreground service notification cannot be shown, and the system may restrict the service.

**Crash when starting the service on Android 14+?**
Confirm that `RECORD_AUDIO` is requested and granted BEFORE `startForeground()`. Android 14 requires the microphone permission to exist before a `microphone`-type foreground service can be created.

**Where is the file?**
On Android 10+, the app writes to the public Music directory via MediaStore. It is visible in the file manager. No storage permission is needed.
