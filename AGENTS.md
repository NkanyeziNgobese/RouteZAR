# Agent Workflow & Rules for RouteZAR

This document defines the operating workflow for AI agents and contributors working on RouteZAR.

**Critical rule: nothing should be implemented if it is not in `PLAN.md`.**

## Documentation Model
This repository contains two independently installable Android applications. The root docs cover `:app` (RouteZAR transport) and `:route` (Route accountability). The Route setup guide lives in `route/README.md`.

- `PLAN.md` - pending implementation tasks only
- [`AGENT_ROUTING.md`](AGENT_ROUTING.md) - agent selection, model tiers, and escalation rules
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
- Use the [Agent Routing guide](AGENT_ROUTING.md) to choose the agent and model and record the reason for a premium assignment.

## Completion Rules
When a task is completed:

- Remove it from Pending in `PLAN.md`.
- Add a compressed two-line summary to `DONE_TASKS.md`.
- Update `CONTEXT.md` when product state or handoff context changes.
- Update `ARCHITECTURE.md` when screen ownership, persistence, WorkManager behavior, navigation, model shape, or balance boundaries change.
- Update `BUGS.md` when a recurring or high-impact bug is fixed.
- Summarize changed files, implemented behavior, verification, and next recommended steps.

## RouteZAR Transport Engineering Guardrails (`:app`)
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
