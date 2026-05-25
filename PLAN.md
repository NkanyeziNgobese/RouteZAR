# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Calendar-driven trip planning and unavailable-day scheduling.

## Agent Steering Guide
Codex is the default for implementation, Kotlin/Compose wiring, persistence changes, WorkManager logic, tests, and docs patches.

Gemini / Antigravity is best for UI/UX polish, visual hierarchy, spacing, and copy refinement once the required behavior is already clear.

Claude Code is best for deeper product, model, architecture, or long-term workflow decisions where a choice is expensive to reverse.

Every agent must follow the same plan-first rule: if the requested task is not in Pending, add it to Pending before implementation.

## Pending Tasks

### RZ-CALENDAR-001 - Schedule unavailable workdays from calendar

Status: Pending
Recommended agent: Codex
Agent rationale: Requires local persistence, calendar UI state, and deduction-calendar semantics.

Objective:
Let the user mark otherwise scheduled workdays as unavailable directly from the calendar view by clicking those days.

Context:
The current calendar view is read-only. It highlights weekdays as scheduled workdays, weekends as non-workdays, holidays as non-workdays, and today with an orange border. The existing plan explicitly calls for scheduling unavailable workdays from this screen.

Requirements:
- Add a persisted unavailable-day model keyed by date.
- Let the user toggle a future or current workday as unavailable from `CalendarScreen`.
- Clearly distinguish unavailable workdays from regular workdays, weekends, holidays, and today.
- Keep weekends and holidays non-workday by default.
- Do not silently change the automatic deduction engine until the unavailable-day deduction behavior is explicitly implemented.
- Update `CONTEXT.md` and `ARCHITECTURE.md` if new persistence keys or scheduling semantics are added.

Files likely affected:
- `app/src/main/java/com/example/routezar/CalendarScreen.kt`
- `app/src/main/java/com/example/routezar/TransportPreferences.kt`
- `app/src/main/java/com/example/routezar/DeductionWorker.kt` only if deduction behavior is deliberately changed
- `ARCHITECTURE.md`
- `CONTEXT.md`
- `DONE_TASKS.md`

Acceptance criteria:
- Tapping a supported date toggles unavailable state and persists across app restart.
- Calendar visuals make unavailable dates obvious without hiding holiday/weekend meaning.
- Past-date behavior is explicit and documented if blocked.
- Existing calendar month navigation still works.
- Existing balance, fare settings, skip-today, and revert flows are unaffected.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest` if DataStore or WorkManager behavior changes.
- Manual Android smoke: open Calendar, toggle a date, navigate months/back, reopen app, confirm persisted state.

Documentation updates:
- Update `CONTEXT.md` with the new calendar behavior.
- Update `ARCHITECTURE.md` with any new DataStore keys or deduction boundary changes.
- Move to Done after completion with a compressed two-line summary.

### RZ-TRIPS-001 - Add trip on a custom future date through calendar

Status: Pending
Recommended agent: Codex
Agent rationale: Crosses home Add Trip UX, calendar selection mode, manual-trip model, and persistence.

Objective:
Change Add Trip so the user is taken to a calendar-configured trip flow and can choose the date for a planned trip.

Context:
The current Add Trip dialog records a manual trip immediately for the current timestamp. The requested future flow should route through the calendar, block past-date selection, and create the trip for the chosen date.

Requirements:
- From Home > Add Trip, open the calendar in add-trip mode.
- Do not allow choosing past dates.
- Let the user choose a date, enter trip details, and save the trip.
- Persist enough date metadata that Recent Trips can show the intended trip date rather than only the creation timestamp.
- Preserve the existing immediate manual-trip behavior only if a deliberate fallback is specified in the implementation.
- Update docs for any manual-trip storage shape change.

Files likely affected:
- `app/src/main/java/com/example/routezar/MainActivity.kt`
- `app/src/main/java/com/example/routezar/CalendarScreen.kt`
- `app/src/main/java/com/example/routezar/ManualTrip.kt`
- `app/src/main/java/com/example/routezar/TransportPreferences.kt`
- `app/src/main/java/com/example/routezar/RecentTripsScreen.kt`
- `ARCHITECTURE.md`
- `CONTEXT.md`
- `DONE_TASKS.md`

Acceptance criteria:
- Add Trip enters a calendar-driven date selection flow.
- Past dates cannot be selected for a new trip.
- Saving a trip deducts the trip amount once and creates one recent-trip record.
- Recent Trips shows the planned trip date clearly.
- Existing trip reversal still refunds the correct amount and removes the trip record.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest` if DataStore behavior changes.
- Manual Android smoke: add future trip, confirm balance, Recent Trips, and reverse flow.

Documentation updates:
- Update `CONTEXT.md` and `ARCHITECTURE.md` for the date-aware manual-trip flow.
- Move to Done after completion with a compressed two-line summary.

### RZ-TRIPS-002 - Allow planned trips on unavailable or non-work days without work deductions

Status: Pending / Blocked by RZ-CALENDAR-001 and RZ-TRIPS-001
Recommended agent: Codex
Agent rationale: Requires the unavailable-day model and date-aware trip model to exist first.

Objective:
Allow the user to plan a manual trip on a non-work or unavailable day while keeping recurring work deductions disabled for that day.

Context:
The user wants a non-work or unavailable day to still support a planned trip deduction, but not the normal work deductions. This means manual trips and automatic commute deductions must remain separate concepts.

Requirements:
- Manual planned trips may be saved on unavailable days, weekends, and holidays.
- Saving a planned trip deducts only the trip's manual amount.
- The automatic work deduction engine must not treat a planned manual trip as proof that work deductions should run.
- Calendar and Recent Trips copy should distinguish manual planned trips from scheduled workday deductions.

Acceptance criteria:
- A manual trip can be planned on an unavailable day.
- Only the manual trip amount is deducted.
- Morning/evening automatic deduction guards remain independent.
- Docs clearly describe the separation between manual trips and work deductions.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest` if persistence or WorkManager behavior changes.
- Manual Android smoke across a weekday unavailable date and a weekend date.

Documentation updates:
- Update `CONTEXT.md` and `ARCHITECTURE.md`.
- Move to Done after completion with a compressed two-line summary.

### RZ-DEDUCTIONS-001 - Per-leg deduction reversal

Status: Pending
Recommended agent: Codex
Agent rationale: Requires careful persistence changes to avoid corrupting balance history.

Objective:
Implement version 2 of deduction reversal so individual trip legs can be reversed instead of only whole morning/evening deduction periods.

Context:
The current automatic deduction engine records morning/evening deduction dates and amounts, not true per-leg transaction history. Settings can revert a whole day, morning, or evening period and block same-day re-runs. Per-leg reversal needs a transaction-like model before the UI can truthfully expose it.

Requirements:
- Introduce a transaction or deduction-history model that records individual automatic deduction legs.
- Preserve existing period-level guards during migration.
- Let Settings reverse one recorded leg without pretending older period-only history has per-leg detail.
- Keep balance mutation atomic inside `TransportPreferences`.
- Document migration behavior for existing users.

Files likely affected:
- `app/src/main/java/com/example/routezar/TransportPreferences.kt`
- `app/src/main/java/com/example/routezar/FareSettings.kt`
- `app/src/main/java/com/example/routezar/SettingsScreen.kt`
- `app/src/androidTest/java/com/example/routezar/TransportPreferencesTest.kt`
- `ARCHITECTURE.md`
- `CONTEXT.md`
- `DONE_TASKS.md`

Acceptance criteria:
- New automatic deductions record leg-level history.
- A selected leg can be refunded exactly once.
- Period-level same-day idempotency still prevents duplicate automatic deductions.
- Older period-only deduction state remains safe and does not get fake per-leg rows.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest`.
- Manual Android smoke: trigger or simulate deductions, reverse one leg, confirm balance and diagnostics.

Documentation updates:
- Update `ARCHITECTURE.md` with the new deduction-history model.
- Update `CONTEXT.md` with the new recovery behavior.
- Move to Done after completion with a compressed two-line summary.

---

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
