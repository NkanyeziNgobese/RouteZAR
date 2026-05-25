# RouteZAR Context

## Purpose
This file is the durable handoff for RouteZAR work.

- Use it for current product state, live decisions, local constraints, and recent handoff notes.
- `PLAN.md` tracks pending tasks only; it does not replace this context file or `ARCHITECTURE.md`.
- RouteZAR is a single Android app repository, so root docs are both repo-level and app-local docs.
- Planning now enforces one model per task. If review, polish, or follow-up analysis needs a different model, that work must be split into a separate task first.
- As of May 25, 2026, RouteZAR planning treats Claude Sonnet 4.6 and GPT-5.4 as normal peer-cost model choices; Opus remains a more expensive specialist option.
- As of May 25, 2026, RouteZAR also treats GPT-5.5 as a premium model relative to GPT-5.4 and Sonnet 4.6, based on current official OpenAI pricing.

## Current Snapshot
- RouteZAR is a local-first Android commute-balance app built with Kotlin, Jetpack Compose, DataStore Preferences, and legacy WorkManager cleanup.
- The app tracks a stored transport balance, configurable morning/evening fare legs, manual once-off trips, explicit manual morning/evening commute deductions, recent trips, payday forecasting, commute diagnostics, and a read-only calendar.
- The canonical persisted balance lives in DataStore under the `transport_prefs` store. Startup must not seed or overwrite balance.
- The main navigation is in-memory inside `MainActivity` with screens keyed as `home`, `settings`, `recent_trips`, `forecast`, `diagnostics`, and `calendar`.
- The current plan focus is visible balance history for manual commute deductions and future calendar-driven trip planning.

## Shipped Scope
- Home screen with:
  - current balance card
  - top-up flow with payday helper
  - manual Add Trip dialog for immediate trip deduction
  - explicit same-day Morning and Evening commute deduction controls
  - Recent Trips link
  - Payday Forecast summary
  - Calendar and Settings buttons
- Settings screen with:
  - editable morning and evening fare legs
  - per-leg enabled/disabled switches
  - computed morning, evening, and daily totals
  - manual commute note
  - Commute Status entry
- Manual commute deductions:
  - App startup cancels legacy `MorningDeduction` and `EveningDeduction` WorkManager jobs.
  - `DeductionWorker` is a compatibility no-op so stale work cannot subtract balance.
  - `TransportPreferences.recordManualCommuteDeduction(...)` performs the atomic deduction and guards same-day duplicates by period.
  - `reverseManualCommuteDeductionForToday(...)` refunds the stored same-day manual commute amount once.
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
  - Shows today's key, current balance, manual-first mode, manual commute dates/amounts, legacy automatic guards, and fare totals.

## Current Focus
- `RZ-TRIPS-003`: show manual commute deductions in visible trip history.
- Calendar-driven unavailable-day scheduling and future-date trip planning remain pending, but visible balance history is the next deduction-related priority.

## Key Decisions and Constraints
- DataStore is the source of truth for local app state. Do not add parallel balance state.
- App startup may migrate legacy keys, but must never write the balance unconditionally.
- Every balance mutation must be atomic inside one `DataStore.edit` block.
- `forceSetBalance(...)` is test/migration-only and must stay internal.
- WorkManager must not deduct balance. It remains only for legacy cancellation and stale-worker no-op compatibility.
- Manual commute deductions are currently morning/evening period-level records, not per-leg transaction history.
- Skip Deductions Today is legacy state and no longer has a Settings UI in manual-first mode.
- Manual trips and manual commute deductions are separate concepts. A planned manual trip must not imply that commute deductions should run.
- Calendar holidays are currently a static 2026 local list in `CalendarScreen.kt`.

## Important Implementation Notes
- `MainActivity.kt` owns app startup, in-memory screen switching, theme colors, Home UI, top-up dialog, immediate Add Trip dialog, same-day Morning/Evening manual commute controls, and legacy deduction work cancellation.
- `TransportPreferences.kt` owns DataStore access, balance mutations, fare settings persistence, manual-trip persistence, manual commute deduction state, manual-first migration, legacy skip cleanup, and stale automatic deduction guards.
- `FareSettings.kt` owns fare-leg models, default fare legs, trip-period IDs, total calculation, and JSON serialization.
- `ManualTrip.kt` owns manual-trip models, draft validation, and JSON serialization.
- `DeductionWorker.kt` is now a compatibility no-op for stale WorkManager jobs from older app versions.
- `WorkScheduler.kt` cancels unique legacy morning and evening deduction work.
- `Forecasting.kt` owns payday policy and pure forecasting calculations.
- `CalendarScreen.kt` owns the read-only calendar UI and hardcoded 2026 holiday list.
- `SettingsScreen.kt` owns fare-leg editing, manual commute messaging, and the commute status entry point.
- `RecentTripsScreen.kt` owns manual-trip display and reversal.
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
