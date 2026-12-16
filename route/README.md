# Route for Android

This first build times one configurable routine in two daily slots. The morning has no alarm. The afternoon has its own optional alarm. RouteZAR remains available as a separate installation.

## Run

Open the project root in Android Studio. Use JDK 17 and install Android SDK 35. Select the **route** run configuration and a phone running Android 7.0 or later. A local run needs no Firebase project.

From PowerShell in the root directory, run:

```powershell
.\gradlew.bat :route:testDebugUnitTest :route:assembleDebug
.\gradlew.bat :route:installDebug
node --test route/bridge/morning_gate.test.mjs
```

The debug APK is at `route/build/outputs/apk/debug/route-debug.apk`. Keep the same signing key when updating if you want existing history to survive. A fresh CI runner may use a different debug signing key. For everyday use, build on your own computer. This version has no history export.

## Try the first session

1. Open **Edit routine & alarm**. Replace the example names and durations. For a quick check, use two five-second exercises with a ten-second rest. Keep at least one priority exercise.
2. Open **Morning routine**. Standard uses all exercises, Short halves durations rounded up to whole seconds and Priority uses selected exercises at full length. All three count.
3. Start, pause and resume. Skip a rest. Leave the app and come back. Leaving the foreground pauses the timer, and a process restart resumes paused from the last checkpoint. Background time earns no credit.
4. Review the measured times. Choose an optional effort score and confirm. A completed timer by itself cannot save a session. The timer measures time, not physical movement.
5. Check History and reopen the app. One entry should remain. A day ends at midnight South African time, when an unfinished session expires. Completed sessions stay local for up to 730 entries.

## Afternoon alarm check on a real phone

- Enable the alarm in Edit. Allow notifications and exact alarm access when requested, returning to the editor after each permission. Save a time a few minutes ahead and set preparation to one minute. Keep alarm volume audible.
- Lock the phone. Open the alarm notification, acknowledge it, then let the preparation window expire. The next alarm calls for a start. Start and check that playback stops. No forced full-screen takeover is used.
- Leave the finished session unconfirmed for one minute. The alarm should return. Submit and confirm that no more prompts arrive. The next alarm is for tomorrow. A skip records an override and does not count as completion.
- Also check reboot, disabled permissions, and alarm delivery while the phone is idle. Playback and lock screen presentation need validation on the intended device. A force stop, muted alarms or OS restrictions can prevent delivery. A stopped or interrupted session is never an automatic success.

## Optional morning receipt

The distributed debug build runs locally. This branch contains an Android writer and a JavaScript observer for a later AlgoRecall integration. It does not change any live learning queues, SRS schedules or pack locks. Only an explicitly selected morning exercise can qualify. With no connection, the observer keeps access locked.

1. Use a dedicated Firebase project and Realtime Database. Register Android package `za.route.routines` and enable anonymous Authentication. Copy `bridge/firebase_local.example.xml` to `route/src/main/res/values/firebase_local.xml` and set the four client configuration values. Rebuild privately. Never commit local configuration or a service account key.
2. Open Route and note the anonymous phone UID on Today. Prepare a different authenticated reader UID for the laptop. Reinstallation or clearing app data may require pairing again.
3. In a private copy of `bridge/database.rules.json`, substitute those two UIDs. Use only on the dedicated database. Check using the Firebase emulator before deployment. A phone may write a morning receipt. A reader may only read a dated receipt. No exercise names, effort scores, other habits or learning data are uploaded.
4. In the eventual AlgoRecall adapter import `watchMorning` from `bridge/morning_gate.mjs`. Pass a signed-in reader database instance, Firebase modular `ref`, `onValue` and an `onState` callback. Start locked, permit only the selected DSA and SQL practice entry points while `unlocked` is true for today's date, and call the returned cleanup on disposal. Keep unrelated packs and existing lock rules intact. Provide no completion action on the laptop.
5. Test denied reads, offline state, an afternoon session, a valid morning, a page reload and midnight rollover before enabling enforcement. Route retries today's unsynced morning receipt on reopening. The local log is authoritative and the observer is not yet installed in AlgoRecall.

The receipt path is `route_v1/morning/YYYY-MM-DD`. Firebase rules restrict identities and payload shape. An authorised phone is trusted, so this is a personal accountability tool, not proof of exercise.
