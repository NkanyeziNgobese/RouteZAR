# Gemini Instructions for RouteZAR

Use `AGENTS.md` as the authoritative workflow. This file exists so Gemini / Antigravity-style agents land on the same documentation process as Codex and Claude.

## Read Before Work
- `AGENTS.md`
- `CONTEXT.md`
- `PLAN.md`
- `DONE_TASKS.md`
- `ARCHITECTURE.md` for structural, persistence, scheduling, routing, or model changes
- `BUGS.md` before debugging or changing a path that resembles a prior bug

## Best Fit
Gemini / Antigravity is best used here for UI/UX polish, visual hierarchy, calendar affordances, screen spacing, and user-facing copy once the required behavior is already clear.

## Non-Negotiables
- No implementation happens unless the task is in `PLAN.md`.
- Completed tasks move out of `PLAN.md` and into `DONE_TASKS.md`.
- Do not broaden app behavior during visual polish.
- Preserve existing Compose, DataStore, and WorkManager boundaries unless a planned task explicitly changes them.
- If product-state or UI workflow changes, update `CONTEXT.md` in the same task.
