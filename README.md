# Fokus

A small Android focus timer that drives the system Do Not Disturb mode. Start a session, and Fokus silences everything except the people you allow, then restores your previous DND settings when the timer ends.

Built for a OnePlus 13R on ColorOS 17 (Android 17), but it should work on any Android 12+ device.

## Features

- Start, pause, resume, extend, and end focus sessions.
- Preset durations (15/30/60/90 minutes) plus any custom duration from 1 to 1440 minutes.
- Allowed people: selected contacts are starred for the session, so their calls ring. Repeat callers and alarms are allowed.
- Ongoing notification with countdown, End, Pause/Resume, and +15 minutes.
- Quick Settings tile: tap to choose a duration, or open the active session.
- Home-screen widgets: 1x1, 4x1, and 2x2, with a circular countdown ring.
- Static app shortcuts: 15m, 30m, 1h, 2h, Stop.
- Exact session end using `AlarmManager.setAlarmClock`; foreground service covers awake sessions.
- Recovers active sessions after reboot or process death, and unstars only the contacts it changed.
- End sound: plays the system alarm sound, or a custom audio file, when a session finishes. It fades in over 5 seconds to a configurable maximum share of the media volume (50% by default).
- No analytics, no network, no account.

## Install

1. Download the APK from the latest GitHub Release.
2. Install it on the phone (sideloading must be allowed for your browser/files app).
3. Open Fokus and grant:
   - **Do Not Disturb access**.
   - **Notifications**.
   - **Exact alarms**.
   - **Battery optimisation exemption**.
4. For the Auto-launch setting, open **Settings → Battery → Auto-launch** and allow Fokus. It is not on the app info page.

Contacts access is requested when you open **Allowed people**.

## How it works

Fokus snapshots the current DND policy and interruption filter before a session. During the session it applies a priority policy:

- Calls and messages: starred contacts only.
- Repeat callers: allowed.
- Alarms: allowed.
- Conversations: none, so non-starred conversations stay quiet.

Selected contacts are starred through the Contacts provider at session start. Fokus records which raw contacts it changed and unstars only those when the session ends. Contacts that were already starred are left alone. Read-only contacts (for example some SIM or corporate contacts) cannot be starred; Fokus reports the ones it could not change.

When the session ends, Fokus restores the previous DND snapshot only if DND still matches what Fokus applied. If you changed DND manually during the session, it leaves your change alone.

## Build

Requirements: JDK 21 and the Android SDK with platform 37.1.

```bash
export JAVA_HOME=/path/to/jdk-21
./gradlew :app:assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

Release builds are minified and resource-shrunk. Signing reads these environment variables:

- `FOKUS_KEYSTORE`
- `FOKUS_KEYSTORE_PASSWORD`
- `FOKUS_KEY_ALIAS`
- `FOKUS_KEY_PASSWORD`

```bash
./gradlew :app:assembleRelease
```

## Releases

GitHub Actions builds and publishes release APKs on tags matching `v*`. The workflow uses repository secrets for the signing keystore. The keystore and passwords are never committed.

## Known limitations

- **No true third-party lock-screen widget on ColorOS 17.** Use the ongoing notification or the Quick Settings tile.
- **No arbitrary caller allowlist API.** Fokus uses Android's starred-contact DND rule. Calls from unknown numbers cannot be allowed selectively.
- **Conversation notifications are set to none during a session.** Calls from starred contacts still ring; some messaging apps may keep even starred conversations quiet.
- **ColorOS may delay boot broadcasts** until after unlock. Active sessions recover once the broadcast arrives.
- **The session end appears as the system alarm.** This is the only exact-alarm API ColorOS honours; it shows the alarm icon for the session duration.
- **Grayscale is not included.** ColorOS 17 blocks the secure-settings permission needed to toggle colour correction automatically without root or a privileged helper.
- **Call screening is not used.** Google Dialer keeps that role; Fokus only changes DND.

## Package

`dev.myleshen.fokus`
