# Claude Instructions for RouteZAR

Use `AGENTS.md` as the authoritative workflow. This file exists so Claude-style agents land on the same documentation process as Codex and Gemini.

## Read Before Work
- `AGENTS.md`
- `CONTEXT.md`
- `PLAN.md`
- `DONE_TASKS.md`
- `ARCHITECTURE.md` for structural, persistence, scheduling, routing, or model changes
- `BUGS.md` before debugging or changing a path that resembles a prior bug

## Best Fit
Claude Code is best used here for product-model decisions, architecture choices, persistence model design, and task decomposition where a choice is expensive to reverse.

## Non-Negotiables
- No implementation happens unless the task is in `PLAN.md`.
- Completed tasks move out of `PLAN.md` and into `DONE_TASKS.md`.
- Balance writes must respect the `TransportPreferences` mutation boundary.
- Startup must never write balance unconditionally.
- If architecture or product-state changes, update `ARCHITECTURE.md` and/or `CONTEXT.md` in the same task.
