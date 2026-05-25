# RouteZAR Done Tasks

Completed-task history for RouteZAR. Active tasks live in `PLAN.md`.

When a task is completed, remove it from Pending in `PLAN.md` and add a compressed two-line summary here.

## Done Tasks

- RZ-DOCS-001 - Align RouteZAR docs workflow. Created the root-level RouteZAR documentation set (`CONTEXT.md`, `ARCHITECTURE.md`, `DONE_TASKS.md`, `BUGS.md`, `CLAUDE.md`, `GEMINI.md`) and rewrote `PLAN.md` into the Pending/Done/Parking Lot workflow used by the other apps.
  Scope: Documentation only. RouteZAR is a single-app Android repo, so root docs now serve as the app-local source of truth; no Kotlin, Gradle, DataStore, WorkManager, or UI behavior changed.

- RZ-HOME-001 - Home page cleanup. Removed the Home-page skip-deductions control while keeping it in Settings, and styled the title so `ZAR` in `RouteZAR` is orange.
  Scope: Home remains the main balance, top-up, manual-trip, forecast, calendar, recent-trips, and settings entry point.

- RZ-APPICON-001 - App logo cleanup. Removed excess white padding from the app logo and regenerated adaptive launcher icons so the logo fits the icon frame better.
  Scope: Asset-only cleanup through the root `assets/` inputs and generated Android launcher resources.

- RZ-CALENDAR-000 - Calendar button and read-only calendar view. Added a Calendar button beside Settings on Home, copied `assets/calendar.png` into app resources, and created a Calendar screen.
  Scope: Calendar V1 shows scheduled weekdays, weekends/non-workdays, a 2026 local holiday list, and today's highlighted date. Selecting unavailable days is still pending as `RZ-CALENDAR-001`.

- RZ-DEDUCTIONS-002 - Revert automatic deduction V1. Added Settings recovery controls that can revert the whole day, morning deduction, or evening deduction and block selected periods from re-running that same day.
  Scope: V1 works at morning/evening period level because automatic deductions currently store period dates and amounts, not per-leg transaction history. Per-leg reversal is pending as `RZ-DEDUCTIONS-001`.

- RZ-AUTOMATION-001 - Skip deductions auto-reset. Migrated the older boolean skip state into a dated skip key and made skip deductions apply only when the stored skip date matches today.
  Scope: Startup migration and WorkManager deduction paths both defensively clean legacy skip state. The Settings switch remains the user-facing control.

- RZ-PERSIST-001 - One-time local persisted state reset and startup balance invariant. Reset stale local persisted state to a clean `0` balance and documented the rule that startup code must never write balance unconditionally.
  Scope: `TransportPreferences` remains the single balance source of truth. Normal balance changes go through top-up, manual trip, manual trip reversal, automatic deduction, deduction revert, or explicitly guarded migration/test-only force-set paths.
