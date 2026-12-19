# Route for Android

Route times one configurable routine in two daily slots, each its own obligation. Its records live in a Room database and the earlier prototype's `route_v1` preferences are kept untouched as recovery evidence. The morning has no alarm. The afternoon alarm setting is saved but delivery is paused (see the limitation below). Route (`za.route.routines`) and RouteZAR transport (`com.example.routezar`) install separately and keep separate app data. See [planned Route architecture](../ARCHITECTURE.md#route-proposed-architecture) for Room, alarm recovery and selective prerequisite work.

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

Connected tests run only on an isolated emulator or test install. They create Route's own databases and clear the `route_v1` preferences they seed.

## Try the first session

1. Open **Edit routine & alarm**. Replace the example names and durations. For a quick check, use two five-second exercises with a ten-second rest. Keep at least one priority exercise. Saved changes apply to sessions you start from now. A session that is already prepared or saved keeps the plan it used, and exercise identities survive edits.
2. Open **Morning routine**. Standard uses all exercises, Short halves durations rounded up to whole seconds and Priority uses selected exercises at full length. All three count.
3. Start, pause and resume. Skip a rest. Leave the app and come back. Leaving the foreground stops the timer, and a process restart returns to a stopped session that needs an explicit Resume. Time away earns no credit.
4. Review the measured times. Choose an optional effort score and confirm. A completed timer by itself cannot save a session. The timer measures time, not physical movement.
5. Check History and reopen the app. One entry should remain. A day ends at midnight South African time, when an unfinished session expires. Completed sessions stay local for up to 730 entries.

## Afternoon alarm: temporary limitation until the M2 alarm update

**Route does not currently ring, notify or schedule anything.** The prototype's exact alarm, playback service and notification are retired at the Room cutover (RZ-ROUTE-014) because they wrote to a separate prototype journal and could not be made safe against the new occurrence model without the persistent alarm design in RZ-ROUTE-016 to 019. Delivery was not verified on a physical phone either, so it is not claimed to work.

- The afternoon reminder switch, time and preparation buffer still save in Room and carry over from an earlier version. Today shows "Alarm paused" and an in-app status explains that delivery is paused.
- Open Route and start the afternoon routine yourself. The afternoon is its own obligation. Completing the morning never credits it, and skipping it records an override that is not exercise.
- A stale alarm left by an earlier install is cancelled when Route starts. The retained alarm receiver only cancels that entry. It cannot acknowledge, complete, ring or touch stored data.
- Acknowledging a reminder and completing exercise will stay separate when delivery returns. Physical-phone verification stays under RZ-ROUTE-007.

## Morning receipt (prototype publisher retired)

The prototype Firebase writer is disabled at the cutover. Route signs in to nothing and publishes nothing, so the slot-based receipt can no longer bypass the future selective contract. The bridge rules, observer and fixtures under `bridge/` are kept unchanged as prototype evidence. A receipt will return only through the versioned, explicitly bound contract (RZ-ROUTE-020 to 028), after the AlgoRecall audit and emulator verification.

