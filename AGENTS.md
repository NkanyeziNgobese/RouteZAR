# Agent Workflow & Rules for RouteZAR

This document defines the operating workflow for AI agents and contributors working on RouteZAR.

**Critical rule: nothing should be implemented if it is not in `PLAN.md`.**

## Documentation Model
RouteZAR is a single-app Android repository, not a multi-app workspace. The root docs are therefore both repo-level and app-local docs:

- `PLAN.md` - pending implementation tasks only
- `DONE_TASKS.md` - compressed completed-task history
- `CONTEXT.md` - current product state and durable handoff
- `ARCHITECTURE.md` - screen ownership, persistence, automation, models, and boundaries
- `BUGS.md` - prior bug patterns, root causes, and fix patterns
- `CLAUDE.md` / `GEMINI.md` - agent-specific entry reminders that defer to this file

## Read-Before-Work Rules
Before meaningful work, read:

- `AGENTS.md`
- `CONTEXT.md`
- `PLAN.md`

For structural, persistence, scheduling, routing, model, or balance-related work, also read:

- `ARCHITECTURE.md`

For bug fixes or debugging, also read:

- `BUGS.md`

For completed-task history or to avoid repeating already-finished work, read:

- `DONE_TASKS.md`

## Planning Rules
- `PLAN.md` is the single source of truth for active work.
- Every implementation task must exist in `PLAN.md` before implementation starts.
- If a requested feature, bugfix, refactor, or docs change is not in `PLAN.md`, add it to Pending first.
- Parking Lot items are not active. Promote them into Pending before implementation.
- Do not silently implement out-of-plan work, even if it seems small.
- Each pending task must name exactly one recommended agent and exactly one recommended model.
- If implementation, review, polish, or follow-up analysis would require a second model, split that work into a separate task with its own task ID before doing it.
- Do not assign supporting agents or supporting models to the same task.
- For RouteZAR planning purposes, treat Claude Sonnet 4.6 and GPT-5.4 as regular-cost peer options unless a newer explicit pricing update is documented.
- Treat GPT-5.5 as a premium model relative to GPT-5.4 and Sonnet 4.6; use it only when the task risk or complexity justifies the higher spend.
- Treat Opus-class assignments as premium choices that need stronger task justification than Sonnet or GPT-5.4.

## Completion Rules
When a task is completed:

- Remove it from Pending in `PLAN.md`.
- Add a compressed two-line summary to `DONE_TASKS.md`.
- Update `CONTEXT.md` when product state or handoff context changes.
- Update `ARCHITECTURE.md` when screen ownership, persistence, WorkManager behavior, navigation, model shape, or balance boundaries change.
- Update `BUGS.md` when a recurring or high-impact bug is fixed.
- Summarize changed files, implemented behavior, verification, and next recommended steps.

## RouteZAR Engineering Guardrails
- `TransportPreferences.kt` is the persistence boundary for transport state.
- DataStore `transport_prefs` is the authoritative local store.
- Startup code must never write balance unconditionally.
- Balance mutations must remain atomic inside one `DataStore.edit` call.
- Approved balance mutation paths are `adjustBalance`, `recordManualTrip`, `reverseManualHistoryEntry`, legacy compatibility `reverseManualTrip`, `recordManualCommuteDeduction`, `reverseManualCommuteDeductionForToday`, legacy compatibility `applyRecurringDeductionIfEligible`, legacy compatibility `revertRecurringDeductionsForToday`, and internal guarded `forceSetBalance` for tests/migrations only.
- WorkManager must not deduct balance; it remains only for cancelling/no-oping legacy automatic deduction work.
- Morning and evening manual commute deductions must stay independently idempotent by date.
- Manual trips and manual commute deductions are separate concepts even though Recent Trips displays both in one visible history.

## Verification
Prefer the narrowest verification that proves the task:

```powershell
.\gradlew.bat test
.\gradlew.bat connectedAndroidTest
```

Use `connectedAndroidTest` for DataStore, WorkManager, and Android-runtime behavior. Compose UI changes should also receive a manual Android smoke test when feasible.
