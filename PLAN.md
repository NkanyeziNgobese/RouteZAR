# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Each pending task must map to exactly one recommended agent and exactly one recommended model. If a task would need a second model for review, polish, or deeper analysis, split that work into a separate task instead of assigning multiple models to one task.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Visible balance history for manual commute deductions, calendar-driven unavailable days, and future trip planning.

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
Use the best-fit regular model first. For RouteZAR planning, GPT-5.4 and Sonnet 4.6 are the normal peer choices. Treat GPT-5.5 and Opus 4.7 as premium spend, and do not assign them unless the task risk genuinely warrants that tier; if it does, define a separate higher-tier task explicitly.

## Pending Tasks

### RZ-TRIPS-003 - Show manual commute deductions in visible trip history

Status: Pending
Recommended agent: Codex
Recommended model: GPT-5.5
Agent rationale: Requires a user-facing history model that explains each balance drop, not just a raw deduction button.

Objective:
Give the user clear visibility into how the remaining balance decreases by recording manual commute deductions alongside once-off trips in one readable history.

Context:
Current `manual_trips_json` only stores generic manual trips. Recent Trips cannot explain manual morning/evening commute deductions because those records do not exist yet. The user explicitly wants better visibility into the amount left and how it decreases with each trip.

Requirements:
- Extend or replace the current manual-trip history model so each entry records source metadata at minimum: once-off trip vs configured Morning commute vs configured Evening commute.
- Preserve or migrate existing trip history safely. Older once-off trips must remain readable and reversible where supported.
- Show each entry in Recent Trips with a clear label, date/time, amount, and enough context to distinguish commute deductions from ad hoc trips.
- Persist a balance snapshot or equivalent display data if needed so the UI can show the amount left after that trip without brittle recomputation. If a historical snapshot is used, label it as the recorded balance at the time of the deduction.
- Reuse one correction/reversal model for visible manual history where feasible instead of maintaining separate refund behavior for once-off trips and manual commute buttons.
- Keep balance mutations atomic and ensure reversal cannot refund the same history entry twice.

Files likely affected:
- `app/src/main/java/com/example/routezar/ManualTrip.kt`
- `app/src/main/java/com/example/routezar/TransportPreferences.kt`
- `app/src/main/java/com/example/routezar/RecentTripsScreen.kt`
- `app/src/main/java/com/example/routezar/MainActivity.kt`
- `app/src/androidTest/java/com/example/routezar/TransportPreferencesTest.kt`
- `ARCHITECTURE.md`
- `CONTEXT.md`
- `DONE_TASKS.md`

Acceptance criteria:
- Triggering a manual Morning or Evening deduction creates one visible history entry and one balance change.
- Existing Add Trip entries still render correctly after the history-model change.
- Recent Trips makes commute deductions and remaining-balance changes clearer than the current generic manual-trip list.
- Reversing a visible manual entry restores the exact deducted amount once.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest`.
- Manual Android smoke: create once-off and commute deductions, inspect Recent Trips ordering and labels, reverse one entry, and confirm the exact refund.

Documentation updates:
- Update `CONTEXT.md` with the new trip-history behavior and visibility expectations.
- Update `ARCHITECTURE.md` with the new history model and any migration notes.
- Move to Done after completion with a compressed two-line summary.

### RZ-CALENDAR-001 - Schedule unavailable workdays from calendar

Status: Pending / Lower priority after RZ-TRIPS-003
Recommended agent: Codex
Recommended model: GPT-5.4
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
- Do not silently change commute-deduction eligibility or manual-trip behavior until unavailable-day effects are explicitly implemented.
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
- Existing balance, fare settings, and whichever deduction/history flows are current at implementation time are unaffected.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest` if DataStore or WorkManager behavior changes.
- Manual Android smoke: open Calendar, toggle a date, navigate months/back, reopen app, confirm persisted state.

Documentation updates:
- Update `CONTEXT.md` with the new calendar behavior.
- Update `ARCHITECTURE.md` with any new DataStore keys or deduction boundary changes.
- Move to Done after completion with a compressed two-line summary.

### RZ-TRIPS-001 - Add trip on a custom future date through calendar

Status: Pending / Lower priority after RZ-TRIPS-003
Recommended agent: Codex
Recommended model: GPT-5.4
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

Status: Pending / Blocked by RZ-TRIPS-003, RZ-CALENDAR-001, and RZ-TRIPS-001
Recommended agent: Codex
Recommended model: GPT-5.5
Agent rationale: Requires the unavailable-day model and date-aware trip model to exist first.

Objective:
Allow the user to plan a manual trip on a non-work or unavailable day without forcing the normal workday commute deduction for that day.

Context:
The user wants a non-work or unavailable day to still support a planned trip deduction, but not the normal workday commute deduction. This means planned manual trips and configured commute deductions must remain separate concepts even after the app moves to manual-first deduction control.

Requirements:
- Manual planned trips may be saved on unavailable days, weekends, and holidays.
- Saving a planned trip deducts only the trip's manual amount.
- The normal commute-deduction flow must not treat a planned manual trip as proof that a workday commute deduction should also be applied.
- Calendar and Recent Trips copy should distinguish manual planned trips from scheduled workday deductions.

Acceptance criteria:
- A manual trip can be planned on an unavailable day.
- Only the manual trip amount is deducted.
- Morning/evening commute-deduction state remains separate from planned manual trips.
- Docs clearly describe the separation between manual trips and work deductions.

Verification:
- Run `.\gradlew.bat test`.
- Run `.\gradlew.bat connectedAndroidTest` if persistence or WorkManager behavior changes.
- Manual Android smoke across a weekday unavailable date and a weekend date.

Documentation updates:
- Update `CONTEXT.md` and `ARCHITECTURE.md`.
- Move to Done after completion with a compressed two-line summary.

---

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Per-leg automatic deduction reversal only if background automatic deductions are deliberately reintroduced after the manual-first commute model.
- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
