# RouteZAR Context

## Purpose
This file is the durable handoff for RouteZAR work.

- Use it for current product state, live decisions, local constraints, and recent handoff notes.
- `PLAN.md` tracks pending tasks only; it does not replace this context file or `ARCHITECTURE.md`.
- RouteZAR is a single Android app repository, so root docs are both repo-level and app-local docs.

## Current Snapshot
- RouteZAR is a local-first Android commute-balance app built with Kotlin, Jetpack Compose, DataStore Preferences, and WorkManager.
- The app tracks a stored transport balance, configurable morning/evening fare legs, manual once-off trips, automatic weekday commute deductions, skip-deductions-for-today, deduction recovery, recent trips, payday forecasting, automation diagnostics, and a read-only calendar.
- The canonical persisted balance lives in DataStore under the `transport_prefs` store. Startup must not seed or overwrite balance.
- The main navigation is in-memory inside `MainActivity` with screens keyed as `home`, `settings`, `recent_trips`, `forecast`, `diagnostics`, and `calendar`.
- The current plan focus is calendar-driven trip planning and unavailable-day scheduling.

## Shipped Scope
- Home screen with:
  - current balance card
  - top-up flow with payday helper
  - manual Add Trip dialog for immediate trip deduction
  - Recent Trips link
  - Payday Forecast summary
  - Calendar and Settings buttons
- Settings screen with:
  - editable morning and evening fare legs
  - per-leg enabled/disabled switches
  - computed morning, evening, and daily totals
  - Skip Deductions Today switch
  - Revert Automatic Deduction recovery card
  - Automation Status entry
- Automatic deductions:
  - WorkManager schedules best-effort morning and evening jobs.
  - `DeductionWorker` skips weekends.
  - `TransportPreferences.applyRecurringDeductionIfEligible(...)` performs the atomic deduction and guards same-day duplicates by period.
  - Reverted periods are blocked for the same day.
- Manual trips:
  - `ManualTripDraft` validates type, positive whole-number amount, and optional note.
  - `recordManualTrip(...)` deducts the amount and prepends a trip log record.
  - Recent Trips can reverse a manual trip, refunding the stored amount and removing the record.
- Forecasting:
  - Payday defaults to the 25th.
  - If the 25th falls on a weekend, observed payday is the previous Friday.
  - Forecasting counts weekdays until observed payday and estimates projected cost, shortfall, required top-up, and run-out date.
- Calendar:
  - Calendar view shows month navigation, weekday workdays, weekends, hardcoded 2026 local holidays, and today.
  - Calendar is currently read-only; unavailable-day scheduling is pending.
- Diagnostics:
  - Shows today's key, current balance, last morning/evening deduction dates, revert blocks, skip date, and fare totals.

## Current Focus
- `RZ-CALENDAR-001`: schedule unavailable workdays from the calendar.
- `RZ-TRIPS-001`: route Add Trip through a future-date calendar flow.
- `RZ-TRIPS-002`: allow planned manual trips on unavailable/non-work days without enabling automatic work deductions.
- `RZ-DEDUCTIONS-001`: per-leg automatic deduction reversal remains deferred until a real leg-level history model exists.

## Key Decisions and Constraints
- DataStore is the source of truth for local app state. Do not add parallel balance state.
- App startup may migrate legacy keys, but must never write the balance unconditionally.
- Every balance mutation must be atomic inside one `DataStore.edit` block.
- `forceSetBalance(...)` is test/migration-only and must stay internal.
- WorkManager is best-effort and not exact. It is acceptable for this app's current recurring deduction model, but do not document it as precise alarm behavior.
- Automatic deductions are currently morning/evening period-level records, not per-leg transaction history.
- Skip Deductions Today is date-based and should auto-expire when the date no longer matches today.
- Manual trips and automatic work deductions are separate concepts. A planned manual trip must not imply that work deductions should run.
- Calendar holidays are currently a static 2026 local list in `CalendarScreen.kt`.

## Important Implementation Notes
- `MainActivity.kt` owns app startup, in-memory screen switching, theme colors, Home UI, top-up dialog, and immediate Add Trip dialog.
- `TransportPreferences.kt` owns DataStore access, balance mutations, fare settings persistence, manual-trip persistence, skip-date migration, automatic deduction guards, and deduction reverts.
- `FareSettings.kt` owns fare-leg models, default fare legs, trip-period IDs, total calculation, and JSON serialization.
- `ManualTrip.kt` owns manual-trip models, draft validation, and JSON serialization.
- `DeductionWorker.kt` is the WorkManager worker that calls the recurring deduction path for morning or evening periods.
- `WorkScheduler.kt` schedules unique periodic morning and evening deduction work with initial delays around 08:00 and 18:00.
- `Forecasting.kt` owns payday policy and pure forecasting calculations.
- `CalendarScreen.kt` owns the read-only calendar UI and hardcoded 2026 holiday list.
- `SettingsScreen.kt` owns fare-leg editing, skip-today, deduction recovery, and the diagnostics entry point.
- `RecentTripsScreen.kt` owns manual-trip display and reversal.
- `DiagnosticsScreen.kt` owns read-only automation status display.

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
