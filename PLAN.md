# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Each pending task must map to exactly one recommended agent and exactly one recommended model. If a task would need a second model for review, polish, or deeper analysis, split that work into a separate task instead of assigning multiple models to one task.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Route exercise routines in a separate application module. Preserve the transport app.

Existing commute track: Weekend and holiday commute deduction bypass with settings override (RZ-DEDUCTIONS-005, RZ-DEDUCTIONS-006).

## Agent Steering Guide
Codex is the default for implementation, Kotlin/Compose wiring, persistence changes, WorkManager logic, tests, and docs patches.

Gemini / Antigravity is best for UI/UX polish, visual hierarchy, spacing, and copy refinement once the required behavior is already clear.

Gemini in Android Studio is best for IDE-native Android assistance: Gradle sync/build errors, Compose previews, Android Studio inspections, localized Kotlin refactors, and quick UI iteration where the IDE context is useful. It should not own persistence, balance, deduction, or architecture changes unless the task explicitly says so.

Claude Code is best for deeper product, model, architecture, or long-term workflow decisions where a choice is expensive to reverse.

Every agent must follow the same plan-first rule: if the requested task is not in Pending, add it to Pending before implementation.

## Model Cost Routing Guide
Choose one model when defining the task, then keep that task on that model. If the work later proves to need a stronger or different model, stop and create a separate follow-up task instead of switching models mid-task.

As of May 25, 2026, RouteZAR planning treats GPT-5.4 and Claude Sonnet 4.6 as roughly cost-comparable regular models. GPT-5.5 is a premium model relative to both and should be assigned only when the task risk, complexity, or reversibility justifies the extra spend. Opus-class models remain premium choices above the regular tier and should be assigned only when the task risk or reversibility justifies that step up.

Codex model routing:
- Default: GPT-5.4 for normal implementation, docs, tests, localized Compose work, routine bug fixes, and straightforward DataStore reads/writes.
- Use GPT-5.5 only for premium-tier tasks such as balance-affecting migrations, deduction-history redesign, WorkManager/deduction correctness, cross-cutting refactors, unclear failures after a GPT-5.4 task, or final review tasks for high-risk money/persistence changes.

Claude model routing:
- Default: Sonnet 4.6 for normal planning, product review, architecture notes, task decomposition, and second-pass docs review.
- Use Opus 4.7 when defining tasks for expensive-to-reverse decisions, ambiguous product architecture, deduction-history modeling, migration strategy, or independent review tasks before implementing high-risk balance/persistence work.

Gemini routing:
- Use Gemini / Antigravity for product-surface polish once behavior is already specified.
- Use Gemini in Android Studio for Android IDE context, previews, Gradle diagnostics, and small localized Android refactors.
- Avoid using Gemini as the primary decision-maker for balance, deduction, or persistence model changes unless Codex or Claude has already defined the model in the plan.

Split-task triggers:
- The change can create incorrect money/balance state.
- The change introduces or migrates persisted data.
- The change alters automatic deduction timing, idempotency, skip, or revert behavior.
- The task spans multiple screens plus storage.
- The first implementation attempt fails tests in a way that is not immediately explained.
- The decision is hard to reverse after user data exists.

Cost-control rule:
- Use the best-fit regular model first. For RouteZAR planning, GPT-5.4 and Sonnet 4.6 are the normal peer choices. Treat GPT-5.5 and Opus 4.7 as premium spend, and do not assign them unless the task risk genuinely warrants that tier; if it does, define a separate higher-tier task explicitly.

## Pending Tasks

- **RZ-ROUTE-001** - Add an isolated :route Android app using this project's SDK and Compose catalog. Keep :app and transport_prefs intact. Include a build guide and launcher.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-002** - Implement pure timed session state and JVM tests. Include standard, short and priority variants, pause, extend, skip rest, elapsed-only accounting and a separate review step.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-003** - Persist session checkpoints, plan settings and daily completion in Route private storage. Test restoration, rollover and morning-only eligibility.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-004** - Build Compose Today, plan editor, timer, review and history. Support exercise timing in minutes and seconds and effort entry. No laptop-side completion.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-005** - Add opt-in daily afternoon alarm with acknowledgement, preparation deadline, start escalation, completion reminder and explicit override. Include reboot recovery and permission diagnostics.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-006** - Supply a private, optional Firebase Realtime Database integration for a morning receipt and a read-only consumer example. Keep other habits out of the gate. No project secrets.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4

- **RZ-ROUTE-007** - Verify Gradle tests and debug assembly, then smoke test alarms on a physical phone. Verify both clients with the intended private Firebase project before enabling the AlgoRecall gate.
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4


- **RZ-DEDUCTIONS-005** - Persistent manual commute override state and Settings UI
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-5.4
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
  - **Recommended Model**: GPT-5.4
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
