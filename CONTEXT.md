# RouteZAR Context

## Purpose
This file is the durable handoff for RouteZAR work.

- Use it for current product state, live decisions, local constraints, and recent handoff notes.
- `PLAN.md` tracks pending tasks only; it does not replace this context file or `ARCHITECTURE.md`.
- RouteZAR is a single Android app repository, so root docs are both repo-level and app-local docs.
- Planning now enforces one model per task. If review, polish, or follow-up analysis needs a different model, that work must be split into a separate task first.
- As of May 25, 2026, RouteZAR planning treats Claude Sonnet 4.6 and GPT-5.4 as normal peer-cost model choices; Opus remains a more expensive specialist option.
- As of May 25, 2026, RouteZAR also treats GPT-5.5 as a premium model relative to GPT-5.4 and Sonnet 4.6, based on current official OpenAI pricing.

## Route routines branch

The separate :route application shares the build toolchain with :app. Select :route to try the
exercise app. Its working name is Route. See [the setup guide](route/README.md). No transport
migration, automatic learning lock, cloud provisioning or release signing was performed.
The first version has one routine with independent morning and afternoon slots. Only the morning
has a possible practice prerequisite. Future routines must be explicitly linked. The editor applies
durations and priorities to both slots. The alarm is disabled until configured.
Android unit tests, JavaScript checks and debug assembly passed in GitHub Actions run 49790437144.
Physical alarm delivery and the private Firebase / AlgoRecall integration remain pending.

## Current Snapshot
- RouteZAR is a local-first Android commute-balance app built with Kotlin, Jetpack Compose, DataStore Preferences, WorkManager commute reminders, and legacy WorkManager cleanup.
- The app tracks a stored transport balance, configurable morning/evening fare legs, manual once-off trips, explicit manual morning/evening commute deductions, recent trips, payday forecasting, commute diagnostics, and a calendar with persisted unavailable workdays.
- The canonical persisted balance lives in DataStore under the `transport_prefs` store. Startup must not seed or overwrite balance.
- The main navigation is in-memory inside `MainActivity` with screens keyed as `home`, `settings`, `recent_trips`, `forecast`, `diagnostics`, and `calendar`.
- Current focus track: Weekend and holiday commute deduction bypass with settings override (RZ-DEDUCTIONS-005, RZ-DEDUCTIONS-006). Last shipped feature: premium forecast shortfall breakdown plus counted-workdays calendar (RZ-FORECAST-001).

## Shipped Scope
- Home screen with:
  - current balance card
  - top-up flow with payday helper
  - Add Trip button that opens the calendar in add-trip mode for picking a planned (today or future) trip date
  - explicit same-day Morning and Evening commute deduction controls
  - Recent Trips link
  - Payday Forecast summary
  - Calendar and Settings buttons
- Settings screen with:
  - editable morning and evening fare legs
  - per-leg enabled/disabled switches
  - computed morning, evening, and daily totals
  - optional commute reminder notifications with configurable Morning and Afternoon reminder times
  - manual commute note
  - Commute Status entry
- Scheduled commute reminders:
  - Users can enable or disable reminders from Settings; defaults are disabled, Morning `08:00`, and Afternoon `17:30`.
  - Enabling reminders requests Android 13+ `POST_NOTIFICATIONS` permission from `MainActivity`.
  - `WorkScheduler.scheduleCommuteReminders(...)` schedules one-time WorkManager jobs with initial delays, and `ReminderWorker` reschedules while reminders remain enabled.
  - `ReminderWorker` only shows notifications on weekdays and only when the next undeducted commute leg belongs to the reminder period.
  - The notification "Log Trip" action routes through `LogTripReceiver`, which records only when the requested period is the next eligible period, using the existing manual commute mutation path.
- Manual commute deductions:
  - App startup cancels legacy `MorningDeduction` and `EveningDeduction` WorkManager jobs.
  - `DeductionWorker` is a compatibility no-op so stale work cannot subtract balance.
  - `TransportPreferences.recordManualCommuteDeduction(...)` performs the atomic deduction and guards same-day duplicates by period.
  - Successful manual commute deductions now create visible Recent Trips history entries with source metadata and a recorded balance-after snapshot.
  - `reverseManualCommuteDeductionForToday(...)` uses the shared visible-history reversal when a history entry exists, then falls back to the stored same-day manual commute amount for older state.
- Manual trips:
  - `ManualTripDraft` validates type, positive whole-number amount, and optional note, and accepts an optional `plannedDate` that is stored as the visible-history `serviceDateKey`.
  - `recordManualTrip(...)` deducts the amount immediately and prepends a once-off visible history record with the recorded balance after the deduction; the planned trip date is preserved in `serviceDateKey`.
  - The Home Add Trip button now opens the Calendar in add-trip mode, where the user picks today or any future date before entering trip details. Past dates are blocked.
  - Recent Trips shows once-off trips plus Morning/Evening commute deductions in one list, renders the planned trip date when present, and reverses visible entries through `reverseManualHistoryEntry(...)`.
- Forecasting:
  - Payday defaults to the 25th.
  - If the 25th falls on a weekend, observed payday is the previous Friday.
  - Forecasting counts weekdays until observed payday, carries the counted `workdayDates` in `ForecastResult`, and estimates projected cost, shortfall, required top-up, and run-out date.
  - Forecast screen now shows a minimal numeric shortfall breakdown plus a read-only calendar that marks counted workdays and the observed payday.
- Calendar:
  - Calendar view shows month navigation, weekday workdays, weekends, hardcoded 2026 local holidays, and today.
  - Users can tap current or future scheduled workdays to toggle persisted unavailable-day state.
  - Past workdays stay read-only, and weekends plus holidays remain non-workdays.
  - Calendar also exposes an add-trip mode launched from Home > Add Trip: tapping today or a future day opens the trip dialog pre-filled with that date; past dates are blocked.
- Diagnostics:
  - Shows today's key, current balance, manual-first mode, manual commute dates/amounts, legacy automatic guards, and fare totals.

## Current Focus
- Future-date trip planning is shipped: Home Add Trip routes through Calendar add-trip mode and stores the planned date in `serviceDateKey`.
- Planned trips on unavailable days, weekends, and holidays are shipped (RZ-TRIPS-002): only the trip amount is deducted, Morning/Evening commute state is untouched, and Calendar/AddTrip/Recent Trips copy explicitly distinguishes manual planned trips from scheduled workday commute deductions.
- Visible balance history for once-off trips and manual commute deductions is shipped at period level.

## Key Decisions and Constraints
- DataStore is the source of truth for local app state. Do not add parallel balance state.
- App startup may migrate legacy keys, but must never write the balance unconditionally.
- Every balance mutation must be atomic inside one `DataStore.edit` block.
- `forceSetBalance(...)` is test/migration-only and must stay internal.
- WorkManager must not deduct balance. It remains for legacy cancellation/stale-worker no-op compatibility and for reminder notification delivery only.
- Reminder notification actions may deduct through `LogTripReceiver`, but only via the existing period-guarded manual commute mutation boundary.
- Manual commute deductions are visible as morning/evening period-level history records, not per-leg transaction history.
- Skip Deductions Today is legacy state and no longer has a Settings UI in manual-first mode.
- Manual trips and manual commute deductions are separate concepts even though Recent Trips displays both. A planned manual trip must not imply that commute deductions should run. Planning a trip on a weekend, holiday, or unavailable day deducts only the trip amount and never writes Morning/Evening manual commute state.
- Calendar unavailable days are currently display-only schedule annotations; they do not yet change commute deductions, forecasting, or manual-trip behavior.
- Calendar holidays are currently a static 2026 local list in `Holidays.kt`.

## Important Implementation Notes
- `MainActivity.kt` owns app startup, in-memory screen switching, Android 13+ notification permission requests, theme colors, Home UI, top-up dialog, immediate Add Trip dialog, same-day Morning/Evening manual commute controls, and legacy deduction work cancellation.
- `TransportPreferences.kt` owns DataStore access, balance mutations, fare settings persistence, visible manual-history persistence, manual commute deduction state, calendar unavailable-day persistence, manual-first migration, legacy skip cleanup, and stale automatic deduction guards.
- `ReminderWorker.kt` owns weekday reminder notification display and rescheduling; it never mutates balance.
- `LogTripReceiver.kt` owns notification action handling and delegates period-safe commute logging to `TransportPreferences`.
- `FareSettings.kt` owns fare-leg models, default fare legs, trip-period IDs, total calculation, and JSON serialization.
- `ManualTrip.kt` owns manual-trip draft validation, visible manual-history models, and JSON serialization.
- `DeductionWorker.kt` is now a compatibility no-op for stale WorkManager jobs from older app versions.
- `WorkScheduler.kt` cancels unique legacy morning and evening deduction work and schedules one-time Morning/Afternoon commute reminder work.
- `Forecasting.kt` owns payday policy and pure forecasting calculations.
- `ForecastScreen.kt` owns the payday forecast UI, including the read-only counted-workdays calendar view.
- `CalendarScreen.kt` owns the calendar UI and DataStore-backed unavailable-day toggling.
- `Holidays.kt` owns the shared hardcoded 2026 holiday list used by calendar surfaces.
- `SettingsScreen.kt` owns fare-leg editing, manual commute messaging, and the commute status entry point.
- `RecentTripsScreen.kt` owns visible manual-history display and reversal for once-off trips plus manual commute deductions.
- `DiagnosticsScreen.kt` owns read-only manual commute and legacy guard status display.

## Docs To Read Before RouteZAR Work
- `AGENTS.md`
- `CONTEXT.md`
- `PLAN.md`
- `DONE_TASKS.md` for completed-task history
- `ARCHITECTURE.md` for structural, persistence, scheduling, routing, or model changes
- `BUGS.md` before debugging or changing a path that matches a prior bug pattern

## Verification Notes
- Unit tests: `.\gradlew.bat test`
- Instrumented tests: `.\gradlew.bat connectedAndroidTest`
- DataStore, WorkManager, and Compose UI changes usually need manual Android smoke testing in addition to automated tests.
