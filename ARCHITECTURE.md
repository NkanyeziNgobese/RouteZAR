# RouteZAR Architecture

## Purpose and Source of Truth
This file is the live architecture map for RouteZAR internals.

- Use it as the source of truth for screen ownership, persistence, automation, balance mutation paths, and model boundaries.
- `CONTEXT.md` owns current product state and handoff notes.
- `PLAN.md` owns pending task tracking only.
- RouteZAR is a single-app Android repository, so this root `ARCHITECTURE.md` is the app-local architecture doc.

## Route routines application

The :route module (package za.route, application ID za.route.routines) shares no transport code,
workers, preferences or permissions with :app. It adds an independent Compose launcher.
- Routine.kt owns the immutable plan, session, SAST dates, completion and morning eligibility.
- MainActivity.kt owns foreground monotonic ticks and lifecycle pause. Screens.kt renders Compose UI.
- Reminders.kt owns process-local state, route_v1 preferences, one exact alarm and its playback service.
  Checkpoints are separate from completed entries and saved on transitions and five-second boundaries.
  Alarms are opt-in. The receiver rechecks persisted deadlines and schedules the next reminder.
- MorningSync.kt sends only a qualifying submitted morning receipt when Firebase is configured.
  The bridge directory contains an example pairing policy, observer and focused Node tests.
  The consumer must never mutate learning state or treat all routines as prerequisites.
- Route test instructions and known limitations live in route/README.md.

## Project Shape
- Root Gradle project: `RouteZAR`
- Android module: `:app`
- Package: `com.example.routezar`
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
- `ManualTripRecord(id, type, amount, note, timestampMillis, source, serviceDateKey, balanceAfter)`
- `ManualTripDraft(type, amountInput, noteInput)`

Visible manual history is a JSON array under the existing `manual_trips_json` key. Older records without `source` deserialize as `ONCE_OFF` trips so existing Add Trip history remains readable and reversible.

`recordManualTrip(...)` prepends an `ONCE_OFF` record and stores `balanceAfter` as the recorded balance after the deduction. `recordManualCommuteDeduction(...)` prepends a `MORNING_COMMUTE` or `EVENING_COMMUTE` record with `serviceDateKey` set to the deduction date and `balanceAfter` set to the recorded balance after the deduction.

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
- Optional per-leg commute transaction detail.
- More formal navigation if the current screen-key switch becomes too brittle.
