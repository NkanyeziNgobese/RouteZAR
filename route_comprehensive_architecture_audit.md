# RouteZAR to Route — comprehensive architecture and product audit

**RZ-ROUTE-AUDIT-001 · 16 December 2026 · Audit of `feature/route-routines`**

## 1. Executive summary

Route is a functional exercise prototype for one person. It has an independently installable Android app, one editable exercise plan, two daily slots, foreground timing and explicit submission. It also has an opt-in afternoon alarm and a sample morning receipt bridge. The local flow is suitable for exploratory use. The afternoon alarm needs lifecycle and device verification before it can serve as an accountability commitment, and the AlgoRecall gate is still an integration proposal.

The highest-impact issues are alarm delivery that can be postponed or lost during reconciliation (F01), stale alarms that can be attributed to the wrong occurrence (F02), notification-only paths with no audible recovery (F03), lost unfinished attempts and missing outcome evidence (F04), and morning receipt reliability and validation gaps (F07–F08). Timer measurement and local recovery also need attention before history can support behavioural analysis (F05–F06).

**Recommendation.** Keep the two app modules for now. First establish stable occurrence identity, durable session outcomes and deterministic timing with tests. Rebuild alarm handling around those identities, then validate it on the intended phone. Enable the selective AlgoRecall gate only after a separate audit of that repository and a verified reader/writer contract. Keep the local exercise flow useful throughout.

## 2. Repository and branch status

| Reference | Full commit |
| --- | --- |
| Local `HEAD`, local `master`, cached `origin/master`, comparison base and merge base | `82925e513dddbfa3958558d51fbdc412f89a36c1` |
| Audited cached `origin/feature/route-routines` | `926665694d7060328df12e7721ba70e842737a22` |
| Latest workflow-tested feature code | `7f5afed73bf066b1f01845622a4b7fb044a45c8a` |

The active checkout was `master`, tracking `origin/master`. `origin` fetches and pushes via `https://github.com/NkanyeziNgobese/RouteZAR.git`, and `origin/HEAD` points to `origin/master`. `.idea/misc.xml` had an existing unstaged edit. No other existing tracked changes or non-ignored untracked files appeared in status. The audit inspected the committed file trees with Git and used an isolated temporary `git archive` snapshot for commands. This avoided registering a worktree in the read-only `.git` directory and preserved the existing checkout. Direct remote access by Git failed under network restrictions. GitHub independently resolved both named refs to the audited SHAs and reported the same merge base, six commits ahead and zero behind, and the same 22-file comparison. The connected Actions query located the feature runs by SHA. [GitHub branch comparison](https://github.com/NkanyeziNgobese/RouteZAR/compare/master...feature/route-routines)

Recent feature history, newest first.

| Commit | Purpose |
| --- | --- |
| `926665694d7060328df12e7721ba70e842737a22` | Record build checks, ownership and remaining device checks. Only four root documents differ from the preceding commit. |
| `7f5afed73bf066b1f01845622a4b7fb044a45c8a` | Rename Activity lifecycle state to avoid a JVM setter collision. |
| `71ecd9c6a4ce9f9cce1cb8f7551d848fd4f593e0` | Checkpoint active intervals and adjust afternoon and Firebase handling. |
| `2c8dee6d04b31f74067efdfa1a6834fcf42aeefb` | Add Route app, guided timer, afternoon alarm and morning bridge. |
| `fd5ffbd735869bc270d9272c99bc17752cb008c4` | Add feature-branch Android workflow. |
| `0b706b2f2f6990525b525b5e6c184d1130b6f986` | Plan the isolated Route implementation. |

Master's recent history includes `82925e5` (retain delayed commute notification work on app open), `cc758e5` (AGP 8.13.2) and `27d06d3` (parameterised JVM tests). Reviewed root instructions and handoff material (`AGENTS.md`, `CLAUDE.md`, `CONTEXT.md`, `PLAN.md`, `DONE_TASKS.md`, `ARCHITECTURE.md`, `BUGS.md`), the Route README, both module build files, root build/settings/catalog/wrapper/daemon configuration and the Actions workflow. The feature notes coexist with single-app wording and some pre-existing transport documentation lags behind the code (F18).

**Full file delta.** 17 additions, five modifications, zero file removals or renames, 1,285 inserted lines and one deleted line. The entire `app/` tree is identical across the comparison.

| Change | Paths |
| --- | --- |
| Added workflow | `.github/workflows/route.yml` |
| Added module configuration and guide | `route/.gitignore`, `route/README.md`, `route/build.gradle.kts`, `route/src/main/AndroidManifest.xml` |
| Added Android implementation | `route/src/main/java/za/route/MainActivity.kt`, `MorningSync.kt`, `Reminders.kt`, `Routine.kt`, `Screens.kt` (all in that directory) |
| Added Android resources and tests | `route/src/main/res/drawable/notification.xml`, `route/src/main/res/drawable/route.xml`, `route/src/test/java/za/route/RoutineTest.kt` |
| Added sample bridge | `route/bridge/database.rules.json`, `route/bridge/firebase_local.example.xml`, `route/bridge/morning_gate.mjs`, `route/bridge/morning_gate.test.mjs` |
| Modified | `settings.gradle.kts` adds `:route`. `ARCHITECTURE.md` and `CONTEXT.md` add Route ownership and status. `DONE_TASKS.md` records RZ-ROUTE-001–006. `PLAN.md` adds the Route focus and pending RZ-ROUTE-007 device/integration smoke test while retaining pending commute work. |

## 3. Original RouteZAR architecture

`:app` is `com.example.routezar` for its namespace and application ID. It is a Compose Material 3 transport app. The Activity hosts screen-key navigation among Home, Settings, Recent Trips, Forecast, Calendar and Diagnostics. `TransportPreferences.kt` owns `transport_prefs`, including balance, fare settings, manual trip and commute history, day-scoped commute progress, calendar annotations and reminder preferences. Balance deltas and matching history updates run in DataStore edits. Manual trips are separate from per-leg commute logging and its compatibility guards. Forecasting and day planning have pure Kotlin logic. `WorkScheduler` and `ReminderWorker` deliver best-effort workday reminders. `LogTripReceiver` delegates guarded manual logging, and `DeductionWorker` is a legacy no-op. The transport Activity cancels legacy automatic work without seeding balance.

The branch adds a second Gradle project, so a full sync or unqualified build can pull Route's extra dependencies. `:app` retains its source, resources, tests, application identity, storage sandbox, permissions, balance and background work paths. The Route APK can coexist with the transport APK. No transport data migration or new balance path exists in the branch. Static isolation is verified by `git diff --exit-code origin/master...origin/feature/route-routines -- app`. A new transport runtime regression run is recorded separately in §14.

## 4. Current Route architecture

| Area | Observed implementation |
| --- | --- |
| Android application | `:route`, package/namespace `za.route`, application ID `za.route.routines`, v0.1.0/code 1. One exported launcher `MainActivity` with `singleTop`. Non-exported `AlarmReceiver` and `RingService`. Backup disabled. No project dependency on `:app`. |
| Shared build | AGP 8.13.2, Kotlin Android and Compose plugins 2.1.0, Compose BOM 2024.09.00, Activity Compose 1.9.3, Gradle wrapper 9.3.1, configured daemon toolchain Java 21. Both apps compile/target API 35, declare minimum API 24, and target Java/Kotlin bytecode 11. |
| Route additions | Kotlin serialization plugin 2.1.0 and JSON 1.7.3. Firebase BOM 33.16.0 resolves Firebase Auth 23.2.1 and Realtime Database 21.0.0. JUnit 4.13.2 for Route JVM tests. Core and coroutine APIs are used via the dependency graph. Firebase configuration is supplied as optional Android resources. |
| State and data flow | `MainActivity.App` observes mutable Compose state from process-wide `Store`. UI actions read the latest journal, invoke or assemble state changes and save through `Store`. Timer effects feed monotonic deltas into `Session.advance`. The alarm receiver also updates the same store. `RingService` reads shared state for eligibility and playback. `MorningSync` runs from the Activity, consults the journal and marks a day synced after server acknowledgement. |
| Navigation and lifecycle | Saveable page strings and variant selection, a conditional screen tree with active session/alarm priority, and a custom Back handler. No Navigation library, ViewModel or injected interfaces. Activity `onStart` refreshes scheduling and `onStop` pauses. The singleton retains state in the process and loads paused checkpoints on reconstruction. |
| Physical boundaries | Exact alarm and playback components, privately configured Firebase and RTDB rules are independent of transport. All application code is in one flat package. No background upload worker, durable event log, Room, DataStore, dependency-injection framework or separate runtime module. |

## 5. Current implementation inventory

| Capability | Location and behaviour |
| --- | --- |
| Schedule and definition | `Routine.kt:7–48` fixes SAST and one shared `Plan`. Default moves are jumping jacks 60s, push-ups 60s, squats 60s, plank 45s and high knees 60s. Rest defaults to 10s, afternoon alarm defaults off at 18:00 with 10-minute preparation. `Screens.kt:149–195` edits names, durations, priority flags, rest, schedule and preparation. |
| Guided attempt | `Routine.kt:54–95` holds interval progress, pause count, actual rest durations and skip count. `MainActivity.kt:83–125,163–192` drives 200ms foreground ticks, transition tones, pause/resume, rest skip, +10s and review. |
| Submission and history | `Routine.kt:97–136` retains up to 730 successful entries and blocks duplicate completion for a slot/day. `Reminders.kt:148–151` retains up to 365 afternoon override timestamps. `Screens.kt:97–135` provides optional effort, review and history. Today has two fixed slot cards and Saved shows the most recent entry. |
| Afternoon enforcement | `Reminders.kt:33–151,161–218` uses one alarm token, one notification and one foreground service. Due → acknowledgement → prep → overdue start reminders. An attempt can lead to completion reminders. Override and submission quiet the service. Tomorrow is scheduled. |
| Cloud bridge | `MorningSync.kt:16–60` writes the current day's eligible confirmed morning receipt. A distinct paired reader is described in `route/README.md:34–44`. `morning_gate.mjs` observes connection and the dated value. Example rules are shipped as a template. |

References in §§6–18 use filenames relative to `route/src/main/java/za/route/` for the five Kotlin source files and relative to `route/bridge/` for bridge files. Line numbers refer to the audited SHA. “Confirmed” means the behaviour follows directly from the code. Runtime and external integration observations are qualified separately.

## 6. Product requirements traceability matrix

| Requirement | Status | Evidence and gap |
| --- | --- | --- |
| Multiple independent habits and routines, including non-exercise types | Missing | `Plan`, `Move` and `Journal` model one exercise plan. The fixed `Slot` enum and UI enumerate two entries. F09. |
| Multiple occurrences of the first habit | Implemented | Two independent slot/day completion guards share one definition. Additional slots or schedules need code/model changes. |
| Independent schedules and configurable accountability/completion policies | Partially implemented | One fixed no-alarm morning and one configurable daily afternoon. Timed confirmation is the only completion kind. Weekday schedules and per-occurrence integration policies are missing. F09. |
| Morning executes on the phone without an alarm | Implemented | Morning `Journal.begin` schedules no alarm and only Route includes execution and confirmation controls. |
| Opening AlgoRecall locks relevant DSA/SQL cards until a valid morning receipt, including completion before opening | Missing | `watchMorning` can observe existing or later receipts and emits a state. The consumer adapter, card selection, queue preservation and real entry points are absent. F15. |
| Afternoon, new habits and unrelated learning cards excluded by default | Partially implemented | `Entry.eligible` and JS filter only morning. The hardcoded `Morning` proxy has no explicit occurrence mapping. New habits and actual card scoping remain to be implemented. F09, F15. |
| Internet dependency with optional, selective integration | Partially implemented | Absent Firebase resources → local mode. Observer requires connection. There is no in-app pairing/enablement control or confirmed live integration. F07–F08, F12, F15. |
| Afternoon alarm, prep and repeat prompt audible in lock screen/idle | Implemented but unverified | `setAlarmClock`, looping alarm MediaPlayer, configurable 1–30 minute preparation, two-minute follow-ups. Device fidelity is unverified. See failure paths F01–F03. |
| Acknowledgement never provides completion credit | Implemented | `Store.acknowledge` moves `Due` to `Prepare` and retains acknowledgement time. Only submit writes an entry. |
| Start early, during prep or late | Partially implemented | Early and prep/overdue Start work in `Journal.begin`. Once `Due`, UI and domain require acknowledgement first. A missed scheduled delivery can leave no overdue state. F01. |
| Unconfirmed review reminder, abandonment, missed day and override | Defective | Review sets a 60s follow-up. Overrides are retained by timestamp, but active afternoon discard is conflated with override and other unfinished attempts vanish. F04. |
| Acknowledgement, reminder counts, start delays and completion delays | Partially implemented | `Entry.prompt` retains acknowledgement and dispatch count for some successful afternoon entries. It does not capture actual audible reminders, original due time or review-ready time. F04, F11. |
| Countdowns, automated exercise/rest transitions, skip, pause/resume, extensions, audible cues | Partially implemented | Controls implemented with monotonic timing and foreground cue, but late ticks can span unseen intervals, and cue and lifecycle fidelity need verification. F05. |
| No arbitrary entered duration and explicit final confirmation | Implemented | Review is reached by timer progression. The form only accepts optional effort. Editing future planned targets and extending an interval are supported. The timer cannot independently observe physical effort. |
| Actual per-exercise evidence, pause/rest/skip evidence, session duration, effort and historical definitions | Partially implemented | Millisecond rest list, skip/pause counts, optional session effort and executed names/targets are stored. Baseline targets, interval timings, interrupted results and causal timestamps are missing. F05, F10–F11. |
| Standard, Short and Priority all count and the selected variant persists | Implemented | Variant stored in `Session`, any valid same-day submitted morning variant qualifies, Priority selection is required on save. |
| Independently configurable alternatives | Missing | Short halves with round up, Priority filters flagged exercises at standard durations. No custom variants or per-variant timing/rest. F10. |
| Longitudinal behavioural metrics | Partially implemented | Positive outcome counts and some session summaries are feasible. Denominators, reminders and uncompleted outcomes are absent or incomplete. §9 and F11. |
| SAST, missed cut-off and travel semantics | Requires product decision | Both clients hardcode the SAST day. Rollover expires attempts. Whether afternoon follows travel, review carries over or a morning cut-off exists is a policy decision. F02, F04, F07. |
| Premium accessible Compose UI | Partially implemented | Existing screens have reusable components and inset protection. Settings, delivery state, accessibility and adaptive layouts are incomplete or unverified. F13, F17. |

## 7. Architecture and separation-of-concerns assessment

The useful seams are the pure `Routine.kt` calculations, named screen composables and a standalone transport app. Preserve those seams while moving decision ownership out of UI and Android component lifecycles. `MainActivity` owns permissions, window flags, a monotonic loop, UI routing, notification quieting, alarm deadline math, session commands and upload initiation. `Store` owns serialization, observable Compose state, day reconciliation, exact-alarm calls, notification channel setup and reminder policy. A UI gesture, system broadcast or Firebase callback can all interleave on the same main thread and change the journal. Serial main-loop execution helps against simultaneous writes, but rules and side effects still have multiple entry points and split updates (F01–F06, F14).

For one person, a single Route Android module with ordinary Kotlin packages is enough. Keep one Activity and use a small screen/ViewModel controller for UI state and typed intents. A pure reducer owns transitions and emits explicit work to a repository, an Android alarm scheduler/playback adapter and a receipt publisher. Construct these in a small application-scoped composition root, with fake clock, scheduler and repository dependencies in tests. The receiver and service translate platform events and return quickly. Workout success is decided in the reducer. Use a single navigation state appropriate to Today, Editor, Active, Review and History. Adopt Navigation only if a real back stack or explicit occurrence deep links justify it. This decomposition supports the existing one-person scope without requiring a DI framework or shared business-logic Gradle modules.

Effective reuse is limited to the Gradle wrapper, catalog, Kotlin/Compose toolchain and lessons from transport. Reuse the transport pattern of a single transactional persistence boundary and deduplication by day and scope. WorkManager reminder semantics fit commuting but cannot serve as an exact ringing scheduler. Transport datastore keys and balance logic have a different lifecycle and should stay with `:app`. A later receipt outbox can use WorkManager for network-constrained retries. [Android work request constraints](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## 8. Domain model assessment

The current shared `Plan` is a sensible seed workout. `Slot` supplies the UI label, daily completion key and access policy. `Entry.eligible` couples every completed `Slot.Morning` exercise to the gate. `Prompt` mixes reminder stage, next deadline, latest acknowledgement and dispatch count. `Session` stores selected move values and a mutable-by-copy working plan. Its `index` is used for both progression and success. History survives subsequent edits to names/rest because sessions store values, but extending a move overwrites its original target within the session. No stable routine, movement, occurrence, attempt, variant-definition or receipt ID exists (F09–F11).

Each proposed record has a specific role in the current requirements.

| Record | Fields and concrete need |
| --- | --- |
| Habit and routine | Stable habit and routine IDs, name and execution kind. Begin with `GuidedIntervals` and add another execution kind only when a second real habit needs it. Keep stable exercise IDs across display-name edits to support progression. |
| Occurrence template and dated occurrence | Template has schedule, zone, reminder policy and optional gate binding. Dated occurrence has stable `(templateId, serviceDate)` identity, original due time, cutoff and outcome. Separates morning and afternoon for the same routine, supports independent scheduling and supplies the analytics denominator. |
| Variant and attempt | Definition has stable variant ID, membership, order, planned durations and rest configuration. Snapshot the selected variant version into each attempt at start, including stable exercise IDs and original targets. Store extensions and measured execution separately. Keep an attempt ID even after abandon or retry. |
| Occurrence transitions and attempt results | Persist outcome plus the small set of timestamps and counters needed to account for scheduling, dispatch, playback start or failure, acknowledgement, start, review readiness, confirmation, interruption and terminal reason. A full event-sourcing framework is unnecessary. |
| Gate binding and outbox | Explicit optional mapping from a prerequisite key to one occurrence template, with approved variant/completion rules. Seed only morning exercise. Write receipt delivery state against the confirmed occurrence ID in the same local transaction. Habits and afternoon templates have no binding by default. |

Keep the initial concession of one active timed attempt on one phone. Concurrent due occurrences still need individually tracked state and a deterministic audio priority. Treat a planned-but-disabled occurrence and an occurrence excused by policy separately when reporting completion rates. Approved variants may all satisfy the same occurrence, with enough retained context to show how.

## 9. Persistence and data integrity assessment

Private SharedPreferences `route_v1` holds two JSON values. `journal` stores definition, date, prompt, history, override timestamps and `syncedDay`. `session` stores the active checkpoint. `next`, `daily` and `minute` are separate SharedPreferences metadata for the one OS alarm. Checkpoint writes occur at transitions or five-second elapsed-bucket boundaries during stable running. Submit places journal replacement and session-key removal in the same `Editor` batch. This avoids a deliberate split between those keys in normal submission. `apply()` updates memory before asynchronous disk persistence, and the Activity renders Saved from that memory. The OS alarm and its metadata are updated independently of journal writes, so crashes or permission changes can leave mismatched scheduling state. Serialization of read-modify-write operations depends on every caller using the same `Store` on the main thread. File writes, decoding errors and schema compatibility have no recovery surface (F06).

Same-day recreation loads checkpoint and pauses it. Configuration recreation ordinarily retains the process singleton, while `onStop` writes a paused checkpoint. After process death or same-day reboot, recovery is limited to the last durable checkpoint. A restored running checkpoint calls `pause()` and increments the pause counter and becomes indistinguishable from a voluntary pause in analytics. A date change clears unfinished attempts and review. Wall time determines day identity and history. `elapsedRealtime()` determines in-process interval deltas. The SAST zone survives a device timezone switch semantically, but `TIME_SET` or inaccurate device time can move the app to an earlier or later SAST date, alter alarm/prep deadlines and clear work. A same-day backward clock edit can produce `end < start`. Monotonic timestamps reset across reboot and need a boot/recovery strategy before reuse. F02, F04–F06.

| Storage option | Fit and cost |
| --- | --- |
| Current SharedPreferences JSON | Few dependencies and an acceptable prototype. Whole journal parsed into memory, rewritten for changes, bounded history silently truncated, no schema version or keyed queries. Split OS side effects still need reconciliation. Harden read/validation, durable commit acknowledgement and idempotency if there is an interim release. |
| DataStore | Good for small independent preferences or a typed small aggregate with sequential transactional updates, surfaced read/write failures, migrations and a defined corruption path. It would improve the current file boundary but still rewrites whole aggregates and cannot do partial record updates or relational queries. Avoid moving the entire journal to DataStore if occurrence histories, metrics and a transactional outbox are imminent. |
| Room | Fits stable IDs, uniquely keyed occurrence/attempt/completion rows, ordered history with filters, and atomic local completion plus outbox. Cost is a schema, migrations, query tests and corruption/retention design. None of those replaces reconciliation with AlarmManager or remote upload. Use one Room database for core Route records. Introduce DataStore only if standalone settings justify it. |

Use a versioned, repeatable import of `route_v1` if the user already has data. Preserve the source until import and read-back succeed, define deterministic legacy IDs, preserve the retained executed plans and timestamps, and explicitly mark unknown baselines and outcomes. Preserve malformed raw input for recovery when possible and present a deliberate restore/reset flow. Test a corrupt journal and a corrupt checkpoint separately, disk-write failure, interrupted import, migration replay, and a crash around commit. Keep a verified backup/export path if the user wants durable history, since `allowBackup=false` and no export currently make uninstall/device loss consequential. Room migrations should be non-destructive by default and backed by migration tests. [Android DataStore guidance](https://developer.android.com/topic/libraries/architecture/datastore), [Room overview](https://developer.android.com/training/data-storage/room)

**Analytics the current journal can support**

| Metric | What the stored data supports |
| --- | --- |
| Completion rate and morning/afternoon consistency | Counts of retained submitted entries by slot/date. A rate needs the expected-occurrence denominator, including disabled, missed and excused days. |
| Standard versus reduced frequency | Variant counts/shares among successful retained entries. No frequency among attempts or inferred avoidance. |
| Duration and intensity progression | Session plan target totals and optional session effort among completions. Changing names have no stable exercise identity. Extensions mutate the baseline, individual actual timing has no evidence and exercise-specific effort is absent. |
| Prep delays, punctuality, early starts, completion delays | Approximate start-to-submit and, when a prompt has acknowledgement, acknowledgement-to-start from wall timestamps. Missing original due, first playback, review-ready time and intended schedule versions prevent trustworthy punctuality and completion-lag metrics. |
| Reminders, overrides, missed and abandoned sessions | Prompt dispatch count on some successes, override timestamp count within retained window. No audible-delivery count, missed denominator or separate abandoned attempts. Trends in dependence on reminders would be biased toward successes. |
| Rest and skipped breaks | Mean recorded rest duration among submitted sessions with rests, and aggregate skipped break counts for those sessions. No per-break skipped flag, pause duration, cause, or evidence for discarded sessions. |

## 10. Alarm reliability assessment

**Lifecycle observed.** `MainActivity.onStart`, permission grant, boot, package replacement, and time/timezone receiver paths call `Store.refresh`. Save operations can also reschedule. `Store.schedule` uses wall-clock `setAlarmClock` with a single explicit immutable broadcast `PendingIntent` (request code 191) and one show-app Activity `PendingIntent`. An enabled setup requires notifications, a non-blocked channel and exact alarm access on versions that require it. `Store.fire` checks cached deadline, permission and today's journal, consumes `next`, sets a prompt and schedules a follow-up before starting `RingService`. Acknowledgement quiets playback and sets `Prepare.at = now + buffer`. A due-but-unacknowledged loop stays Due, and expiry of prep changes the prompt to Start. Both stages schedule a repeat two minutes later. Active running afternoons defer pending prompts by one minute. Running or paused morning attempts defer the afternoon by two minutes without playing audio. Afternoon review moves a Finish prompt to +60s. Paused or review afternoons can be prompted. Submit/override stops service and notification and clears the prompt, then tomorrow replaces the old alarm. The receiver uses app-process state and preferences, so app visibility is independent of scheduled delivery.

**Incident analysis**

| Scenario | Reading of code and platform |
| --- | --- |
| Alarm silently disappears | Confirmed code path. `fire` returns before reconciliation if the single `next` key is missing, appears too far in the future, permission is unavailable, or alarm disabled. Android consumes a one-shot delivery. `schedule` also swallows a permission-race `SecurityException` without exposing degraded state. Without persisted alarm/occurrence identity, startup after the due time and without matching metadata can choose tomorrow with no outcome for today. F01. |
| Reopening postpones an existing alarm | Confirmed scheduling behaviour. Matching overdue same-day daily alarms are rewritten to `now + 1s`. Due follow-ups also clamp to `now + 1s`. Repeated refreshes can move a still-pending delivery. Actual missed or duplicated audio depends on delivery ordering. F01–F02. |
| Alarm rings twice or next alarm replaces an active one | There is only one scheduled operation and one player, so ordinary rescheduling replaces the pending delivery, not an already-playing `MediaPlayer`. Following a previously dispatched broadcast or a clock change, `fire` checks mutable `next`, not the delivery's own identity. It can process a stale delivery as the current due stage, or ignore a consumed one that no longer matches. A player already looping is reused rather than started twice. Follow-up prompts normally repeat by design. No two simultaneous `MediaPlayer` instances were demonstrated. F02. |
| Alarm rings after successful completion or override | The normal same-day path guards `j.handled`, stops playback and schedules tomorrow. `RingService` rechecks state at start and guards `onPrepared` by current player identity. A delayed start can still briefly call `startForeground()` and construct the notification before that check. Generation validation and device race tests are needed. F02–F03. |
| Yesterday interferes with today | `fire` compares the date of the *trigger time* with today's date. If yesterday's prep/repeat trigger is scheduled shortly after midnight, today's journal has no prompt, and the trigger timestamp itself can look like a valid daily alarm. An overnight `Due` can be attributed to today without a scheduled occurrence. A pre-midnight trigger delivered after midnight goes through a different discard path. F02. |
| Acknowledgement satisfies a habit | No success path from acknowledgement. It saves a prep deadline. A deferred morning conflict builds a synthetic `Due` with `rings=0`, so after morning ends the afternoon UI can ask for acknowledgement of a prompt that never rang. F02, F11. |
| Alarm stops without completion | `acknowledge` and Start intentionally silence audio and rely on subsequent deadlines. The service is `START_NOT_STICKY`, so if the process dies it does not independently restart. The 150-second watchdog bounds audio until the next successful dispatch. Consecutive two-minute starts normally refresh it. With a missed next delivery, permission loss, process kill, or playback failure the obligation can remain open without audio. The watchdog uses Handler uptime, and sleep can delay callback execution. F01, F03. |
| Active exercise interrupted | Active, unpaused afternoon attempts defer under the usual stored Finish prompt. Morning attempts defer the alarm even when paused. Paused afternoon attempts can ring and can be resumed manually. A meal/call/overlay or reordered platform delivery still needs a device-level race test. With multiple future habits, track overlapping obligations independently. F02, F05, F09. |
| Notification without audible playback | Confirmed failure design. FGS start exception falls back to a notification on a silent channel. Media initialization failure leaves the already-posted foreground notification. Asynchronous errors and focus loss are unhandled. High channel importance alone does not provide a ringtone. Channel/lock-screen settings, DND, alarm volume and route make actual audibility device-dependent. F03. |

**Android platform constraints.** `setAlarmClock` is an appropriate exact, wake-capable API and can fire through Doze. Stock behaviour and vendor policies still need locked-device tests. Fresh installs on recent versions can lack exact-alarm access, and revocation cancels scheduled exact alarms. On release/regrant reconcile from durable policy and log when alarm delivery is disabled. `POST_NOTIFICATIONS` is separate from permission to start a foreground service. When notification permission is denied, Android can expose an FGS in Task Manager without showing its normal notification in the drawer. The code elects to cancel alarms if the action UI cannot be reached through notifications. Expose that explicitly, including blocked channels and pending/last-delivered status. Avoid using recurring WorkManager or a routine battery-exemption request as a substitute for the correct exact-alarm lifecycle. [Android alarm scheduling](https://developer.android.com/develop/background-work/services/alarms), [AlarmManager API](https://developer.android.com/reference/android/app/AlarmManager), [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby), [Notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission)

The manifest declares the `mediaPlayback` FGS type and its permission. A user-requested exact alarm is a documented background-start exception. Android 15 restricts direct `BOOT_COMPLETED` starts of media-playback foreground services. Route's boot path schedules a later alarm rather than directly invoking playback. `BOOT_COMPLETED` handles ordinary post-unlock recovery. The receiver has no direct-boot declaration, `LOCKED_BOOT_COMPLETED` action or device-protected state, so an alarm due before first unlock after reboot is unsupported. Distinguish a swipe from Recents, Android's FGS Task Manager stop, process death and Settings Force stop. In Android 15 the stopped state cancels app pending intents, and rearming needs a user-mediated exit from that state. Verify on the actual OEM under default and restricted battery settings. [Background foreground-service restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), [Android 15 FGS changes](https://developer.android.com/about/versions/15/changes/foreground-service-types), [Direct Boot](https://developer.android.com/privacy-and-security/direct-boot), [FGS Task Manager stop](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping), [Android 15 stopped-state changes](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state)

The sound uses `USAGE_ALARM`, a partial wake lock and looping playback of the system alarm URI, with no audio-focus request, focus-loss handling or async error handling. Android 15 targets must be the top app or in a foreground service when requesting focus. Consider requesting transient focus from the playback service when appropriate and surface degraded audio when denied or unavailable. Separate alarm sound from exercise cue policy. Provide notification actions bound to the occurrence, explicit lock-screen visibility, and a settings/diagnostic path. Full-screen intents are absent. Keep that behaviour unless the owner requires it and the app is eligible for the Android 14+ special access. A long-running audible alarm, repeat cadence and power/interrupt behaviour should be measured on the intended phone. [Audio focus](https://developer.android.com/media/optimize/audio-focus), [Android 14 full-screen intent changes](https://developer.android.com/about/versions/14/behavior-changes-14#secure-fsi), [PendingIntent identity](https://developer.android.com/reference/android/app/PendingIntent), [Handler time base](https://developer.android.com/reference/android/os/Handler)

## 11. Timer and session state machine assessment

The implementation has two coupled tracks. The journal stores `Prompt.Signal` and a session flags/index tuple. An OS alarm can be scheduled without a prompt. Ringing is a playback side effect rather than a durable state. Acknowledged is `ack` plus the transition to `Prepare`. `Start` represents preparation overdue. `Finish` can coexist with a timed attempt, pause, or review. Completed is a successful entry. Overridden is an afternoon timestamp. Missed, abandoned, interrupted and recovered have no distinct durable state, although restored checkpoints pause. Rollover clears active and prompt silently. A session can run while an afternoon prompt is deferred.

### Current implementation

```mermaid
stateDiagram-v2
    state "Afternoon reminder track" as Reminder {
        [*] --> Scheduled: enabled and access granted
        Scheduled --> Due: receiver handles daily trigger
        Due --> Due: redispatch and loop playback
        Due --> Preparing: acknowledge and quiet
        Preparing --> Overdue: preparation deadline and ring
        Overdue --> Overdue: redispatch and ring
        Scheduled --> FinishPrompt: early afternoon start
        Preparing --> FinishPrompt: start during prep
        Overdue --> FinishPrompt: start late
        FinishPrompt --> FinishPrompt: defer while running or ring during pause/review
        FinishPrompt --> Scheduled: submit and quiet, tomorrow
        Due --> Scheduled: override and quiet, tomorrow
        Overdue --> Scheduled: override and quiet, tomorrow
        Preparing --> Scheduled: override and quiet, tomorrow
        FinishPrompt --> Scheduled: override and quiet, tomorrow
        Due --> Scheduled: rollover clears prompt on refresh
        FinishPrompt --> Scheduled: rollover clears prompt on refresh
    }
    state "Guided attempt track" as Attempt {
        [*] --> Ready
        Ready --> Exercising: begin valid slot and variant
        Exercising --> Exercising: next move with zero rest
        Exercising --> Resting: timed interval ends
        Resting --> Exercising: rest ends or skip
        Exercising --> Paused: pause, stop or restore checkpoint
        Resting --> Paused: pause, stop or restore checkpoint
        Paused --> Exercising: resume exercise
        Paused --> Resting: resume rest
        Exercising --> Review: final interval finishes
        Review --> Completed: explicit same-day confirm
        Exercising --> Ready: discard/override or day changes
        Resting --> Ready: discard/override or day changes
        Paused --> Ready: discard/override or day changes
        Review --> Ready: discard/override or day changes
    }
```

The alarm-off path has the same attempt track. After restart a checkpoint already in Review remains in Review. Any date change can invalidate any active reminder stage, including prep/overdue, and may produce the stale-alarm case in F02. Preview and Saved are UI-only states.

### Recommended state machine

```mermaid
stateDiagram-v2
    state "Dated occurrence" as Occurrence {
        [*] --> Scheduled
        Scheduled --> Due: scheduled instant reached
        Due --> Preparing: acknowledge and save deadline
        Preparing --> Overdue: deadline reached
        Due --> Due: valid repeat dispatch
        Overdue --> Overdue: valid repeat dispatch
        Scheduled --> InProgress: early start
        Due --> InProgress: start if policy allows
        Preparing --> InProgress: start before deadline
        Overdue --> InProgress: late start
        InProgress --> AwaitingConfirmation: eligible attempt reaches review
        AwaitingConfirmation --> Completed: submit once and enqueue eligible receipt
        InProgress --> Due: abandoned attempt and retry allowed
        AwaitingConfirmation --> Due: discarded review and retry allowed
        Scheduled --> Missed: eligible window closes with no start
        Due --> Missed: eligible window closes
        Preparing --> Missed: eligible window closes
        Overdue --> Missed: eligible window closes
        InProgress --> Missed: expiry policy closes incomplete obligation
        AwaitingConfirmation --> Missed: confirmation cut-off expires
        Due --> Overridden: explicit excusal
        Preparing --> Overridden: explicit excusal
        Overdue --> Overridden: explicit excusal
        InProgress --> Overridden: explicit excusal and attempt recorded
        AwaitingConfirmation --> Overridden: explicit excusal and attempt recorded
    }
    state "Attempt" as TimedAttempt {
        [*] --> Work
        Work --> Work: next move with zero rest
        Work --> Rest: planned interval reaches boundary
        Rest --> Work: rest ends or skip is recorded
        Work --> Paused: user pauses
        Rest --> Paused: user pauses
        Work --> Interrupted: lifecycle or recovery policy pauses
        Rest --> Interrupted: lifecycle or recovery policy pauses
        Interrupted --> Paused: recover last safe checkpoint
        Paused --> Work: resume work
        Paused --> Rest: resume rest
        Work --> ReviewReady: last interval accounted for
        ReviewReady --> Submitted: explicit confirmation accepted
        Work --> Abandoned: end attempt
        Rest --> Abandoned: end attempt
        Paused --> Abandoned: end attempt or expiry
        Interrupted --> Abandoned: expired recovery
        ReviewReady --> Abandoned: discard review or expiry
    }
```

Ringing is a projection of the active delivery token and an acknowledged playback outcome. Record acknowledgement, dispatch, pause reason, transition cue, recovery, override and playback failure as facts. Derive due/overdue flags from the persisted deadline as needed, independent of when the process runs. Every command and OS delivery carries the expected occurrence/attempt ID and, where valid, a generation. A late or duplicate event becomes a no-op, while audit facts are keyed for deduplication. A retry after abandon keeps the existing occurrence and creates a new attempt. Any approved same-occurrence variant can proceed to review and submit.

**Timing behaviours.** The reducer uses `SystemClock.elapsedRealtime()` deltas (monotonic since boot, including sleep), so the normal 200ms callback cadence does not compound drift. `Session.advance` spends a delayed delta across intervals and caps each at its target. A long UI stall can complete an exercise, rest and subsequent move without presenting the boundaries, then the Activity emits at most one cue. Pausing, skipping, extending or stopping between ticks does not first settle the elapsed interval through the action timestamp, so up to one nominal tick can be lost or misallocated, with bigger loss during a stall. `onStop` pauses background and many lock/call flows. Rotation pauses on stop. A call or overlay that leaves the Activity started may keep counting. Keep-screen-on is applied while actively running and provides no process or focus guarantee. The work total reconstructs target time from completed indices and current elapsed time, so at review equality with the target is expected regardless of whether the UI showed every step. Define a single transition clock, settle each action, and treat suspicious/unpresented elapsed spans as interrupted or bounded pending explicit recovery. Use separate wall instants for historical timestamps and monotonic durations for prep/session timing within a boot. [Android SystemClock](https://developer.android.com/reference/android/os/SystemClock)

| Time or result | What survives in a submitted entry today |
| --- | --- |
| Original planned exercise time | Selected move targets at start are initially copied. Extensions overwrite the associated working target. The immutable baseline is lost for extended moves. |
| Actual exercise time | Current interval elapsed appears in a checkpoint. At review, individual work durations are reconstructed from the final targets and the index. There are no measured per-move start/end or exposure records. |
| Paused time | Count including lifecycle/restored pauses. No duration, timestamp or cause. |
| Rest and skips | Stored `restSeconds` is the configured target. `rests` stores actual accounted milliseconds per finished or skipped rest and `skips` is an aggregate. A skipped rest's partial time survives, but the skipped flag is not associated with a specific rest entry. |
| Total session time | `Session.total` is final exercise target seconds alone. Start and submission wall times can approximate an elapsed span that includes pauses and review delay, subject to clock changes. No separately recorded review-ready time or reliable work/rest/pause/wait breakdown. |
| Exercise extension and terminal results | No extension event or original value. Completion is inferred by reached index and explicit session confirmation. Abandoned moves, even already finished intervals in a discarded attempt, are absent from history. |

Repeated Submit is guarded by current active start, review, date and slot/day. Old UI callbacks generally become harmless after `active` is cleared. Rest skip checks the state. Rapid Pause toggles and Extend taps still operate on current mutable state, with no action IDs or settled timestamps. A rejected submit can leave Review on screen with no error until a refresh clears it. Device, fake-clock and lifecycle tests should cover pause in a rest, change orientation, Home, lock, split screen, calls, delayed ticks, double actions, same-day process death/reboot, midnight, and two overlapping scheduled reminders. No automatic replay should grant exercise credit.

## 12. Firebase and AlgoRecall integration assessment

| Boundary | Present behaviour and consequence |
| --- | --- |
| Configuration and pairing | Optional `google_app_id`, `google_api_key`, database URL and project ID in ignored local resources. Firebase initialises the default app from resources. Route anonymously signs in and exposes its UID in Today before a receipt. README calls for a separate authenticated laptop UID and a dedicated project. No pairing UI, revocation workflow or reader implementation. App data reset can require re-pairing. |
| Writer and receipt | App writes `route_v1/morning/YYYY-MM-DD` with `slot`, `date`, `complete`, `seconds` and `variant`. Only a confirmed same-day Morning `Entry` can reach the writer. No other habit or learning data is published by this code. Durations and variant are still more exercise detail than a lock needs. |
| Reader/writer separation | Root deny rules plus paired child ACLs. If deployed as described with *distinct* authenticated UIDs and ordinary client privileges, the reader cannot create or edit a receipt. The observer contains no write or learning-state API. No rules were deployed or evaluated here. A trusted writer can create/replace receipts under the template. Client timing does not attest to actual exercise. |
| Receipt validity and retries | Rules require the expected fields and reject extra fields, but only validate day shape and date/path equality and allow rewrites. The seconds type is a number in rules and a positive integer in JS. JS rejects a mismatched date and unsupported variants and gates on a connection. It lacks a server acceptance time, stable attempt/occurrence binding and schema version. The same path makes identical retries converge. Different writes can replace the value. An old queued write can be accepted after its day, while a stale or future key cannot unlock the reader's currently computed day unless its client day later matches that key. F07. |
| Offline and reconnect | No configured SDK persistence, durable outbox or worker. The local confirmed entry remains. Foreground effects or Check sync retry today's entry. An in-process SDK queue can reconnect. A process restart after midnight cannot select the previous receipt for retry. `busy` lives in an Activity-owned `MorningSync`, so recreation can initiate another same-path send and callbacks can outlive the visible Activity. The JS observer retains the last value while disconnected, shows locked while disconnected, and can republish that value when connected before a fresh value/authorization result. It subscribes to connection changes, polls for SAST date change, checks on focus and provides cleanup. A fake-listener test simulates transitions. Fresh server reads, security-rule changes and browser sleep are unverified. F08, F12. |

For one receipt per prerequisite/day and a read-only live consumer, Realtime Database has a simple path subscription and appropriate rule boundaries. Firestore would offer useful document queries and index support if shared multi-user, multi-habit query needs emerge. It adds design and migration cost without solving selective identity, trust or expiry. Keep practice history, progress, queues and overrides local to AlgoRecall. Bind a minimal receipt to version, prerequisite key, occurrence key/day, confirmed fact and a server-verifiable acceptance timestamp. Keep exercise duration, names and effort local. Make valid repeats idempotent, reject mismatched or future/expired windows and permit only intended prerequisite keys for that paired identity. Enforce the acceptance window against server time with emulator-verified rules or a small trusted writer endpoint if rules cannot express the chosen day policy cleanly. Define how retries behave at expiry and record pending, synced, retryable, permanent failure and expired locally. `WorkManager` can deliver durable retries when connected after local commit. A foreground send can preserve low latency. Require explicit pairing/enablement and re-authentication support. Test accidental same-UID pairing, distinct writer/reader permissions, unrelated UID denial, day boundaries and least-privilege reads using Firebase Emulator Suite. [Firebase database comparison](https://firebase.google.com/docs/database/rtdb-vs-firestore), [Android offline behaviour](https://firebase.google.com/docs/database/android/offline-capabilities), [Web read and write semantics](https://firebase.google.com/docs/database/web/read-and-write), [Security Rules conditions](https://firebase.google.com/docs/database/security/rules-conditions), [Rules emulator setup](https://firebase.google.com/docs/rules/emulator-setup)

**Separate AlgoRecall audit needed.** The repository was not found at the checked local locations or by connected repository lookup/search. Obtain the actual repository and its instructions, stack and sign-in storage model, all practice entry points (DSA and SQL card eligibility, deep links, keyboard flows and review queues), current local data persistence and scheduler, existing lock rules and precedence, exact list of affected cards, reload and session behaviour, browser/background connectivity, and available tests. Inspect where a waiting state can be subscribed and disposed without mutating progress. Test precompleted morning before launch, completion while waiting, relevant card unlock only, disconnection and rollover, and explicit assurance that no laptop Start/Finish or manual-duration action exists. No claim is made about AlgoRecall's current source or persistence implementation.

## 13. UI and UX assessment

Today, plan/variant selection, editor, due/acknowledge, preparation, overdue start, interval, rest, paused, review, Saved and history exist. A full-width primary button and timer hierarchy clearly separate exercise and review. `Tile`, `Title`, `Note`, `Primary` and `PairLine` provide a starting component vocabulary. Inset-aware and IME padding and vertical scrolling are present in `MainActivity.kt:151–154`. The temporary dark palette is consistently recognisable. There is no adaptive light theme or named typography, shape and semantic colour system beyond a few fixed values. The native `TimePickerDialog`, dark Compose surfaces and launcher activity theme need to be checked together. [Compose insets](https://developer.android.com/develop/ui/compose/system/insets)

The setup flow combines workout edit, priority controls and permissions. Progress is mainly history cards. A prompt takes over the foreground page when no session is active, while a current session takes precedence. Distinct alarm delivery/disabled/failure diagnostics, notification actions, review pending after recovery, missed/abandoned/interrupted outcome states, independent habit/occurrence and variant editors, explicit opt-in integration/pairing status and history filters are missing. Separate skip an obligation from abandon an attempt. Provide status that distinguishes local save, morning receipt pending, exported/accepted and upload or permissions failure.

Accessibility and device fit need validation. `Stepper` minus/plus lack exercise-specific spoken actions and priority text is separate from the checkbox hit target. The custom timer Canvas is visual, the countdown is textual but unlabelled as a stable timed status, and there is no purposeful announcement on phase boundaries. Avoid announcing every second. At large fonts the fixed 242dp timer, large title and dense rows may push important actions below the fold or wrap poorly on narrow screens. Full-width primary actions aid one-handed usage but scroll position and secondary hit targets vary. The editor's remembered draft survives recomposition only. Settings round trips that recreate the Activity can discard work. Test TalkBack, font/display scaling, contrast (including disabled and accent states), 48dp touch targets, single-hand reach, gesture/three-button bars, IME, small screens and system light/dark. F13, F17. A small, consistent, restrained visual system fits the stated Apple-inspired simplicity while retaining Android system interactions.

## 14. Testing and verification results

### Commands and execution environment

The Git checks ran in the existing checkout. The build and Node checks used the archive of audited SHA `9266656…` with temporary Gradle state. Windows reported OpenJDK 21.0.4 and Node `v22.20.0`. Android SDK platforms `android-35` and `android-36.1` were present. `adb devices -l` returned an empty list and `emulator.exe -list-avds` returned no entries. The Android SDK tools were invoked by absolute path beneath `%LOCALAPPDATA%\Android\Sdk`. Instrumentation, UI smoke testing and physical alarm/audio tests were skipped. No APK was installed and no Firebase project was modified.

```powershell
git status --short --branch
git status --short --untracked-files=all
git branch -avv
git remote -v
git worktree list
git log -10 --oneline --all --decorate
git log --format='%H %s' origin/master..origin/feature/route-routines
git rev-parse HEAD origin/master origin/feature/route-routines
git merge-base origin/master origin/feature/route-routines
git diff --name-status origin/master...origin/feature/route-routines
git diff --stat origin/master...origin/feature/route-routines
git diff --exit-code origin/master...origin/feature/route-routines -- app
git diff 7f5afed73bf066b1f01845622a4b7fb044a45c8a..926665694d7060328df12e7721ba70e842737a22 --stat
git ls-remote --heads origin master feature/route-routines
git archive --format=zip --output=$auditZip origin/feature/route-routines
Expand-Archive -LiteralPath $auditZip -DestinationPath (Join-Path $auditRoot 'source')
java -version
node --version
& (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe') devices -l
& (Join-Path $env:LOCALAPPDATA 'Android/Sdk/emulator/emulator.exe') -list-avds
gh run list --repo NkanyeziNgobese/RouteZAR --workflow route.yml --branch feature/route-routines --limit 5 --json databaseId,headSha,status,conclusion,url,createdAt
node --test route/bridge/morning_gate.test.mjs
.\gradlew.bat projects :route:testDebugUnitTest :route:assembleDebug :route:lintDebug --no-daemon
& $wrapper projects :route:testDebugUnitTest :route:assembleDebug :route:lintDebug --offline --no-daemon
& $wrapper projects :route:testDebugUnitTest :route:assembleDebug :route:lintDebug --no-daemon --stacktrace
& $wrapper :app:testDebugUnitTest --offline --no-daemon
& $wrapper :route:dependencyInsight --dependency androidx.fragment --configuration debugRuntimeClasspath --offline --no-daemon
```

`$auditZip` was the snapshot ZIP under a unique temporary directory `$auditRoot`. `$wrapper` pointed to the existing Gradle 9.3.1 `bin/gradle.bat`. For the cached launcher attempts `GRADLE_USER_HOME` pointed to the temporary audit cache seeded with local `modules-2` files and `ANDROID_HOME` to the local SDK. GitHub read-only connector calls compared the two named refs, inspected run metadata and job logs by commit/run ID, and searched for AlgoRecall. Direct shell Git/GitHub access failed with a socket error. The connector supplied the CI evidence. Git warned about inaccessible `~/.config/git/ignore`. The existing `.idea/misc.xml` diff was checked separately.

### Test inventory and outcomes

| Check | Discovered coverage | Result |
| --- | --- | --- |
| Route JavaScript on audited SHA | 5 tests covering SAST midnight, approved variants, invalid/stale/future/unrelated values, connection/rollover/listener cleanup, and rules JSON shape/UID placeholders. | **5 passed, 0 failed, 0 skipped.** UID test inspects text. Mocked listeners do not exercise Firebase Auth, rule evaluation, caching or real reconnection. |
| Route Android JVM suite | 7 JUnit 4 methods in `RoutineTest` covering intervals and breaks, premature/duplicate submission, afternoon receipt exclusion, variants/JSON checkpoints, alarm eligibility, zero-rest and partial attempts, and calendar/override boundaries. | **7 passed, 0 failed, 0 skipped** locally, confirmed by the JUnit XML. Latest code CI also completed `:route:testDebugUnitTest`. |
| Android configuration and debug assembly | `projects` lists both modules. `:route:assembleDebug` validates the manifest, compiles and packages the app. | **Both succeeded locally** on the audited SHA. Verified the APK output in the isolated snapshot. CI also assembled debug and uploaded `route-debug`. |
| Android lint | `:route:lintDebug` analysed Android source, resources and JVM-test models. | **Failed with 1 error and 18 warnings.** `InvalidFragmentVersionForActivityResult` at `MainActivity.kt:35` prevents a clean lint run. CI does not include lint. |
| Route Android runtime | No `route/src/androidTest` or Compose UI test suite. No Firebase emulator rules assertions or live test in the repo. | 0 executed. No Android device or configured AVD was available. No production Firebase or AlgoRecall data touched. |
| Original transport module | Eight JVM test classes cover day keys, fare JSON, forecasting, manual trip validation/history and a sample test. Android suites contain 35 `TransportPreferencesTest` tests and one sample test. | **82 passed, 0 failed, 0 skipped**, confirmed by JUnit XML from `:app:testDebugUnitTest` on the feature snapshot. Transport instrumentation was skipped. |

The first local wrapper run failed downloading Gradle 9.3.1 (`SocketException: Permission denied: getsockopt`). The cached launcher in the restricted sandbox then failed in `GeneratedClassCompilationException: Unable to compile generated classes` before tasks ran. The permitted retry outside that sandbox in the same isolated audit snapshot reached all four requested tasks. The aggregate command exited 1 because only lint failed. Android debug assembly reported an unstripped `libandroidx.graphics.path.so` packaged as is. No application source, configuration or tracked build files were edited to run the checks.

Lint's blocking error points to `MainActivity.registerForActivityResult(RequestPermission())` and requests Fragment 1.3.0 or newer. `:route:dependencyInsight` confirmed runtime selection of `androidx.fragment:fragment:1.1.0` via Google Play Services Basement 18.4.0, which is pulled in by Firebase Auth and Realtime Database. Route directly extends `ComponentActivity`, which provides the documented API. This verifies the lint and dependency mismatch. Runtime permission callback behaviour still needs device verification. Check compatible dependency alignment and re-run lint before changing the request flow. The 18 warnings comprised six `UseKtx`, four `UseTomlInstead`, two `GradleDependency`, two `NewerVersionAvailable` and one each of `OldTargetApi`, `DataExtractionRules`, `ObsoleteSdkInt` and `StaticFieldLeak`. `Store.get` passes `applicationContext`, so the static-field diagnostic alone cannot establish an Activity leak. The exact-alarm API-level guard remains necessary on older devices unless a coverage check proves otherwise. `allowBackup=false` expresses a backup opt-out, and Android 12+ device-to-device transfer policy can depend on the device manufacturer. Route has no explicit `dataExtractionRules` or export. [AndroidX ComponentActivity API](https://developer.android.com/reference/androidx/activity/ComponentActivity), [Android Auto Backup behaviour](https://developer.android.com/identity/data/autobackup)

### GitHub Actions evidence

`.github/workflows/route.yml:1–26` is push-only for `feature/route-routines`, filtered to `route/**`, its own file and `settings.gradle.kts`. Ubuntu runs `node --test route/bridge/*.test.mjs` followed by `bash gradlew :route:testDebugUnitTest :route:assembleDebug --no-daemon` and uploads a seven-day debug APK. `actions/setup-java` exports Temurin 17. The repository daemon toolchain asks for Java 21. These settings describe separate JVM layers. Current docs only mention JDK 17 and do not explain the daemon requirement. A docs-only feature tip generated no relevant push run. Code/build/workflow content on the tip matches the successful `7f5afed…` snapshot. Both modules emitted deprecated `kotlinOptions` warnings, and Gradle reported deprecated features incompatible with Gradle 10. Successful JVM compilation traces do not verify device behaviour.

| CI head | Run | Result |
| --- | --- | --- |
| `9266656` | No push run returned for head | Four root docs changed from green code commit. |
| `7f5afed` | [49790437144](https://github.com/NkanyeziNgobese/RouteZAR/actions/runs/49790437144) | Completed successfully, Node 5 tests, Route JVM task and debug assembly, APK upload. |
| `71ecd9c` | [49790292975](https://github.com/NkanyeziNgobese/RouteZAR/actions/runs/49790292975) | Kotlin compile failed with `setVisible(Z)V` accidental override. |
| `2c8dee6` | [49789793520](https://github.com/NkanyeziNgobese/RouteZAR/actions/runs/49789793520) | Same Kotlin compile error. |
| `fd5ffbd` | [49789466567](https://github.com/NkanyeziNgobese/RouteZAR/actions/runs/49789466567) | `:route:testDebugUnitTest` could not resolve before the module was added. |

**Coverage priorities.** Add pure transition and fake-clock tests for alarm generations, missed delivery, recovery, interruption, invalid transitions and overlaps. Add repository and migration tests for durable commits, duplicates, failures and outbox delivery. Use Android runtime tests for permissions and lifecycle, and Compose tests for confirmation, editor recovery and accessibility. Verify Firebase in the emulator with distinct UIDs and day constraints, and test the AlgoRecall contract in its own repo. The physical-device matrix is in §22.

## 15. Confirmed defects

Counts are unique across §§15–18. **P0 0 · P1 8 · P2 8 · P3 2 · Total 18.** P0 denotes critical correctness or data integrity, P1 high-impact reliability/core functionality, P2 an important maintainability or feature gap, and P3 lower-priority polish. Associated platform behaviour is identified as conditional where applicable.

| ID · severity · category | Source and concrete evidence | User impact | Resolution and verification |
| --- | --- | --- | --- |
| F01 · P1 · Alarm reconciliation | `Reminders.kt:45–47,67–108` `permissions`, `refresh`, `schedule`, `fire` and `Routine.kt:38–46` `Plan.nextAlarm`. `fire` can return without scheduling, `schedule` catches a permission race without status, and a matching overdue token is always set to new `now + 1s`. A missing metadata key after due can make scheduling choose tomorrow. | A due alarm can move on repeated opens or disappear with today's obligation still open. Permission/reboot gaps are indistinguishable from a valid setup in some paths. | Persist the due occurrence separately from scheduling success. Reconcile on app start, boot, permission and time changes by armed generation and deadline. Record blocked delivery. Test refresh at and after deadline, disabled/regranted access, stale/missing metadata, reboot before/after due, and process kill. |
| F02 · P1 · Alarm identity and day rollover | `Reminders.kt:33–34,82–128,161–165` `pending`, `schedule`, `fire`, `AlarmReceiver` and `Routine.kt:109–114` `Journal.today`. One fixed `PendingIntent` with no occurrence/generation. Due validation uses the day of its trigger, which can differ from the originating obligation. A deferral during Morning is represented as a synthetic Due prompt. | An old prep/follow-up scheduled just after midnight can appear as today's alarm. Mutable metadata can cause stale deliveries to be processed as a new alarm or dropped. A false “Acknowledge” screen may appear after a morning conflict. | Carry dated occurrence ID, stage and generation in identity. Reconcile and reject superseded work and represent conflicts/deadlines directly. Verify duplicate/reordered delivery, cross-midnight prep/review, completion versus broadcast, and two due occurrences. |
| F03 · P1 · Audible alarm recovery | `Reminders.kt:40–42,126–131,168–210` `reminder`, `RingService.onStartCommand`. The channel is silent. FGS launch error falls back to a notification. `MediaPlayer` async playback error and focus are unhandled. The watchdog stops the `START_NOT_STICKY` service. | An ongoing alarm notification can exist with no audible cue and no indication of failure. A killed or orphaned service relies on the next successful dispatch. | Record playback result, qualify foreground service state before publishing, handle audio/focus errors and expose failover or recovery action. Test null/broken default tone, denied FGS start, silent volume, calls, DND, Bluetooth and killed process. |
| F04 · P1 · Lost outcomes and attempts | `Routine.kt:103–110,129–135` `Journal.today/submit`, `MainActivity.kt:99–108,138–149` timer rollover/discard and `Reminders.kt:148–151` `overrideToday`. Rollover clears active/review without history. Morning discard removes the attempt. Afternoon abandon leaves only an override timestamp. | An unfinished or fully timed but unconfirmed session may vanish, leaving no trustworthy missed/abandoned history or actionable review recovery. | Persist attempt and dated obligation independently, choose cutoff and retry semantics, and write terminal reasons. Test abandoning early/paused/in review, device death/reopen at midnight, never started, and override without completion. |
| F05 · P1 · Timer evidence and lifecycle | `Routine.kt:62–94` `Session.advance/skipRest/extend/pause` and `MainActivity.kt:56–67,99–122,174–191` timer loop and commands. Late deltas traverse multiple intervals with at most one cue. Buttons and lifecycle actions do not settle progress through the action instant. Target totals stand in for completed intervals. | A stall can credit steps the user was never prompted to perform. Skip/pause timing loses or misassigns elapsed time. Review implies measured time stronger than current evidence. | Settle command events against a monotonic clock, define interruption/stall policy and record distinct per-interval results. Verify stalls spanning multiple boundaries, rapid actions, rotation, background, screen lock and calls. |
| F06 · P1 · Local durability and decoding | `Reminders.kt:22–39,49–64,90–97,100–108` `Store` constructor/save/schedule/fire`. JSON decoding lacks recovery and schema validation, in-memory update precedes async persistence, and alarm metadata is independent of journal commit. `MainActivity.kt:163–170` shows Saved immediately after save returns. | Invalid records can block both app and receiver. A crash, I/O error or alarm/metadata divergence can lose a confirmed record, orphan a checkpoint or lose the next obligation. Actual power-loss frequency is unknown. | Report committed outcomes only after durable success. Preserve corrupt data and isolate a bad checkpoint. Migrate stably keyed history and treat alarm installation as a reconciled side effect. Inject corrupt/incompatible JSON, write failure, process death before/after commit, duplicate submit and interrupted migration. |
| F07 · P1 · Receipt identity, time and validation | `MorningSync.kt:32–59` `connect`, `Routine.kt:98–101,114` `Entry.eligible`/`Journal.receipt`, `database.rules.json:7–16` and `morning_gate.mjs:7–16` `accepts`/`watchMorning`. The date is validated against path and shape only. The paired writer can replace a dated value. Rules accept fractional seconds that the reader rejects. | A delayed or clock-skewed write can land in an invalid day and become eligible later on a matching client date. The template cannot distinguish two origins behind one date, and competing writes have no canonical record. | Scope receipt to one explicit prerequisite occurrence, use trusted time and matching validation, allow exact idempotent retries with immutable semantics, and minimise payload. Verify with emulator identities, repeated writes, stale/future/invalid dates and precompleted-today reads. |
| F08 · P1 · Offline receipt recovery | `MorningSync.kt:14–29,32–60` `busy`/`connect`, `MainActivity.kt:40,124–126,254–256` and `Routine.kt:109–114` `today`/`receipt`. Retry is foreground plus volatile SDK state and current-day recomputation. The journal has just `syncedDay`. | A locally confirmed morning can leave AlgoRecall locked through process death/offline recovery, without a durable delivery/expiry history. Recreation also permits overlapping sends. | Commit an outbox with completion, deliver via a single retryable process-level publisher, expose pending/retryable/failed/expired, and define the cutoff. Verify offline confirmation, process kill, reconnect before/after cutoff, duplicate network acknowledgement and reinstall/UID change. |

## 16. Potential risks

| ID · severity · category | Source and concrete evidence | User impact | Resolution and verification |
| --- | --- | --- | --- |
| F12 · P2 · Reader freshness and pairing | `morning_gate.mjs:12–43` `watchMorning` keeps `receipt` upon disconnect and can republish on a connection callback. `morning_gate.test.mjs:18–42` exercises mocks only. `route/README.md:38–42` is a manual UID-substitution process. | Reconnect can momentarily act on cached data before server value/permission refresh, depending on event ordering. A mismatched or rotated account can keep practice locked indefinitely. | Gate on validated same-day grant and define cache/revocation policy, expose pairing and re-pairing status, keep identities distinct. Verify permission denial after reconnect, browser sleep/day change, wrong accounts, rapid reopen and cleanup with real SDK/emulator. |

Other uncertainties attach to the findings without inflating the count. Delivery through actual OEM restricted battery mode, DND, silence on audio-route changes and Task Manager stops needs physical verification (F01–F03). Backup is off and retention can silently truncate old data (F06, F11). Fixed SAST is coherent for the owner's locale but device clock edits affect current code policy (F02, F04, F07). A transport regression remains possible through shared build configuration even with byte-identical transport code (F16). These are distinct from observed source defects and are covered in §22.

## 17. Missing functionality

| ID · severity · category | Source and concrete evidence | User impact | Resolution and verification |
| --- | --- | --- | --- |
| F09 · P2 · Habit and occurrence model | `Routine.kt:14–36,98–124` `Slot`, `Plan`, `Entry`, `Journal` and `MainActivity.kt:228–248` Today slot list. Fixed slot enum and one shared plan implicitly define the prerequisite. | New routines, other habit types and independent schedules require changes throughout UI and policy. Future mornings cannot be selectively excluded by configuration. | Add stable habit/routine/occurrence keys and optional mapping. Seed one exercise habit and two templates. Verify two routines, multiple occurrences, an ungated habit, and selecting only the designated morning instance. |
| F10 · P2 · Variants and immutable baseline | `Routine.kt:18–35,54–60,91–94,120–125` `Move`, `Plan.select`, `Session.extend`, `Journal.begin` and `Screens.kt:45–66,149–195`. Derived Short/Priority durations and in-session extension writes over `moves[index].seconds`. | Short/Priority cannot be tailored independently, and an extended session omits the original baseline even though later plan edits preserve captured move values. | Seed current formulas as editable defaults, snapshot selected version and baseline at start and log extensions separately. Test edits after an attempt, custom Short/Priority durations and equal approved-variant eligibility. |
| F11 · P2 · Longitudinal evidence | `Routine.kt:50–66,86–90,98–114,129–135` `Prompt`, `Session`, `Entry`, `Journal`, `Reminders.kt:115–126,139–151` and `Screens.kt:115–135` `Summary`/`History`. Count and aggregates omit underlying events, original due, successful audio, paused duration, review-ready and outcome denominator. Bounded lists drop old records. | Completion rate, punctuality and reminder dependence cannot be computed reliably, and progression rows cannot follow a renamed exercise. | Persist occurrence and attempt evidence in §8, choose retention/export, and test derived metrics against synthetic completed, missed, overridden, early, abandoned and recovered days. |
| F13 · P2 · Interaction state and diagnostics | `MainActivity.kt:70–80,124–159,193–257`, `Screens.kt:149–195` `Editor` and `Reminders.kt:75–97,168–178`. Draft is transient, alarm notification opens the generic app, and health/permission state is merged into one Boolean. | A settings round trip can lose the draft. A locked user must open the app to acknowledge, and degraded delivery has poor feedback. | Preserve editor state and introduce occurrence-bound user actions, independently surfaced permission/channel/schedule status and recoverable pending/missed states. Verify rotate/recreate during settings, notification tap and lock/unlock. |
| F15 · P2 · AlgoRecall integration gap | `route/README.md:34–44`, `morning_gate.mjs:12–44` `watchMorning`, `MorningSync.kt:16–60` `connect`. Publisher, template and observer are present, but no consumer code or verified project configuration. | No audited end-to-end gate currently unlocks DSA/SQL cards. Scope and effects on learning state remain unverified. | Audit AlgoRecall in its repo, integrate a read-only prerequisite adapter, and run emulator/contract coverage before live use. Verify unaffected cards/queues, precompleted and waiting paths, reload, denied writes, offline and day rollover. |

## 18. Technical debt

| ID · severity · category | Source and concrete evidence | User impact | Resolution and verification |
| --- | --- | --- | --- |
| F14 · P2 · State ownership and testability | `MainActivity.kt:33–41,83–192` Activity controller and Compose effects, `Reminders.kt:22–158` `Store` and `MorningSync.kt:9–60`. App decisions, JSON, Compose observability, system services and network side effects are interwoven with globally held state. | Important callback sequences are hard to reproduce and future habits would spread new branches across the Activity and singleton. | Extract transition logic with injected clock, repository and platform adapters and keep composition local. Test all event sources against one reducer with test doubles. Verify navigation and local behaviours remain consistent. |
| F16 · P2 · Build and verification coverage | `.github/workflows/route.yml:2–24`, `route/build.gradle.kts:11–33`, `MainActivity.kt:35` and `route/src/test/java/za/route/RoutineTest.kt:8–90`. CI checks branch pushes, omits shared versions/wrapper/build files from filters and omits lint and transport tests. Local lint fails with `InvalidFragmentVersionForActivityResult`. | Changes to the shared build can bypass CI, and a green workflow hides the lint gate. Device permission callback behaviour is unverified. | Investigate the exact lint/dependency cause, verify the permission flow and enable lint and test reports. Include a transport JVM check for relevant shared changes and verify trigger coverage. |
| F17 · P3 · Adaptive visuals and accessibility | `Screens.kt:17–42,70–110,139–185` `Tile`, `Timer`, `Review`, `Stepper`, `Editor` and `MainActivity.kt:27–51,151–155`. Fixed dark colours/typography and timer geometry, generic repeated stepper labels and no explicit phase announcements. | Large fonts, small screens, TalkBack and light-theme users may have difficulty using key controls. Measured layout and contrast results are pending. | Use semantic colour/typography tokens, adaptive layouts and concise action/phase semantics. Verify TalkBack, font/display scaling, one-handed reach and system bars in device and Compose tests. |
| F18 · P3 · Documentation and toolchain drift | `AGENTS.md` documentation model, `ARCHITECTURE.md` purpose/project shape, `CONTEXT.md` transport snapshot, `route/README.md:7`, `gradle/gradle-daemon-jvm.properties`. Root docs still describe only one app, current transport per-leg path and older period wording coexist, and Route setup lists the JDK launcher without the daemon version. | Contributors can build/configure the wrong module, misunderstand current storage paths, or hit avoidable toolchain errors. | Update module ownership and JDK instructions in a future authorised docs task, with consistent transport boundaries. Verify with a clean setup and reconcile docs against both manifests and the actual transport code. |

## 19. Architecture decision recommendations

| Decision | Recommendation and trade-off |
| --- | --- |
| Two apps in one repository | Retain `:app` and `:route` while the direction is open. This preserves separate IDs, signed updates, sandbox state and installation. Cost is dual-module sync, CI and clearer ownership docs. If transport is retired, leave a tagged/archived source and a separately recoverable transport installation/data path, then decide which Gradle project remains. A single APK intended to replace RouteZAR under its application ID would need a deliberately authorised compatibility, signing and data migration plan. Loading transport history into Route brings no stated benefit. |
| Local data and domain | Adopt stable occurrence/attempt IDs and immutable selected definitions first. Use Room for transactional history, outbox and queryable outcomes when implementing that model. Keep storage small and local-first. A DataStore-only solution fits a small settings/prototype scope and would add a later migration for the requested historical evidence. |
| Execution policy | Keep one active guided exercise attempt, one foreground playback service and a small number of policy records. Allow multiple due occurrences in storage and arbitrate one audio delivery at a time. Model other completion kinds when needed, rather than speculating about arbitrary workflows. |
| Alarm implementation | Continue AlarmManager exact alarm handling for user-enabled obligations. Use durable due/deadline state, generation-aware operations and explicit playback outcome. Keep WorkManager for deferrable cloud retries. Start with lock-screen notification actions and confirm whether full-screen is a product requirement. |
| Integration backend | Keep RTDB for an opt-in, small versioned completion receipt. Use distinct authenticated identities and explicitly mapped prerequisite occurrences. Retain the journal on the phone and practice state on the laptop. Wait for separate AlgoRecall audit and contract tests before enforcing a gate. |
| UI approach | Retain Compose Material 3 and the existing visual hierarchy as a base. Fill missing workflow states first and introduce shared semantic design tokens and adaptive layouts when the state contract is stable. |

## 20. Recommended implementation sequence

1. Resolve the day, cut-off, retry and interruption policy needed for durable occurrences. Add a deterministic local transition test harness before changing stored state.
2. Implement occurrence/attempt identity, durable completion and recovery, a versioned legacy import where data exists, and immutable variant snapshots. Move timer decisions and measurement out of the Activity. Keep two seeded occurrences and all three approved variants working locally.
3. Put the exact-alarm lifecycle and playback on top of dated occurrences. Verify permissions, replacement, retries, overlap, cancellation and failure states with injected clocks and Android tests, then run the intended-phone matrix.
4. Complete the paired receipt contract and outbox, verify emulator rules, audit AlgoRecall and only then add a selective gate in its repo. Exercise offline, pre-completed, duplicate and rollover cases before relying on the gate.
5. Extend habit/routine and variant editing and progress views once supported by stable records. Tune accessibility and visual polish with measured behaviour across device configurations.

These are audit milestones for later planning. No task has been added to `PLAN.md`.

## 21. Proposed development milestones

| Order and objective | Dependencies and proposed scope | Likely files | Acceptance criteria and required tests | Risk |
| --- | --- | --- | --- | --- |
| **M1. Durable occurrence and session core** | Owner decisions about cut-off, retries, interruption and historic import. Stable occurrence/attempt/variant IDs, explicit outcomes and submitted-only success, original target and per-interval results, reducer with clocks, durable repository and migration. Keep existing two-slot UI behaviour. | `Routine.kt`, `Reminders.kt`, `MainActivity.kt`, proposed domain/repository packages, `route/build.gradle.kts`, JVM and migration tests. | Confirm exactly once per occurrence after explicit submission. Recover same-day checkpoints and reviews, record missed and abandoned outcomes, preserve history after edits and prevent credit across unsupported interruptions. Fake-clock tests, duplicate/invalid actions, migration and crash/write-failure tests. | High. Persistence and clock/lifecycle boundaries change together. |
| **M2. Afternoon alarm reliability on the intended phone** | M1 due identity and status plus product decisions for notification, escalation and expiry. Generation-aware scheduler, boot/time/access reconciliation, audio handling, occurrence-bound tap/ack/start, and normal overlap behaviour. | `Reminders.kt`, proposed scheduler/playback adapters, `AndroidManifest.xml`, `MainActivity.kt`, `Screens.kt`, Android runtime tests. | Due delivery, prep, reprompt, early start, submitted quiet, overrides and recovery work. Duplicate or stale delivery cannot ring the wrong obligation. A failure leaves actionable status. Scheduler tests, platform instrumentation and §22 on real hardware. | High. Manufacturer and OS policies affect audible behaviour. |
| **M3. Opt-in selective morning bridge** | M1 durable completion and outbox boundary plus a separate AlgoRecall audit, known reader and writer, and selected DSA/SQL cards. Add receipt schema/rules, diagnostics, retry and date semantics. Use an isolated emulator before live enforcement. Can develop alongside M2 after M1. Enable after contract tests. | `MorningSync.kt`, `route/bridge/*`, proposed repository outbox and worker, Route settings/status, AlgoRecall adapter after separate authorisation. | Standalone Route remains local. A current confirmed morning can unlock only the target cards, whether completed before or after opening. Afternoon, unlinked or wrong-UID occurrences and stale/future receipts leave the gate locked. Learning state remains local. Emulator ACL tests, offline/reconnect/retry/cut-off and browser contract tests. | High. Access restriction, eventual delivery and cross-repo behaviour. |
| **M4. Multiple habits, configurable variants and trustworthy progress** | M1 record model and validated retention, M2 for reminder metrics, and the owner's choice of a second habit and completion type. Build habit/routine manager, explicit variants, stats only for evidence collected, adaptive components and supported filter/export. | `Screens.kt`, navigation/UI controller, domain and repository packages, theme/resources, JVM/Compose UI tests. | An additional ungated habit and independent schedules work. History identifies routine and variant changes and marks unsupported metrics as unavailable. Today, Timer, Review and History pass accessibility checks on small, typical and large-text devices. Pure metric fixtures, UI semantics, journey and export/recovery tests as scoped. | Medium. Depends on reliable outcomes and evidence already in storage. |

## 22. Physical-device verification matrix

Use a dedicated test install or emulator for destructive operations, sample data and a separate Firebase emulator project. The intended phone's OS version, OEM and power settings should be recorded before interpreting results. Cover API 24–25 where supported, API 26+ channel behaviour, API 31–32 exact-alarm access, and API 33+ notification access, with particular attention to API 34 and target-35 behaviour. Where a single phone cannot span versions, split the matrix between compatible emulators and the actual phone. Current audit status is **pending for every device row**.

| Scenario | Evidence to collect and expected result |
| --- | --- |
| Clean install, permission grants and denial | Separately deny/regrant notifications, exact-alarm access and channel. Observe OS next alarm, in-app access state and no false assurance. Test warning/action state following revocation and after reopening. |
| Cold, idle and locked at due | Default power mode, Battery Saver, Doze, app standby, OEM restricted/unrestricted modes. Audible start and notification at the intended time where permitted. Record delay, device state and actual audio. Compare stock emulator and intended OEM. |
| Alarm sequence | Set 18:00 and 10-minute preparation. Acknowledge near 18:01, confirm quiet, then allow 18:11 escalation. Repeat late start, early start before 18:00 and start before prep expiry. No completion credit on acknowledge. |
| Finish submission | Wait at Review until the follow-up fires, confirm once, tap repeatedly, then wait through the old deadline. One committed entry and next day's alarm only. Repeat with discard, override and a killed process between review and submit. |
| Overlap and stale work | Leave a morning exercise running/paused across the afternoon due, then start afternoon later. Inject neighbouring deadlines and race submit, alarm, and reopen. Current attempt remains intact and reminder dispatches match the correct obligation. |
| Midnight and wall clock | Schedule preparation/review across SAST midnight. Delay an earlier day delivery. Set timezone away from Johannesburg and change clock forward/back within and across dates on a test device. No old alarm misattributed and expected outcome retained. |
| Power and process recovery | Swipe Recents, kill process, stop via FGS Task Manager, force-stop via settings, reboot locked, reboot and unlock before due, unlock after due, and update via same signing identity. Compare documented recovery path, installed alarm, first unlock limit and no silent success. |
| Playback visibility and interference | Sunset/lock-screen privacy, lowered notification importance, alarm volume zero/>0, DND with and without alarms, no/default alarm tone, Bluetooth/headphones, an incoming call and competing media/focus. Record audible onset/stop, foreground/notification state and failure feedback. |
| Timer fidelity | Work/rest at min/default/max values, skip, pause, extend, double taps, append a delayed-main-loop case, Home, lock, rotation, split screen and incoming calls. Check measured intervals, rejoin/rest state, cues and paused duration. |
| Local data recovery | Process death or controlled restart after begin, pause, rest, review and confirm. On a test install, verify corrupted checkpoint path separately from journal, migration replay and duplicate submit protection. |
| Morning bridge | With isolated data, approved variants, morning completion before opening laptop and while waiting. Include offline phone/browser, reconnect, rules denial, day shift, expired retry, pairing rotation and afternoon completion. Verify only target cards change and no learning data leaves AlgoRecall. |
| UI reach and accessibility | TalkBack scroll, controls and phase announcements, maximum supported font/display size, small-width and landscape/windowed modes, light/dark, IME, gesture and three-button navigation, one-hand access. Verify no primary action is obscured. |
| Module coexistence | With authorised test installs, run both IDs, independently launch, permission-test and update Route, then verify transport balance/history and commute notification actions. Keep separate signing data and avoid personal data. |

## 23. Questions requiring product-owner decisions

1. Should the afternoon alarm always use SAST while travelling, or use the current local time while the morning receipt remains bound to SAST? Is there a morning-specific expiry apart from midnight?
2. If a routine starts before the cutoff and finishes or is confirmed afterward, does it count for the previous obligation, become a late completion or remain missed? How long may an offline morning receipt remain uploadable, and should an expired receipt ever affect a prior or current practice day?
3. Does afternoon acknowledgement have to precede late start, or can Start acknowledge and begin atomically? What repeat cadence, maximum escalation and audible timeout are acceptable? Should the lock screen provide acknowledgement directly?
4. How should an interrupted or abandoned attempt affect obligations and retries? Is an explicit override excused in completion rates? Should an override immediately end any active attempt or only silence reminders?
5. Which shortened variants are approved, how far can each be reduced, and should effort be optional at session or exercise level? Is user-defined priority order required?
6. What exact AlgoRecall cards or entry points are gated, what happens during a disconnected laptop session after a valid same-day receipt, and should an already-open practice session relock? Which account is the laptop reader and how should re-pairing be authorised?
7. Is preserving transport as an installable maintained app a goal? Is there existing Route history that must be migrated, a retention horizon or an export/backup expectation? Which phone model and Android version should define the reliability bar?

## 24. Files requiring future modification

| Area | Likely changes if milestones are approved |
| --- | --- |
| Core model and storage | `route/src/main/java/za/route/Routine.kt`, `Reminders.kt`, `MainActivity.kt`, `route/build.gradle.kts`, plus new narrowly scoped domain/repository/migration files. Keep `app/src/main/java/com/example/routezar/TransportPreferences.kt` outside Route's storage migration. |
| Alarm and runtime | `route/src/main/AndroidManifest.xml`, `Reminders.kt`, `MainActivity.kt` and potentially dedicated scheduler/receiver, playback and notification adapters. Planned coverage under `route/src/androidTest/`. |
| Bridge | `route/src/main/java/za/route/MorningSync.kt`, `route/bridge/database.rules.json`, `firebase_local.example.xml`, `morning_gate.mjs`, `morning_gate.test.mjs`, `route/README.md`, and future emulator/worker tests. AlgoRecall files can only be named after its audit. |
| UI | `route/src/main/java/za/route/Screens.kt`, `MainActivity.kt` and future testable state, theme and string resources. |
| Build, docs, and verification | `.github/workflows/route.yml`, relevant shared Gradle settings/catalog entries only when needed, `route/src/test/java/za/route/RoutineTest.kt`, root ownership/handoff docs and `route/README.md`. Plan and completion documentation changes belong to authorised implementation tasks. |

## 25. Final recommendation

Keep RouteZAR and Route separately installable during the personal-use trial. Use Route locally to learn which routine, variant and reminder policies work. Start implementation planning with M1, which establishes dated occurrence identity, durable attempt outcomes, accurate timer evidence and idempotent confirmation. Then verify the afternoon alarm independently under real Android lifecycle and power conditions. Leave the AlgoRecall lock disabled until the exact morning-only prerequisite, paired receipts, retry semantics and local learning-state boundary pass a separate integration audit and end-to-end tests. The audit adds only this report to the repository.
