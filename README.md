# Daymark 1.0.1 · Android

`app-debug.apk` is a debug build for Android 7.0 (API 24) or later. Package: `com.agon.app`, version code 2. It is for testing, not a production-signed release.

## Install or update

1. **Before updating**, open the installed app and use **Settings → Sync & backup → Export JSON**. Save a new file outside app storage, not over a sync file. Keep it private: the JSON is readable text. It contains personal habits, history, rest days and reminder rules, not example data, credentials or device settings.
2. On the phone, open `app-debug.apk` from a trusted source and choose **Install** or **Update**. If prompted, allow that installer to install unknown apps temporarily, then turn the permission off.
3. Open **Daymark**. Check Today, a habit’s **Progress → History**, Archived habits and Reminders. An in-place update keeps app storage. If Android rejects the update, **do not uninstall or clear data**. Check for the same package, a matching signing certificate and a version code at least as high as the installed build.

On a new device, use **Settings → Sync & backup → Import & merge**. Review the preview, choose each conflicting version, then confirm. Import does not connect a sync source. Reconnect sources separately. Don't rely on Android's automatic backup to move Daymark.

## Build from the project root

Use JDK 17 and Android SDK Platform 36, Build Tools 36.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME` for your machine, or put the SDK path in `local.properties` as `sdk.dir=/absolute/path/to/sdk`. Use the included Gradle wrapper and retain the project's original `debug.keystore` for matching debug updates. The first build and Robolectric run need network access to download dependencies.

```sh
./gradlew :app:assembleDebug
```

The output is `app/build/outputs/apk/debug/app-debug.apk`. On Windows use `gradlew.bat` in place of `./gradlew`.

For a USB install, add the SDK's `platform-tools` directory to `PATH`, enable USB debugging, connect the phone, and authorize the computer. Check that `adb devices` lists it as `device`, then run:

```sh
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## After installation

- **Reminders:** Allow notifications when saving an enabled reminder. If blocked, open **Settings → Notifications** in Daymark and check both the app and its Habit reminders channel. On Android 12+, **Precise alarms** is optional. Without access Android can delay alerts. Check quiet hours, scheduled days and battery restrictions, and reopen the app after force-stop or permission changes.
- **Recovery:** Archive pauses reminders and keeps history. Use **Settings → Archived habits → Restore**. Deletion is different: use **Undo** while it is visible. Deletions can sync to other devices.
- **Offline and sync:** Changes save on-device without a connection. Sync is optional. If a source is unavailable, reconnect and retry. If sync pauses, use **Review conflicts**, compare each device/file version, and choose **Apply & sync**. If a copy changed during review, review it again. Keep a separate export before resolving major changes.

## Verify and reproduce the audit

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug --max-workers=1
APK=app/build/outputs/apk/debug/app-debug.apk
BT="$ANDROID_HOME/build-tools/36.0.0"
"$BT/apksigner" verify --verbose --print-certs "$APK"
"$BT/zipalign" -c -P 16 -v 4 "$APK"
```

The audit passed 67 JVM/Robolectric tests with no skips. Lint found no errors; its eight warnings were version notices for the pinned build tools and libraries. The APK signature matched the previous debug build. ZIP alignment and all eight bundled native libraries' 16 KiB segment alignments passed. Look under `app/build/reports/` for the test report, `lint-results-debug.html` and rendered screens.

Tests cover habit types and history, date boundaries, edits and recovery, offline export/import, stale and conflicting writes, legacy storage, alarm scheduling on APIs 24/31/34/35, permission denial, notification actions, light/dark themes and enlarged text. UI tests use Robolectric API 34. A physical device, live cloud accounts and a device-level upgrade were not available. Before release, verify an in-place update, actual delivery across reboot and idle, TalkBack navigation, and two-device sync using disposable data on the intended provider.
