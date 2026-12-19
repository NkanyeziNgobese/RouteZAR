# RouteZAR Context

## Purpose
This file is the durable handoff for RouteZAR work.

- Use it for current product state, live decisions, local constraints, and recent handoff notes.
- `PLAN.md` tracks pending tasks only; it does not replace this context file or `ARCHITECTURE.md`.
- Root docs cover both independently installable apps, `:app` (RouteZAR transport) and `:route` (Route accountability).
- Planning now enforces one model per task. If review, polish, or follow-up analysis needs a different model, that work must be split into a separate task first.
- The [Agent Routing guide](AGENT_ROUTING.md) owns model tiers, agent selection and escalation for pending tasks.

## Route feature branch handoff

- **Production state (after RZ-ROUTE-014)** — Route runs on Room. One process owner establishes durable ownership, the Compose interface reads coordinator-backed state, and the prototype journal, alarm, playback service and Firebase publisher no longer write. The afternoon alarm is paused with an in-app status until the M2 alarm work. Earlier text in this section describes the original prototype. [Route setup](route/README.md)
- **Audited verification** — At `926665694d7060328df12e7721ba70e842737a22`, the audit recorded 7 Route JVM tests, 5 JavaScript tests, debug assembly and 82 transport JVM tests passing. Lint failed at `InvalidFragmentVersionForActivityResult`. Intended-phone alarm/audio, connected runtime checks and private Firebase/AlgoRecall behavior are pending.
- **RZ-ROUTE-008 complete** - GitHub Actions run 49808530753 passed at commit fb7ad6c7b6fb123252d43f431aab67f82a44ee84 with a Java 17.0.21.1 launcher and a Temurin Java 21 daemon. Node tests, Route JVM tests, lint, debug assembly and transport JVM tests passed. Notification grant/deny callback verification remains under RZ-ROUTE-007.
- **Pending implementation** — The roadmap puts the local engine and Room recovery ahead of full alarm reliability, verifies the selective receipt/AlgoRecall integration, and extends habit management and evidence-based progress. The original `RZ-ROUTE-007` covers intended-phone alarms, with private integration verification in `RZ-ROUTE-027/028`. [Plan](PLAN.md)
- **Proposed boundaries** — Route stays independently installable. Room will own Route’s structured records. Transport continues to use `transport_prefs`. Selective practice activation requires a separate AlgoRecall audit and verified paired clients. Non-exercise execution and historical cloud backfill are deferred. [Architecture](ARCHITECTURE.md#route-proposed-architecture)

## Transport snapshot (`:app`)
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
  - explicit same-day commute deduction controls for the next enabled Morning or Evening leg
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
  - `WorkScheduler.scheduleCommuteReminders(...)` schedules one-time WorkManager jobs with initial delays. Startup keeps existing pending work, Settings changes replace it, and `ReminderWorker` reschedules while reminders remain enabled.
  - `ReminderWorker` only shows notifications on weekdays and only when the next undeducted commute leg belongs to the reminder period.
  - The notification "Log Trip" action routes through `LogTripReceiver`, which records only when the requested period is the next eligible period, using the existing manual commute mutation path.
- Manual commute deductions:
  - App startup cancels legacy `MorningDeduction` and `EveningDeduction` WorkManager jobs.
  - `DeductionWorker` is a compatibility no-op so stale work cannot subtract balance.
  - `TransportPreferences.recordNextManualCommuteLegDeduction(...)` deducts the next eligible leg atomically and guards same-day duplicates with leg progress and legacy period locks.
  - Each new commute deduction creates a visible history entry with leg/source metadata and a balance-after snapshot.
  - `reverseLatestManualCommuteLegDeductionForToday(...)` undoes the most recent deducted leg, with a same-day legacy period fallback. Recent Trips reversal uses the visible entry ID.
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
- Visible balance history includes once-off trips and leg-level manual commute deductions. Legacy commute history can be period-level.

## Key Decisions and Constraints
- DataStore `transport_prefs` is the source of truth for transport state. Do not add parallel balance state.
- App startup may migrate legacy keys, but must never write the balance unconditionally.
- Every balance mutation must be atomic inside one `DataStore.edit` block.
- `forceSetBalance(...)` is test/migration-only and must stay internal.
- WorkManager must not deduct balance. It remains for legacy cancellation/stale-worker no-op compatibility and for reminder notification delivery only.
- Reminder notification actions may deduct through `LogTripReceiver`, but only via the existing period-guarded manual commute mutation boundary.
- Skip Deductions Today is legacy state and no longer has a Settings UI in manual-first mode.
- Manual trips and manual commute deductions are separate concepts even though Recent Trips displays both. A planned manual trip must not imply that commute deductions should run. Planning a trip on a weekend, holiday, or unavailable day deducts only the trip amount and never writes Morning/Evening manual commute state.
- Calendar unavailable days are currently display-only schedule annotations; they do not yet change commute deductions, forecasting, or manual-trip behavior.
- Calendar holidays are currently a static 2026 local list in `Holidays.kt`.

## Important Implementation Notes
- `MainActivity.kt` owns app startup, in-memory navigation, Android 13+ notification permission requests, Home and top-up UI, Add Trip navigation to Calendar, next-leg commute controls and legacy deduction work cancellation.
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

## RZ-ROUTE-009 handoff
- The independent `za.route.domain` model defines stable seed identities, Johannesburg-dated occurrence keys, immutable definition snapshots, separate attempt and outcome lifecycles, and optional template-specific prerequisite bindings. The prototype remains the production path and no new binding is activated.
- RZ-ROUTE-010 owns timer evidence and review readiness; RZ-ROUTE-011 owns durable transactions and reconstruction. The in-memory ledger is not a persistence or concurrent coordination boundary.

## RZ-ROUTE-010 handoff
- The unwired `za.route.domain.timer` engine consumes RZ-ROUTE-009 snapshots. A late callback can settle only the presented interval. Each subsequent interval waits for acknowledgement of foreground presentation, and uncertain recovery requires Resume followed by a new presentation.
- Preserve the checkpoint, interval and suspension evidence, and stable identities in RZ-ROUTE-011. A submission intent still carries `REVIEW_READY`. Atomic completion, same-day reconciliation and Compose presentation wiring are covered by the subsequent repository, coordinator and cutover tasks. [Engine architecture](ARCHITECTURE.md#route-guided-exercise-engine-rz-route-010)

## RZ-ROUTE-011 handoff

- The unwired Room repository stores materialized definitions, dated occurrences, attempts, checkpoints and explicit completions. The engine revision identifies controls. The storage version protects every durable progress update.
- RZ-ROUTE-012 owns the legacy import transaction and unknown provenance. RZ-ROUTE-013 must dispatch Recover on a restored checkpoint before fresh timer events, require Resume and Present to resume credit, and show confirmation only after commit. [Repository and schema](route/room-schema.md)

## RZ-ROUTE-012 handoff

- The unwired Room v2 importer captures and verifies the Route prototype inventory transactionally. It preserves the latest valid editable setup, dated history, an inspection path for pending reviews and partial checkpoints, and diagnostics for rejected or conflicting evidence.
- RZ-ROUTE-013 should use the effective history read and keep legacy recovery distinct from native timer recovery. RZ-ROUTE-014 must fence legacy writers and verify the final durable source fingerprint before enabling Room mutations. [Import boundaries and cutover](route/legacy-import.md)

## RZ-ROUTE-013 handoff

- **Correction verified on 2026-12-18.** A stale active read during overlapping confirmations could reject an attempt already submitted by another coordinator. The rejected confirmation now resolves the original committed result by attempt ID. The forced race and both imported-review regressions passed in the API 37 suite, and both process-stop cases passed separately. Evidence is in `captures/RZ-ROUTE-013_correction_closure.zip`.

- `RouteSessionCoordinator` owns ordered commands for the future Route interface. It recovers durable checkpoints, keeps Review available until explicit submission, resolves committed retries by attempt identity, and expires materialized Johannesburg obligations without creating historical rows.
- Room rechecks effective native and legacy outcomes inside the mutation transaction. Imported reviews are inspection-only, and eligible imported partial sessions can explicitly restart with fresh guided evidence. Schema v2 continues to support the existing v1 upgrade.
- The prototype remains the active production path. RZ-ROUTE-014 owns the final import fence and adapter wiring, including foreground event capture, visible presentation, and handling committed confirmation results. [Coordinator contract, diagrams and integration](route/session-coordinator.md)

## RZ-ROUTE-014 handoff

- **Production state.** `RouteProcessOwner` imports the final `route_v1` inventory under the writer fence, verifies it by read-back and a second identical capture, then commits an insert-only ownership marker with the native configuration in one transaction. After that, nothing reads or writes `route_v1`, which stays as recovery evidence, and there is no fallback to legacy configuration. Commands exist only in the `Ready` state. [Cutover design and diagrams](ARCHITECTURE.md#route-production-cutover-rz-route-014)
- **Configuration.** Exercise identities are opaque, assigned once and preserved through edits, reordering, rename and shared rest changes. Definition versions are immutable and an edit applies to occurrences materialized afterwards. Room v4 adds the configuration and ownership tables. [Schema](route/room-schema.md)
- **Interface.** `RouteController` renders only durable results and dispatches synchronously at the event. Departure interrupts, return shows Resume, and a visible Present restarts credit. Rejected or stale controls show a message. Review, confirmation retry, Saved, History with provenance and imported-review restart are wired.
- **Limitations to carry forward.** (1) The afternoon alarm does not ring, notify or schedule. The setting persists and Today says it is paused. RZ-ROUTE-016 to 019 own delivery and RZ-ROUTE-007 owns physical-phone checks. (2) Evidence is from API 37 emulators. No physical phone was used. (3) The editor has no reorder control (the data model supports ordering). (4) The Firebase publisher is retired. Receipts return only through RZ-ROUTE-020 onward. (5) Independent review of this task has not happened.
- **Next.** RZ-ROUTE-015 verifies the integrated local milestone. Do not start it from this handoff.
