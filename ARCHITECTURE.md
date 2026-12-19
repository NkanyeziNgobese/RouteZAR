# RouteZAR Architecture

## Purpose and Source of Truth
This file is the live architecture map for RouteZAR internals.

- Use it as the source of truth for screen ownership, persistence, automation, balance mutation paths, and model boundaries.
- `CONTEXT.md` owns current product state and handoff notes.
- `PLAN.md` owns pending task tracking only.
- The two Android apps share the Gradle project and toolchain. Their application IDs, app sandboxes, persistence, workers and runtime permissions are independent.

| Module | Namespace and application ID | Current storage |
| --- | --- | --- |
| `:app` · RouteZAR transport | `com.example.routezar` for both | DataStore `transport_prefs`, owned by `TransportPreferences.kt` |
| `:route` · Route habit accountability | Namespace `za.route`, application ID `za.route.routines` | Private SharedPreferences `route_v1` |

## Route prototype on the feature branch

> **Superseded at cutover (RZ-ROUTE-014).** The bullets below describe the prototype that existed before the cutover and remain here as the description of the legacy `route_v1` evidence. Production now runs on the Room-backed owner described in [Route production cutover](#route-production-cutover-rz-route-014). `Reminders.kt` is an inert receiver, `MorningSync.kt` is a status constant, `Store`, the playback service and the Firebase publisher no longer exist.

- `Routine.kt` defines one editable exercise plan with Standard, Short and Priority and two daily Johannesburg slots. Morning has no alarm. `MainActivity.kt` owns the foreground timer and lifecycle pause, and `Screens.kt` renders Today, Editor, Timer, Review and History. Explicit submission writes a prototype history entry.
- `Reminders.kt` owns the process singleton, `route_v1` journal and checkpoint, and the opt-in afternoon alarm. It uses one exact alarm token and a foreground playback service. The prototype can discard unfinished attempts on rollover and can render Saved before its asynchronous write is durable.
- With private Firebase configuration, `MorningSync.kt` can publish a prototype receipt at `route_v1/morning/YYYY-MM-DD` based on the fixed Morning slot. The bridge contains sample rules and a read-only JavaScript observer. Private deployment and an AlgoRecall consumer are unverified. See [Route setup and prototype limitations](route/README.md).
- The audit verified Route JVM tests, Node tests, debug assembly and transport JVM tests. Lint failed at `InvalidFragmentVersionForActivityResult`. Intended-phone alarm, permission, audio, lifecycle and accessibility checks are pending. See [verification by milestone](route_architecture_and_plan_amendment_report.md#expected-verification).

## Route proposed architecture

This design is pending in [PLAN.md](PLAN.md). Keep Kotlin, Compose Material 3, AlarmManager and Firebase Realtime Database in `:route`. Use ordinary Kotlin packages, a small UI controller or ViewModel, a manually wired app-scoped composition root, a pure transition engine, a repository and injected platform adapters. Additional Gradle modules, a DI framework, microservices and event sourcing are deferred absent a concrete requirement.

| Boundary | Proposed ownership |
| --- | --- |
| Domain and timing | Use stable identities for habit, routine, exercise, variant and definition version, occurrence template, dated occurrence, attempt, confirmed completion and optional prerequisite binding. The dated key is template ID plus Johannesburg service date. Lifecycle and outcomes are separate for occurrence and attempt. Permit multiple outstanding occurrences and one active guided attempt. Settle each command at its timestamp. Use wall time for service date and history, monotonic elapsed time for within-boot accounting, and interval presentation evidence to prevent credit across unseen boundaries. |
| Repository | One Route-private Room database for definitions and snapshots, occurrences, attempt checkpoints/results, terminal outcomes, completion and timestamped reminder evidence. Persist baseline targets, extensions, accounted duration, rest outcomes and pauses/interruptions independently. Enforce one completion per occurrence with a uniqueness constraint and transaction. Show Saved after commit and resolve a retried confirmation to its existing completion. |
| Session command owner | One process-scoped coordinator captures readings and serializes typed commands. Room revalidates the engine target, independent storage version, effective legacy history, and service day. Foreground departure targets the attempt across interval transitions. [Coordinator architecture and adapter contract](route/session-coordinator.md) |
| Legacy import | A versioned replay-safe read of `route_v1` maps retained records to stable IDs. Preserve the source through verified migration and retain it as read-only recovery evidence. Isolate malformed checkpoints, preserve corrupt material where practical and mark absent measurements or truncated history as unknown. Cut over every production mutation path together. |
| Android and Compose | The controller projects Today, Editor, Active, Review, committed Saved and History. Activity, receivers and services translate platform events into typed commands. The local cutover keeps a repository-backed afternoon alarm bridge if verified, or exposes a temporary limitation until M2. The fixed-slot prototype Firebase publisher is disabled at cutover. |
| Alarm scheduling and playback | Persist target occurrence, stage, generation, original due time and preparation/repeat deadlines before scheduling exact work. Reconcile desired state with the OS without moving due deadlines. One playback service reports launch/playback/focus outcomes. Conflicts preserve each obligation and deadline. Reject obsolete callbacks and bind notification interactions to the occurrence. WorkManager is available for deferred receipt delivery. |
| Selective prerequisite | Route owns start, execution and confirmation. Commit eligible completion and immutable delivery intent together. A paired writer sends a minimal versioned receipt with trusted server acceptance time and immutable replay semantics. A separate read-only identity can unlock only selected practice entry points after fresh authorization. AlgoRecall’s learning data, SRS, review history and capacity-aware scheduling stay local. The consumer offers no exercise start, finish or manual duration entry. Activation follows a separate repo audit and joint contract verification. |

### Initial proposed product policies

| Area | Default for the initial implementation |
| --- | --- |
| Service day | Use `Africa/Johannesburg` calendar dates. At midnight an unfinished eligible occurrence becomes missed and retains its attempt evidence, including an unsubmitted review. Preserve terminal outcomes across clock changes. Historical coverage begins where an effective schedule or stored occurrence proves eligibility. |
| Attempts and overrides | Preserve measured progress on interruption and require explicit resume. Abandonment keeps the occurrence eligible for another attempt while its window is open. Override ends enforcement and records an override without completion. If an attempt is active, retain its evidence and close it with the override reason. A morning override never unlocks AlgoRecall. |
| Variants and history | All approved variants can satisfy their corresponding occurrence. Routine edits preserve earlier definition versions and exercise results. Avoid silent deletion of history. Effort is optional and session-level. |
| Alarm policy | Morning exercise requires no alarm. Afternoon uses persistent enforcement when enabled. Carry forward 18:00 Johannesburg time, 10-minute preparation, acknowledgement before starting from the initial Due prompt, two-minute follow-ups, a one-minute review prompt and bounded playback as initial defaults. Support early start and start during prep. Lock-screen notifications open the relevant occurrence. |
| Optional integration | New habits and templates have no prerequisite by default. Only explicitly selected instances of the designated morning exercise template can satisfy the first AlgoRecall prerequisite after confirmation. The proposed first acceptance window is the matching Johannesburg day, enforced with trusted server time. An expired first delivery cannot unlock. Exact replay can resolve to the immutable accepted receipt. Disconnect or unverified freshness stays locked. |

### Decisions and when they matter

| Decision | When needed |
| --- | --- |
| Whether afternoon clock hours should follow travel, or acknowledgement, repeat or lock-screen actions should differ from the defaults | RZ-ROUTE-016/019. Proceed with the initial defaults. RZ-ROUTE-007 needs the intended phone model, OS and power settings for sign-off. |
| Whether AlgoRecall needs a narrower morning window or an offline grace period | RZ-ROUTE-020/022. Start with the matching Johannesburg day. Changes need shared fixtures and server-side validation. Verify RTDB rules can enforce trusted bounds before activation. |
| Exact DSA/SQL entry points, reader account, re-pairing authority and behavior of an already-open practice session on disconnect or rollover | RZ-ROUTE-026–028. Fresh entry defaults to locked without fresh same-day authorization. The audit and owner selection determine affected entry points and active-session behavior. |
| Which second habit to support and whether Priority needs user-defined ordering | RZ-ROUTE-029/030. Reuse the current guided execution kind and order by default. |
| Whether to treat overrides as excused in a separate rate and offer retention/backup controls beyond export | RZ-ROUTE-032/035. Report known counts separately and retain available data without automatic pruning. |

### Pending device evidence and deferred scope

Force-stop, pre-unlock boot, OEM power policy, exact-alarm access, notification/channel settings, DND, focus, audio route and volume may prevent delivery or audible playback. Service/notification state and audio heard are separate observations. RZ-ROUTE-007 owns alarm checks on the intended phone with supplemental API coverage. RZ-ROUTE-037 owns adaptive UI/accessibility verification.

Generic non-exercise execution, broader habit-management options, historic Firebase backfill, full-screen alarm takeover, automatic backup/restore and analytics without recorded evidence are deferred. The local workflow can ship independently of the practice adapter.

## Transport project shape (`:app`)
- Root Gradle project: `RouteZAR`
- Namespace and application ID: `com.example.routezar`
- Main activity: `app/src/main/java/com/example/routezar/MainActivity.kt`
- UI toolkit: Jetpack Compose with Material 3
- Persistence: AndroidX DataStore Preferences
- Background automation: AndroidX WorkManager schedules commute reminder notifications and cancels/no-ops legacy deduction work
- Tests:
  - JVM unit tests under `app/src/test/java/com/example/routezar/`
  - Instrumented tests under `app/src/androidTest/java/com/example/routezar/`

## Build and Dependencies
- Android Gradle Plugin: defined in `gradle/libs.versions.toml`
- Kotlin Android and Compose plugin are enabled in `app/build.gradle.kts`
- `compileSdk = 35`, `minSdk = 24`, `targetSdk = 35`
- Key runtime dependencies:
  - `androidx.activity:activity-compose`
  - Compose BOM / Compose UI / Material 3
  - `androidx.datastore:datastore-preferences`
  - `androidx.work:work-runtime-ktx`

## Runtime Navigation
RouteZAR does not currently use Android Navigation or URL-style routes.

`MainActivity` keeps a Compose `currentScreen` string and switches among:
- `home`
- `settings`
- `recent_trips`
- `forecast`
- `diagnostics`
- `calendar`

This is intentionally lightweight. If screen count or back-stack requirements grow, promote navigation deliberately through a plan task rather than adding one-off screen keys indefinitely.

## Screen Ownership
- `MainActivity.kt`
  - app startup
  - edge-to-edge setup
  - Android 13+ notification permission requests for commute reminders
  - cancellation of legacy automatic deduction WorkManager jobs
  - in-memory screen switching
  - `RouteZARTheme`
  - Home screen
  - Top Up dialog
  - immediate Add Trip dialog
  - same-day manual Morning/Evening commute deduction controls
- `SettingsScreen.kt`
  - fare settings editor
  - commute reminder enable switch and Morning/Afternoon reminder time pickers
  - manual commute note
  - commute status entry point
- `ReminderWorker.kt`
  - weekday-only commute reminder notification checks
  - high-priority reminder notification channel creation
  - rescheduling one-time reminder work while reminders remain enabled
- `LogTripReceiver.kt`
  - notification "Log Trip" action handling
  - period-scoped delegation to the existing manual commute deduction mutation path
- `RecentTripsScreen.kt`
  - visible manual-history list for once-off trips and manual commute deductions
  - shared visible-entry reversal confirmation
- `ForecastScreen.kt`
  - full payday forecast view
  - read-only counted-workdays calendar visualization
- `CalendarScreen.kt`
  - calendar month navigation
  - persisted unavailable-workday toggling for current/future scheduled workdays
  - workday/holiday/weekend/unavailable visualization
- `Holidays.kt`
  - shared static 2026 holiday list used by forecast and calendar surfaces
- `DiagnosticsScreen.kt`
  - read-only manual commute status, legacy automatic guards, and fare totals

## Persistence Model
The canonical DataStore is:

```text
preferencesDataStore(name = "transport_prefs")
```

`TransportPreferences.kt` owns all direct reads and writes. Other files should not create their own DataStore for the same state.

Current preference keys:
- `balance`
- legacy `skip_today` (cleared by manual-first migration)
- legacy `skip_deduction_date` (cleared by manual-first migration)
- legacy `last_morning_date`
- legacy `last_evening_date`
- legacy `last_morning_amount`
- legacy `last_evening_amount`
- legacy `reverted_morning_date`
- legacy `reverted_evening_date`
- `manual_first_deductions_enabled`
- `manual_morning_date`
- `manual_evening_date`
- `manual_morning_amount`
- `manual_evening_amount`
- `manual_morning_history_id`
- `manual_evening_history_id`
- `manual_commute_leg_progress_date`
- `manual_commute_leg_progress_json`
- `fare_settings_json`
- `manual_trips_json`
- `calendar_unavailable_dates`
- `reminders_enabled`
- `morning_reminder_time`
- `evening_reminder_time`

Missing `balance` defaults to `0`. Missing or blank fare settings default to `FareSettings.default()`. Missing manual history defaults to an empty list. Missing `calendar_unavailable_dates` defaults to an empty string set. Missing reminder settings default to disabled, Morning `08:00`, and Afternoon `17:30`.

## Balance Mutation Boundary
The stored balance is the app's authoritative money state.

Approved balance mutation paths:
- `adjustBalance(amountDelta)` for top-ups and relative adjustments
- `recordManualTrip(trip)` for manual trip deduction plus trip-log insert
- `reverseManualHistoryEntry(entryId)` for visible manual-history refund plus record removal
- `reverseManualTrip(tripId)` for legacy manual trip refund compatibility; delegates to visible-history reversal
- `recordNextManualCommuteLegDeduction(date)` for one-leg-at-a-time same-day commute deductions following the configured Morning-then-Evening order
- `recordNextManualCommuteLegDeduction(date, requiredPeriod)` for notification actions that must not deduct a leg from the wrong reminder period
- `reverseLatestManualCommuteLegDeductionForToday(date)` for same-day per-leg commute undo (with legacy period-level fallback for upgraded installs)
- `applyRecurringDeductionIfEligible(type, date)` for legacy compatibility only; production manual-first mode no-ops this path
- `revertRecurringDeductionsForToday(periods)` for legacy automatic recovery compatibility only
- `forceSetBalance(balance)` for tests and explicitly guarded one-time migrations only

Invariants:
- Startup must never write balance unconditionally.
- Every balance mutation must happen inside one `DataStore.edit` transaction.
- `forceSetBalance(...)` must remain internal and should not be used by production UI flows.
- New balance-affecting features must add tests around both the returned value and persisted value.
- Manual commute deduction and reversal both set `manual_first_deductions_enabled = true` and mutate balance atomically in one DataStore edit.
- Reversing a visible manual-history entry removes that entry before it can be refunded again.

## Fare Settings Model
`FareSettings.kt` defines:
- `TripPeriod.MORNING`
- `TripPeriod.EVENING`
- `TripLeg(fare, isEnabled)`
- `FareSettings(morningTripLegs, eveningTripLegs)`

Default commute setup is two enabled `R22` legs in the morning and two enabled `R22` legs in the evening.

Totals only count enabled legs, and negative fares normalize to zero. Missing trip arrays in a partial JSON payload normalize to empty lists rather than silently recreating default deductions.

## Visible Manual History Model
`ManualTrip.kt` defines:
- `ManualTripType.UBER`
- `ManualTripType.TAXI`
- `ManualTripType.CUSTOM`
- `ManualTripHistorySource.ONCE_OFF`
- `ManualTripHistorySource.MORNING_COMMUTE`
- `ManualTripHistorySource.EVENING_COMMUTE`
- `ManualTripRecord(id, type, amount, note, timestampMillis, source, serviceDateKey, balanceAfter, legIndex)`
- `ManualTripDraft(type, amountInput, noteInput)`

Visible manual history is a JSON array under the existing `manual_trips_json` key. Older records without `source` deserialize as `ONCE_OFF` trips so existing Add Trip history remains readable and reversible.

`recordManualTrip(...)` prepends an `ONCE_OFF` record and stores `balanceAfter` as the recorded balance after the deduction. `recordNextManualCommuteLegDeduction(...)` prepends a `MORNING_COMMUTE` or `EVENING_COMMUTE` record with the leg index, service date and balance after the deduction. History can still contain legacy period records.

`reverseManualHistoryEntry(entryId)` is the shared visible-history correction path. It finds the entry by `id`, refunds the stored amount, removes the record in the same DataStore edit, and clears matching manual commute period state when the reversed entry is the currently guarded commute deduction. Calling it again for the same entry cannot refund twice because the entry has already been removed.

Once-off trips planned through the calendar persist their intended date in the shared `serviceDateKey` field. `ManualTripDraft.toRecordOrNull(...)` accepts an optional `plannedDate: LocalDate`, formats it as an ISO `serviceDateKey`, and `recordManualTrip(...)` writes that key into the visible history entry so Recent Trips can render `Trip date: ...` alongside the recorded timestamp. Trips saved without a planned date continue to render only the recorded timestamp.

## Manual Commute Deduction Model
RouteZAR no longer schedules background commute deductions. App startup calls `WorkScheduler.cancelDeductions(context)` to cancel unique work named `MorningDeduction` and `EveningDeduction`, then runs `migrateManualFirstDeductionsIfNeeded()` to enable manual-first mode without touching balance.

Commute reminders are separate from automatic deductions. `WorkScheduler.scheduleCommuteReminders(...)` schedules one-time `ReminderWorker` jobs named `MorningReminder` and `EveningReminder` with calculated initial delays from the stored reminder times. `ReminderWorker` never mutates balance: it checks reminders are enabled, checks Monday-Friday, reads today's per-leg progress plus legacy locks, and only displays a notification when the next eligible leg belongs to the reminder period. After each run it reschedules while reminders remain enabled.

The reminder notification's "Log Trip" action is handled by `LogTripReceiver`, not by WorkManager. It delegates to `recordNextManualCommuteLegDeduction(requiredPeriod = period)` so the existing DataStore transaction, same-day idempotency, visible history insert, and balance mutation boundary remain authoritative. If the requested period is not the next eligible period, no balance mutation is performed.

Manual commute deductions are now per-leg. Home renders exactly one actionable row for the next enabled leg, or a "complete for today" state once every enabled leg has been deducted today.

Leg sequence:
- `ManualCommuteDayPlanner.enabledLegSequence(fareSettings)` walks Morning legs in configured order first, then Evening legs in configured order, skipping any leg that is disabled or has a zero fare.
- `ManualCommuteDayPlanner.nextLeg(...)` returns the first leg not present in today's per-leg progress and not inside a legacy-locked period.

Mutation API:
- `recordNextManualCommuteLegDeduction(date)` deducts only the next enabled leg, prepends a per-leg visible history entry to `manual_trips_json` (with `legIndex` and `source` set to `MORNING_COMMUTE` / `EVENING_COMMUTE`), appends the leg to today's progress list, and clears the matching legacy reverted-date guard so the user can re-deduct after a refund.
- `recordNextManualCommuteLegDeduction(date, requiredPeriod)` uses the same transaction but no-ops if the next eligible leg is not in the requested period.
- `reverseLatestManualCommuteLegDeductionForToday(date)` refunds only the most recently deducted leg, removes its history entry, and drops it from today's progress list. If there is no per-leg progress for today but a legacy `manual_<period>_date == today` exists (pre-per-leg install upgraded today), it falls back to refunding that legacy period state.

Per-day persistence keys:
- `manual_commute_leg_progress_date` scopes the progress JSON to a single day. Reads outside that day are treated as an empty progress list.
- `manual_commute_leg_progress_json` stores the ordered list of `(period, legIndex, amount, historyId, timestamp)` tuples deducted today.

Same-day duplicate protection:
- A leg already in today's progress JSON is never re-deducted.
- An entire period is treated as already deducted today when either `manual_<period>_date == today` (pre-per-leg install upgraded today) or `last_<period>_date == today` (stale legacy automatic guard). This is what prevents duplicate charges across an upgrade.

Visible history consistency:
- Every per-leg deduction creates one `MORNING_COMMUTE` or `EVENING_COMMUTE` record with `legIndex` set, `serviceDateKey` set to the deduction date, and `balanceAfter` set to the recorded balance after the deduction.
- Reversing a per-leg record through `reverseManualHistoryEntry(entryId)` from Recent Trips also removes the matching entry from `manual_commute_leg_progress_json` so the next-leg pointer recovers that slot.

The legacy keys `manual_<period>_date`, `manual_<period>_amount`, and `manual_<period>_history_id` are read-only inputs to the per-leg flow now. They are only written by the deprecated period-level seed used in tests and by older app versions; new per-leg deductions never write to them.

## Reminder Settings

Reminder persistence is owned by `TransportPreferences`:
- `remindersEnabledFlow` defaults to `false`
- `morningReminderTimeFlow` defaults to `08:00`
- `eveningReminderTimeFlow` defaults to `17:30`
- `saveRemindersEnabled(...)`, `saveMorningReminderTime(...)`, and `saveEveningReminderTime(...)` write these settings without touching balance

`SettingsScreen` owns the Notifications section. Enabling reminders schedules WorkManager reminders and asks `MainActivity` to request `POST_NOTIFICATIONS` on Android 13+. Changing either reminder time immediately reschedules when reminders are enabled.

## Legacy Automatic Containment
`DeductionWorker` remains only so WorkManager can instantiate stale work from older app versions. Its `doWork()` immediately returns success and never calls a balance mutation.

`WorkScheduler.scheduleDeductions(context)` is deprecated and delegates to cancellation. `WorkScheduler.cancelDeductions(context)` only cancels legacy deduction work names, not reminder notification work. The surviving `applyRecurringDeductionIfEligible(type, date)` compatibility path no-ops when `manual_first_deductions_enabled` is true or when a same-day manual commute period already exists. Legacy last-deduction keys are preserved so a same-day automatic deduction from before upgrade can block a duplicate manual deduction.

Legacy skip keys are cleared by the manual-first migration and are no longer exposed in Settings. Legacy automatic recovery code remains as compatibility surface, but the Settings UI no longer presents automatic recovery controls.

## Forecasting Model
`Forecasting.kt` is pure calculation code.

Defaults:
- payday day of month: `25`
- weekend observed-payday rule: previous Friday
- remaining commute days: weekdays before observed payday

`PaydayForecasting.calculateForecast(...)` returns:
- observed payday
- remaining workdays
- counted `workdayDates`
- projected commute cost
- balance sufficiency
- shortfall amount
- estimated run-out date

Current limitation: forecasting does not yet consider holidays, unavailable days, or planned manual trips.

## Calendar Model
`Holidays.kt` currently owns a V1 local holiday list for 2026, shared by `CalendarScreen.kt` and `ForecastScreen.kt`.

Current day semantics:
- weekdays are scheduled workdays unless a holiday
- Saturday and Sunday are non-workdays
- listed holidays are non-workdays
- current and future scheduled workdays can be marked unavailable
- unavailable workdays persist in `calendar_unavailable_dates` as ISO date keys
- today gets an orange border

`CalendarScreen(onNavigateBack, isAddTripMode = true, onTripSaved = ...)` is the Add Trip entry mode launched from Home. In add-trip mode the screen retitles to "Pick Trip Date", swaps the instructions, allows tapping today or any future date (no workday/holiday restriction), and overlays the shared `AddTripDialog` pre-filled with the picked date. Saving deducts the trip amount once via `recordManualTrip(...)` and calls `onTripSaved()` to return to Home.

Planned trips on non-workdays are explicitly decoupled from workday commute deductions:

- `recordManualTrip(...)` only mutates `balance` and `manual_trips_json`; it never writes `manual_morning_*` / `manual_evening_*` / `last_*` keys, so a planned weekend/holiday/unavailable-day trip cannot imply a Morning or Evening commute deduction.
- When the user picks a non-workday in add-trip mode, `CalendarScreen` surfaces the non-workday reason (weekend / holiday name / unavailable day) in both the inline action message and the `AddTripDialog` so the user sees that no workday commute is added.
- `AddTripDialog` always carries the line "Manual trip only — no Morning or Evening workday commute deduction is added for this day." regardless of date type, reinforcing the separation in the only flow that records planned trips.
- `RecentTripsScreen` subtitles label once-off entries as "Planned manual trip — separate from workday commute" or "Once-off manual trip — separate from workday commute", versus "Scheduled Morning/Evening workday commute deduction" for commute history.

Current limitation: unavailable-day state is currently display-only outside of add-trip messaging and does not yet change commute deductions or forecasting. The Home Today's Commute controls do not auto-disable on non-workdays — manual-first mode still requires the user to tap Deduct, and the decoupling is enforced by `recordManualTrip(...)` keeping commute state untouched rather than by disabling the commute UI.

## Testing Boundaries
Use JVM unit tests for pure logic:
- fare settings normalization and JSON
- manual-trip validation and visible manual-history JSON
- payday forecasting
- day-key/date helpers

Use instrumented tests for DataStore-backed behavior:
- balance defaults
- startup migration safety
- top-up adjustments
- unavailable-day persistence
- visible manual history record/reverse
- manual commute deduction/reverse with history visibility
- manual-first stale automatic no-op guards
- legacy recurring deduction compatibility

Preferred commands:

```powershell
.\gradlew.bat test
.\gradlew.bat connectedAndroidTest
```

## Asset and Icon Tooling
- Root `assets/` stores source assets such as `calendar.png` and `routezar_logo.png`.
- Android runtime resources live under `app/src/main/res/`.
- `crop_logo.py` and `generate_icons.py` are local helper scripts for logo/icon processing.
- Do not regenerate icons casually; treat icon generation as an asset task and document it in `DONE_TASKS.md`.

## Deferred Architecture
- Forecasting that accounts for holidays, unavailable days, or planned trips.
- More formal navigation if the current screen-key switch becomes too brittle.

## Route domain identities (RZ-ROUTE-009)

`za.route.domain` is a pure, currently unwired model. Stable habit, routine, exercise, variant, version and template IDs identify definitions; `(template ID, Johannesburg service date)` identifies an occurrence. Materialization retains schedule and routine snapshots, and each attempt retains its selected variant version. An occurrence may have several attempts, with at most one active guided attempt across the ledger, and at most one submitted completion. Abandonment permits a fresh same-day attempt; expiry, miss and override grant no completion. A binding is optional and scoped to an exact template; the seed has none. The seed retains the prototype variants and independent no-alarm morning and optional persistent-alarm afternoon policies.

This ledger does not persist, coordinate concurrent writers, schedule alarms, or establish timer evidence. Future engine and repository tasks own those boundaries; the current prototype remains unchanged. `SimpleDateFormat` with an explicit Johannesburg timezone supports API 24 without java.time desugaring.

## Route guided exercise engine (RZ-ROUTE-010)

The pure Kotlin engine in `za.route.domain.timer` takes the accepted `Attempt` and its immutable `VariantDefinition`. It uses the existing `AttemptState` values and keeps presentation and interval progress in `GuidedCheckpoint`. Countdown and exercise project to `RUNNING_WORK`. Rest projects to `RUNNING_REST`. Start creates a pending three-second countdown by default. The countdown, each exercise, and each positive rest need their own presentation acknowledgement. Zero-duration rests produce a structural result at the end of the preceding exercise.

Interval identities pair the attempt ID with an ordinal. Countdown is ordinal 0. Odd ordinals identify exercises in snapshot order, and positive even ordinals identify the rests between them. Every command takes the expected attempt, interval, and control revision. Presentation, pause, resume, extension, interruption, progression, and submission requests rotate the token. A tick that settles only progress preserves the token. The future coordinator must serialize commands against the latest checkpoint and apply timestamps in capture order. It should capture time when a command occurs if dispatch may be delayed.

Each presented interval owns its time from presentation through the earliest of the next command or its eligible deadline. Settlement uses a nondecreasing monotonic reading within one trusted epoch and caps the delta at the interval's remaining duration. It records the result once and discards overrun. Skip records elapsed rest up to the skip, and extension settles against the pre-extension deadline before adding a separate extension record. A pause arriving at the deadline leaves the next interval awaiting presentation. Wall readings record observations and check the Johannesburg service day. A date mismatch expires the attempt without accounting the ambiguous tail, and a later wall-clock correction cannot reopen it.

A live lifecycle interruption settles through its captured time if the monotonic source is still trusted. A missing reading, lower reading, or changed epoch interrupts without applying that delta. Recovery from a loaded running or paused checkpoint accounts only the stored progress, even when the boot epoch is unchanged. Explicit Resume re-arms the interrupted or paused interval for presentation. A pause measures monotonic duration and retains any measured prefix with an unknown tail if continuity is lost. Interruption and recovery retain their reasons, interval identities, and observed wall times. Same-day Review survives recovery.

For future Compose wiring, render the pending interval with its identity and acknowledge it as presented once the corresponding UI is visible in the foreground. Scope ticks and controls to the latest token for that presentation. After Resume, acknowledge the interval again when it is visible. Cancel old callbacks and send a timestamped interruption when the surface is no longer eligible to accrue time. Phase selection, recomposition, a queued sound, and the prior interval's tick are insufficient evidence of presentation.

Review follows a full set of elapsed exercise results. Each result keeps original targets, accounted duration, extensions and observed boundary time. Rest outcomes distinguish elapsed, skipped and zero-duration rest. Partial terminal evidence stays in the checkpoint. Submit in Review yields a `SubmissionIntent` with optional session-level effort and leaves the attempt in `REVIEW_READY`. The future repository must validate checkpoint provenance and occurrence eligibility, reconstruct the snapshot, and consume current intents in an atomic transaction before publishing Saved. The coordinator owns serialization, retries, authoritative expiry and the mapping from persisted runtime outcomes to the occurrence lifecycle. The engine establishes elapsed-session evidence only. Physical exercise requires independent evidence.

## Route Room repository (RZ-ROUTE-011)

`za.route.data` provides Route's app-private Room v1 database and atomic repository. Occurrence snapshots pin ordered immutable definition versions, and each attempt selects a version from its own dated occurrence. The repository validates reconstructed checkpoint evidence and protects progress with an independent storage version, including updates that share one timer revision. Confirmation writes the submitted attempt, completed occurrence, completion and final checkpoint in one transaction. The database remains unwired from the prototype. [Schema, relationships and transaction design](route/room-schema.md)

## Route legacy import (RZ-ROUTE-012)

Room v2 adds a source inventory, structured legacy facts and per-record diagnostics through a non-destructive migration. The import and its read-back reconciliation share one transaction. Source changes leave earlier facts and raw inventories available, and the latest valid routine and schedule stay independent of historical snapshots. Effective history resolves each template and Johannesburg service date once, giving terminal Room evidence precedence. Legacy completion claims have explicit provenance and lack guided timer evidence and receipt eligibility. Partial checkpoints and unsubmitted reviews remain recoverable for inspection or a deliberate new start. [Source mapping, replay and cutover](route/legacy-import.md)

## Route production cutover (RZ-ROUTE-014)

Room is the only production authority for Route state. One `RouteProcessOwner` per process owns the database, repository, coordinator, clock and scope. The Activity is a lifecycle and Compose host. It never holds a repository or a writer.

```mermaid
flowchart TD
    Activity["MainActivity (host only)"] -->|"start(), setForeground()"| Owner["RouteProcessOwner (one per process)"]
    Owner --> Fence["1 Fence: retire prototype alarm entry and notification"]
    Fence --> Capture["2-3 Barrier and capture route_v1 inventory (read only)"]
    Capture --> Import["4 Replay into Room (one transaction)"]
    Import --> ReadBack["5 Read back and reconcile"]
    ReadBack --> Recheck["6 Capture again: fingerprint must match, else retry"]
    Recheck --> Commit["7-8 One transaction: verify, seed native configuration, insert ownership marker"]
    Commit --> Ready["9 OwnershipState.Ready exposes session"]
    Ready --> Coordinator["RouteSessionCoordinator (FIFO)"]
    Ready --> Controller["RouteController (UI state, typed intents)"]
    Controller -->|"dispatch() synchronously at the event"| Coordinator
    Coordinator --> Repo["RouteRepository (Room)"]
    Receiver["AlarmReceiver (inert)"] -.->|"cancels legacy alarm and notification only"| Platform["AlarmManager and NotificationManager"]
    Source[("route_v1 preferences: recovery evidence, never written")] -.->|"read only"| Capture
```

- **Ownership marker.** The `ownership` table has one insert-only row (`ROOM_OWNED`, source fingerprint, import sequence, configuration revision). It commits in the same transaction as the verified import re-check and the seeded native configuration. A launch with a marker never consults `route_v1` again. Without one, the transition restarts from step 1 and is idempotent because import replay is keyed by fingerprint. A failure or process death at any step leaves no marker and no exposed session. `Failed` shows a retry surface and changes nothing.
- **No fallback.** Once the marker exists, the repository reads configuration only from native tables. A missing native configuration is invalid evidence for inspection, never a reason to read the legacy source.
- **Entry points.** Activity: `onCreate` starts the owner, `onStart`/`onStop` forward foreground changes synchronously. Alarm receiver: inert. Playback service, timer callbacks and Firebase callbacks: removed. A cutover test asserts every legacy action leaves the source bytes and Room unchanged and posts nothing.
- **Writer audit.** `ProductionWriterAuditTest` fails the build if production code adds an editor on the legacy preferences, a prototype store, a playback or alarm scheduler, a Firebase publisher, or any construction of the database, repository or coordinator outside the owner.

### Native configuration identity

`configuration_revisions` and `configuration_exercises` store each save as an immutable revision. Exercise identities are opaque (`ex-<uuid>`) and assigned exactly twice: when native configuration is initialized from the verified legacy evidence (or the seed's literal IDs on a fresh install or an unchanged prototype routine), and when the user adds an exercise. Names, durations, priority, position and rest are never identity inputs. Edits, reordering, rename and shared rest changes keep every identity. A removed exercise keeps its permanent `exercises` row and stays in the immutable definition versions that used it. Standard, Short and Priority keep their literal variant IDs. Definition version IDs are `native-r<routineRevision>:<variant>`. `routineRevision` advances only when exercises or shared rest change, so schedule-only edits create a configuration revision without a new definition. A saved revision affects only occurrences materialized afterwards. Imported configurations are preserved as stored, including more than 12 exercises and no priority exercise (Priority is then not offered). The editor still requires a priority exercise before it writes a new revision. The staged v3 plan, if present, is copied into revision 1 by `MIGRATION_3_4` and keeps the identifiers its materialized snapshots already use.

### Interface wiring and lifecycle

`RouteController` is the only adapter between Compose and the coordinator. State comes from durable results only. A pause, resume or skip never renders as applied until the returned checkpoint says so. A rejected command shows a visible explanation, takes the latest checkpoint and refreshes. A timer callback is scheduled once per checkpoint and carries a generation, so an old callback cannot fire after a newer checkpoint or a departure. The interval is presented only after the guided surface has composed a frame while the Activity is visible. Departure dispatches `Interrupt` for the attempt the surface hosted. Return shows Resume. Resume starts no credit, a visible Present does. Review and confirmation use the coordinator's confirmation status: Requested, Saving, Failed (retry), Rejected, Saved. Saved renders only from a committed result.

### Interim afternoon alarm

Alarm delivery is paused until RZ-ROUTE-016 to 019. The reminder opt-in, time and preparation buffer persist in Room and Today says delivery is paused. Nothing in the module schedules an alarm, plays audio or posts a reminder. Acknowledgement and exercise completion remain separate by design in the M2 model.
