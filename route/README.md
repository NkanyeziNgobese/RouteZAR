# Route for Android

This branch’s prototype times one configurable routine in two daily slots. The morning has no alarm. The afternoon has its own optional alarm. Route (`za.route.routines`) and RouteZAR transport (`com.example.routezar`) install separately and keep separate app data. See [planned Route architecture](../ARCHITECTURE.md#route-proposed-architecture) for Room, alarm recovery and selective prerequisite work.

## Run

Open the project root in Android Studio and install Android SDK Platform 35 and the build tools required by Android Gradle Plugin. CI uses Temurin 17 to launch the Gradle wrapper. The Gradle daemon requires Java 21, as configured in [daemon JVM criteria](../gradle/gradle-daemon-jvm.properties). Make a compatible Java 21 installation available to Gradle or allow the configured Foojay toolchain provisioning to download it. `gradlew --version` reports the launcher and daemon criteria separately. Select the **route** run configuration and a phone running Android 7.0 or later. Local exercise requires no Firebase project.

RZ-ROUTE-008 verified the CI setup in [run 49808530753](https://github.com/NkanyeziNgobese/RouteZAR/actions/runs/49808530753) at commit `fb7ad6c7b6fb123252d43f431aab67f82a44ee84`: the launcher was Temurin 17.0.21.1 and the daemon ran from the runner's Temurin 21 JDK. Node tests, Route JVM tests, lint, debug assembly and transport JVM tests passed. Notification grant/deny callback checks remain under RZ-ROUTE-007.

From PowerShell in the root directory, run:

```powershell
.\gradlew.bat :route:testDebugUnitTest :route:lintDebug :route:assembleDebug :app:testDebugUnitTest
.\gradlew.bat :route:installDebug
node --test route/bridge/*.test.mjs
```

The debug APK is at `route/build/outputs/apk/debug/route-debug.apk`. Keep the same signing key when updating if you want existing history to survive. A fresh CI runner may use a different debug signing key. For everyday use, build on your own computer. This version has no history export.

## Try the first session

1. Open **Edit routine & alarm**. Replace the example names and durations. For a quick check, use two five-second exercises with a ten-second rest. Keep at least one priority exercise.
2. Open **Morning routine**. Standard uses all exercises, Short halves durations rounded up to whole seconds and Priority uses selected exercises at full length. All three count.
3. Start, pause and resume. Skip a rest. Leave the app and come back. Leaving the foreground pauses the timer, and a process restart resumes paused from the last checkpoint. Background time earns no credit.
4. Review the measured times. Choose an optional effort score and confirm. A completed timer by itself cannot save a session. The timer measures time, not physical movement.
5. Check History and reopen the app. One entry should remain. A day ends at midnight South African time, when an unfinished session expires. Completed sessions stay local for up to 730 entries.

## Afternoon alarm check on a real phone

These are prototype smoke steps. Physical alarm reliability remains unverified. RZ-ROUTE-007 owns the intended-phone verification matrix after the scheduling and playback changes.

- Enable the alarm in Edit. Allow notifications and exact alarm access when requested, returning to the editor after each permission. Save a time a few minutes ahead and set preparation to one minute. Keep alarm volume audible.
- Lock the phone. Open the alarm notification, acknowledge it, then let the preparation window expire. The next alarm calls for a start. Start and check that playback stops. No forced full-screen takeover is used.
- Leave the finished session unconfirmed for one minute. The alarm should return. Submit and confirm that no more prompts arrive. The next alarm is for tomorrow. A skip records an override and does not count as completion.
- Also check reboot, disabled permissions, and alarm delivery while the phone is idle. Playback and lock screen presentation need validation on the intended device. A force stop, muted alarms or OS restrictions can prevent delivery. A stopped or interrupted session is never an automatic success.

## Optional morning receipt

The debug build runs locally by default. This branch contains a prototype Android writer and JavaScript observer. The writer uses the fixed Morning slot and the observer keeps access locked offline. The proposed integration requires an explicitly bound morning occurrence and a verified AlgoRecall consumer. Keep enforcement disabled until RZ-ROUTE-025 through RZ-ROUTE-028 are complete. The following setup describes the prototype test contract.

1. Use a dedicated Firebase project and Realtime Database. Register Android package `za.route.routines` and enable anonymous Authentication. Copy `bridge/firebase_local.example.xml` to `route/src/main/res/values/firebase_local.xml` and set the four client configuration values. Rebuild privately. Never commit local configuration or a service account key.
2. Open Route and note the anonymous phone UID on Today. Prepare a different authenticated reader UID for the laptop. Reinstallation or clearing app data may require pairing again.
3. In a private copy of `bridge/database.rules.json`, substitute those two UIDs. Use only on the dedicated database. Check using the Firebase emulator before deployment. A phone may write a morning receipt. A reader may only read a dated receipt. No exercise names, effort scores, other habits or learning data are uploaded.
4. In the eventual AlgoRecall adapter import `watchMorning` from `bridge/morning_gate.mjs`. Pass a signed-in reader database instance, Firebase modular `ref`, `onValue` and an `onState` callback. Start locked, permit only the selected DSA and SQL practice entry points while `unlocked` is true for today's date, and call the returned cleanup on disposal. Keep unrelated packs and existing lock rules intact. Provide no completion action on the laptop.
5. Test denied reads, offline state, an afternoon session, a valid morning, a page reload and midnight rollover before enabling enforcement. Route retries today's unsynced morning receipt on reopening. The local log is authoritative and the observer is not yet installed in AlgoRecall.

The receipt path is `route_v1/morning/YYYY-MM-DD`. Firebase rules restrict identities and payload shape. An authorised phone is trusted, so this is a personal accountability tool, not proof of exercise.
