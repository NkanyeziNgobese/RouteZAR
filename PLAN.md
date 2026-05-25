# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Each pending task must map to exactly one recommended agent and exactly one recommended model. If a task would need a second model for review, polish, or deeper analysis, split that work into a separate task instead of assigning multiple models to one task.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Future trip planning and non-workday trip rules.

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

_No pending tasks. Add the next planned task here before implementation starts._

---

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Per-leg automatic deduction reversal only if background automatic deductions are deliberately reintroduced after the manual-first commute model.
- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
