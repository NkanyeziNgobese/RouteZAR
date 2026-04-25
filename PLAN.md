# RouteZAR Development Plan

**Important Governance Rule:** All implementations must follow this plan. If a requested task is not listed here, it must be added to this document before any implementation begins.

## Current UX / UI cleanup
- [x] **Home page cleanup**
  - [x] Remove the **Skip Deductions Today** box from the Home page.
  - [x] Keep the **Skip Deductions Today** control in **Settings**.
  - [x] At the top where RouteZAR is written, make the ZAR part of RouteZAR orange (#FFA500)
- [ ] **App Logo cleanup**
  - [ ] Remove white padding from the app logo.
  - [ ] Ensure the logo fits well in the adaptive icon.

## Calendar / workday visibility
- [x] **Calendar button + calendar view**
  - [x] Next to the **Settings** icon/button on the Home page, add a **Calendar** button.
  - [x] Use the `calendar.png` found in the root `assets/` folder.
  - [x] Build a **Calendar view/screen**.
  - [x] In the calendar view, provide a clear view of:
    - [x] Days scheduled to work.
    - [x] Holidays.
    - [x] Mark the current day

## Recovery / correction tools
- [x] **Revert deduction (in Settings)**
  - [x] Enable the ability to revert a deduction.
  - [x] The UI should clearly indicate whether reverting the whole day or a specific deduction period.
  - [x] Handle use cases such as:
    - [x] Getting a lift.
    - [x] Forgetting to enable skip deductions.
  - Note: the current automatic deduction engine records morning/evening periods, not true per-leg transaction history. Version 1 reverts those periods and blocks same-day re-runs.

## Automation / deductions
- [x] **Skip deductions auto-reset**
  - [x] Skip deductions should automatically disable after skipping deductions for one day.

## Bug fixes / local reset
- [x] **One-time local persisted state reset**
  - [x] Confirm why the stale R205 balance is still shown.
  - [x] Reset local persisted state to a clean balance of 0.0.
  - [x] Ensure no startup logic keeps forcing the balance after the reset.

## Future planning
- [ ] *(Add future tasks here)*
