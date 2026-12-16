# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Use the [Agent Routing guide](AGENT_ROUTING.md) to choose exactly one recommended agent and one recommended model per pending task. Give work that needs a second model its own task ID.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Weekend and holiday commute deduction bypass with settings override (RZ-DEDUCTIONS-005, RZ-DEDUCTIONS-006).

## Pending Tasks

- **RZ-DEDUCTIONS-005** - Persistent manual commute override state and Settings UI
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-6.1 Terra
  - **Description**: Implement a persistent, dated manual commute override in DataStore and expose it conditionally in the settings screen.
  - **Scope**:
    - Add `MANUAL_COMMUTE_OVERRIDE_DATE_KEY = stringPreferencesKey("manual_commute_override_date")` to `TransportPreferences.kt` companion object.
    - Implement `manualCommuteOverrideTodayFlow: Flow<Boolean>` that returns `true` if the stored key matches `DeductionDayKey.today()`.
    - Implement `saveManualCommuteOverrideToday(enabled: Boolean)` that saves `DeductionDayKey.today()` when `enabled` is `true`, and removes the key otherwise.
    - In `SettingsScreen.kt`, check if today is a weekend (using `DeductionDayKey.isWeekend(LocalDate.now())`) or a holiday (checking `LocalHolidays[LocalDate.now()]`).
    - If today is a weekend or holiday, show a context-aware Card and Switch under the Commute Controls section: "Enable Commute Today" (labeled "Commute Override Active" when enabled) that toggles the `saveManualCommuteOverrideToday` flow.
    - Add instrumented tests in `TransportPreferencesTest.kt` to verify that the override key is correctly saved, read, cleared, and naturally expires on a future date.

- **RZ-DEDUCTIONS-006** - Home screen commute bypass and override integration
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-6.1 Terra
  - **Description**: Hide commute deductions on weekends/holidays unless the today-only settings override is enabled, displaying custom visual states on Home.
  - **Scope**:
    - In `MainActivity.kt` (`RouteZARHomeScreen`), collect `manualCommuteOverrideTodayFlow` as state.
    - Determine if today is a weekend or public holiday.
    - If today is a weekend or public holiday AND the manual commute override is NOT active:
      - Hide the leg deduction row and "Deduct" button in `ManualCommuteControlsCard`.
      - Show a clean, premium card state stating: "No commute scheduled today" (exactly this text, without any subtitles, holiday details, or Settings navigation/instructions).
    - If today is a weekend or public holiday AND the manual commute override IS active:
      - Display the next commute leg deduction row normally.
      - Add a small premium tag or indicator: "Commute override active" or "Weekend/Holiday commute enabled".
    - Ensure the "Undo" button continues working normally if a leg is deducted on a weekend/holiday.
    - Run instrumented Compose tests to verify Home Screen state rendering on weekdays, weekends, and holidays, both with and without the override.

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Per-leg automatic deduction reversal only if background automatic deductions are deliberately reintroduced after the manual-first commute model.
- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
