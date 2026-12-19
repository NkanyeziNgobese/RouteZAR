# RouteZAR Done Tasks

- RZ-ROUTE-009 - Defined stable Route identities, immutable occurrence/definition snapshots and separate occurrence/attempt lifecycles with explicit unbound-by-default prerequisites.
  Verified Route JVM tests, lint, debug assembly, transport JVM tests and bridge tests; prototype integration and durable storage remain planned.

Completed-task history for RouteZAR. Active tasks live in `PLAN.md`.

When a task is completed, remove it from Pending in `PLAN.md` and add a compressed two-line summary here.

## Done Tasks

- RZ-ROUTE-014 - Cut Route over to Room: one process owner with a durable ownership marker, stable-identity native configuration, a Compose interface wired to the coordinator, retired prototype writers and Firebase publisher, and an explicit paused-alarm status.
  Verified 57 Route JVM tests, 65 connected tests (one process-stop test skipped by design) and both separately driven process-stop probes on an API 37 emulator, 82 transport JVM tests, five bridge tests, lint (0 errors) and debug assembly. Emulator evidence only; no physical-device run and independent review pending. Evidence is in `captures/RZ-ROUTE-014_review.zip`.

- RZ-ROUTE-013-CORRECTION - Verified imported review restart through durable fresh evidence and fixed overlapping confirmations to return the original committed result.
  Verified 46 Route JVM tests, 36 connected tests and both separately driven process-stop cases on API 37, 82 transport JVM tests, five bridge tests, lint and debug assembly. Evidence is in `captures/RZ-ROUTE-013_correction_closure.zip`.

- RZ-ROUTE-013 - Added the unwired Route session coordinator for durable recovery, confirmation, legacy eligibility, and Johannesburg day reconciliation.
  Verified 46 Route JVM tests, 32 Room tests and two process-stop recovery probes on API 37, 82 transport JVM tests, five bridge tests, lint and assembly. [Coordinator and cutover contract](route/session-coordinator.md)

- RZ-ROUTE-012 - Added replay-safe `route_v1` import and additive Room v2 migration, retaining source inventories, legacy history, editable settings and recovery diagnostics.
  Verified 44 Route JVM tests, 19 Android tests on API 37, 82 transport JVM tests, five bridge tests, lint and assembly. [Import mapping and handoff](route/legacy-import.md)

- RZ-ROUTE-011 - Added Route-only Room v1 and the unwired atomic repository for immutable snapshots, durable timer evidence and idempotent completion.
  Verified 38 Route JVM tests, 12 Room instrumentation tests on API 37, Route lint and assembly, the transport JVM gate and five bridge tests. [Schema and handoff](route/room-schema.md)

- RZ-ROUTE-010 - Implemented pure guided exercise timing with presentation-bound monotonic settlement, structured interval evidence, explicit recovery, and review and submission intent.
  Verified 34 Route JVM tests, Route lint and debug assembly, the up-to-date transport JVM gate, and five bridge tests. Repository and Compose integration remain on the roadmap.

- RZ-ROUTE-008 - Established the Route Fragment and CI baseline, including lint and transport regressions.
  GitHub Actions run 49808530753 passed at fb7ad6c7b6fb123252d43f431aab67f82a44ee84 with Java 17 launcher and Java 21 daemon; device notification callbacks remain in RZ-ROUTE-007.

- RZ-DOCS-007 - Turned the Route architecture audit into a five-milestone roadmap and brought the current agent routing guide into the feature branch.
  Added 30 Route tasks, reconciled RZ-ROUTE-007 and mapped F01–F18 in the [amendment report](route_architecture_and_plan_amendment_report.md).

- RZ-ROUTE-001 - Introduced the :route application and branch-only Android checks.
  Reuses the Gradle catalog while keeping a separate package and installation.
- RZ-ROUTE-002 - Implemented a monotonic guided timer with Standard, Short and Priority plans.
  Captures pauses and rest time, requires review and tests session boundaries.
- RZ-ROUTE-003 - Added private session checkpoints and dated journal storage.
  Timers recover paused, with separate records for completion and overrides.
- RZ-ROUTE-004 - Added Today, plan editing, timing, confirmation, optional effort and history screens.
  Route owns start and confirmation for both slots.
- RZ-ROUTE-005 - Added opt-in afternoon exact alarms with preparation and completion follow-up.
  RZ-ROUTE-007 retains the intended-phone checks for lock screen, audio, reboot and power management after the M2 changes.
- RZ-ROUTE-006 - Added optional morning-only Firebase writer, sample rules and read-only JS observer.
  RZ-ROUTE-027 covers cross-client contract verification and RZ-ROUTE-028 covers authorized private configuration and selective activation.

- RZ-NOTIFY-001 - Fix notifications only firing when app is open. Root cause: `WorkScheduler.scheduleReminder` used `ExistingWorkPolicy.REPLACE` unconditionally, so every `MainActivity.onCreate` call cancelled a pending (possibly Doze-delayed) reminder and pushed it to the next day.
  Fix: `scheduleReminder` now takes an explicit `policy` param. The suspend overload (MainActivity startup + ReminderWorker re-schedule) passes `KEEP` so pending jobs are never cancelled by app opens. The non-suspend overload (SettingsScreen, user changed reminder time) continues to pass `REPLACE` to update the schedule. `WorkScheduler.kt` only — no other files changed.

- RZ-TESTING-001 - JUnit 5 parameterized test harness. Added JUnit Jupiter 5.10.2 (api, params, engine, vintage engine, platform-launcher) to `app/build.gradle.kts` with `useJUnitPlatform()` so existing JUnit 4 tests continue running alongside new Jupiter tests.
  Scope: Three new test files cover all 12 months of the 2026 payday calendar (`ForecastingParameterizedTest`), extended amount-validation edge cases and all trip types (`ManualTripValidationParameterizedTest`), and weekday/weekend detection plus ISO key format across multiple months (`DeductionDayKeyParameterizedTest`). All 82 JVM unit tests pass; no production code or instrumented tests changed.

- RZ-NOTIFICATIONS-001 - Scheduled commute reminder notifications. Added Settings controls for enabling commute reminders, configurable Morning/Afternoon reminder times, Android 13+ notification permission prompting, and WorkManager one-time reminder scheduling.
  Scope: Added reminder DataStore keys/flows, `ReminderWorker` weekday/next-leg notification checks, a period-scoped notification action through the existing manual commute deduction boundary, manifest notification/receiver wiring, and focused instrumented tests for reminder persistence and period-safe deduction.

- RZ-FORECAST-001 - Premium shortfall breakdown and forecast calendar view. Replaced the verbose forecast copy with a minimal numeric summary card and added a read-only calendar that marks counted workdays, holidays, today, and the observed payday.
  Scope: Added shared `Holidays.kt`, extended `ForecastResult` with counted `workdayDates`, updated `ForecastingTest`, and refreshed RouteZAR docs; no balance mutation, DataStore key, or WorkManager behavior changed.

- RZ-FORECAST-001 - Roll forecast horizon to the next payday on the payday itself. Fixed `findNextPayday` to treat today == observed payday as "already reached" by replacing `!normalizedToday.after(...)` with `normalizedToday.before(...)`, so the horizon advances to the following month's observed payday instead of returning today.
  Scope: Single-line guard change in `Forecasting.kt`; updated `ForecastingTest` to remove the stale "on payday returns same day" assertion and added three new tests covering weekday nominal payday, PREVIOUS_FRIDAY-shifted payday, and day-before regression guard. No persistence, balance, deduction, or UI copy changed.

- RZ-DEDUCTIONS-004 - Per-leg manual commute deductions with next-leg Home control. Replaced period-total Home deductions with a sequence of one R22-per-tap legs (Morning legs first, then Evening) backed by a per-day progress JSON in DataStore so restart resumes on the correct next leg.
  Scope: Added `EnabledLegRef`/`DeductedLegRef`/`ManualCommuteDayPlanner` plus new `recordNextManualCommuteLegDeduction` / `reverseLatestManualCommuteLegDeductionForToday` mutation paths; Home renders a single next-leg row or completed state; Recent Trips reversal removes both the visible entry and its progress slot; legacy same-day period state still blocks duplicate charges on upgrade.

- RZ-TRIPS-002 - Planned trips on unavailable or non-work days without work deductions. Made the manual-trip vs workday-commute separation explicit in Calendar add-trip mode, AddTripDialog, and Recent Trips copy, and added an instrumented test proving a weekend planned trip deducts only the trip amount without touching Morning/Evening commute state.
  Scope: Copy-only UX clarification plus a behavioral regression test; no balance, persistence, deduction, or scheduling path changed. Planned trips and configured workday commute deductions remain independent code paths.

- RZ-TRIPS-001 - Add trip on a custom future date through calendar. Replaced the immediate Home Add Trip dialog with a calendar-driven date picker that blocks past dates, captures the planned trip date into `serviceDateKey`, and still deducts the amount once on save.
  Scope: ManualTripDraft now accepts a `plannedDate`, CalendarScreen renders an Add Trip mode that overlays the existing dialog, Recent Trips already displays `Trip date: ...`, and reversal continues through `reverseManualHistoryEntry` unchanged.

- RZ-CALENDAR-001 - Schedule unavailable workdays from calendar. Added DataStore-backed `calendar_unavailable_dates` storage so current and future scheduled workdays can be toggled unavailable from Calendar and persist across restart.
  Scope: Calendar now blocks past-day edits, preserves weekend and holiday meaning, shows unavailable-day styling plus inline tap feedback, and leaves balance, deductions, forecasting, and manual-trip behavior unchanged.

- RZ-TRIPS-003 - Visible manual commute history. Extended `manual_trips_json` into a source-aware manual history stream so once-off trips and Morning/Evening commute deductions show together with recorded balance-after snapshots.
  Scope: Added shared visible-entry reversal, commute history IDs, Recent Trips labels, legacy trip JSON compatibility, DataStore tests, and docs for the new history/reversal boundary.

- RZ-DEDUCTIONS-003 - Manual-first commute deductions. Replaced background Morning/Evening deductions with explicit Home controls, same-day manual period guards, exact same-day undo, and stale WorkManager cancellation/no-op containment.
  Scope: Added manual-first DataStore keys and tests; Settings now shows manual commute messaging, Diagnostics shows manual/legacy guard state, and docs describe the new balance mutation boundary.

- RZ-DOCS-005 - Mark GPT-5.5 as premium in RouteZAR docs. Updated the RouteZAR routing guidance to treat GPT-5.5 as a premium model relative to GPT-5.4 and Sonnet 4.6 using current official OpenAI pricing.
  Scope: Documentation only. GPT-5.4 and Sonnet 4.6 remain the regular-cost defaults, while GPT-5.5 now requires explicit premium-tier justification in planning.

- RZ-DOCS-004 - Refresh model routing for current Claude pricing. Updated RouteZAR docs to treat Claude Sonnet 4.6 and GPT-5.4 as peer regular-cost planning choices, while keeping Opus as a premium specialist option.
  Scope: Documentation only. The routing guide now prefers task-fit over an assumed large Claude-vs-Codex cost gap and keeps higher-tier Opus use explicitly justified.

- RZ-DOCS-003 - Enforce one-model-per-task planning. Updated RouteZAR workflow docs so each pending task must specify exactly one recommended agent and one recommended model.
  Scope: Documentation only. If a task would need a second model for review, polish, or follow-up analysis, that work must now be split into a separate task before execution.

- RZ-DOCS-002 - Agent and model routing plan. Added Gemini in Android Studio to the RouteZAR agent steering guide and documented cost-aware model routing for Codex GPT-5.4/GPT-5.5 plus Claude Sonnet 4.6/Opus 4.7.
  Scope: Planning documentation only. GPT-5.4 and Sonnet 4.6 are the regular defaults; GPT-5.5 and Opus 4.7 are reserved for high-risk persistence, balance, deduction, migration, or architecture decisions.

- RZ-DOCS-001 - Align RouteZAR docs workflow. Created the root-level RouteZAR documentation set (`CONTEXT.md`, `ARCHITECTURE.md`, `DONE_TASKS.md`, `BUGS.md`, `CLAUDE.md`, `GEMINI.md`) and rewrote `PLAN.md` into the Pending/Done/Parking Lot workflow used by the other apps.
  Scope: Documentation only. RouteZAR is a single-app Android repo, so root docs now serve as the app-local source of truth; no Kotlin, Gradle, DataStore, WorkManager, or UI behavior changed.

- RZ-HOME-001 - Home page cleanup. Removed the Home-page skip-deductions control while keeping it in Settings, and styled the title so `ZAR` in `RouteZAR` is orange.
  Scope: Home remains the main balance, top-up, manual-trip, forecast, calendar, recent-trips, and settings entry point.

- RZ-APPICON-001 - App logo cleanup. Removed excess white padding from the app logo and regenerated adaptive launcher icons so the logo fits the icon frame better.
  Scope: Asset-only cleanup through the root `assets/` inputs and generated Android launcher resources.

- RZ-CALENDAR-000 - Calendar button and read-only calendar view. Added a Calendar button beside Settings on Home, copied `assets/calendar.png` into app resources, and created a Calendar screen.
  Scope: Calendar V1 shows scheduled weekdays, weekends/non-workdays, a 2026 local holiday list, and today's highlighted date. Selecting unavailable days is still pending as `RZ-CALENDAR-001`.

- RZ-DEDUCTIONS-002 - Revert automatic deduction V1. Added Settings recovery controls that can revert the whole day, morning deduction, or evening deduction and block selected periods from re-running that same day.
  Scope: V1 works at morning/evening period level because automatic deductions currently store period dates and amounts, not per-leg transaction history. Per-leg reversal is pending as `RZ-DEDUCTIONS-001`.

- RZ-AUTOMATION-001 - Skip deductions auto-reset. Migrated the older boolean skip state into a dated skip key and made skip deductions apply only when the stored skip date matches today.
  Scope: Startup migration and WorkManager deduction paths both defensively clean legacy skip state. The Settings switch remains the user-facing control.

- RZ-PERSIST-001 - One-time local persisted state reset and startup balance invariant. Reset stale local persisted state to a clean `0` balance and documented the rule that startup code must never write balance unconditionally.
  Scope: `TransportPreferences` remains the single balance source of truth. Normal balance changes go through top-up, manual trip, manual trip reversal, automatic deduction, deduction revert, or explicitly guarded migration/test-only force-set paths.
