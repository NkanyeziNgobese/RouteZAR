# RouteZAR Bugs Log

This file tracks recurring or high-impact bugs we have fixed, plus the root cause and the effective fix pattern. Read it before debugging similar RouteZAR issues.

## Route session durability (RZ-ROUTE-013)

A stale interval token can make a foreground departure disappear at a timer boundary. A confirmation acknowledgement can also disappear after the transaction commits. The durable coordinator targets departure by attempt, settles with the captured reading against the latest checkpoint, and resolves confirmation retries by persisted identity. Preserve these behaviors when the production adapters adopt the coordinator in RZ-ROUTE-014. [Lifecycle and confirmation contract](route/session-coordinator.md)

A concurrent confirmation could return `STALE_COMMAND` when a second coordinator read an active Review, then tried to recover it after the first coordinator had submitted it. The rejection path now looks up the original completion by attempt ID when the latest checkpoint is submitted. The Room regression pauses the second request after its active read, commits the first request, then verifies that both requests return the same evidence and only one completion exists.

## RZ-BUG-001 - Startup balance was overwritten by hardcoded persisted state

**Symptoms**

- The app could show a stale non-zero balance after startup instead of the user's real or reset balance.
- Resetting local state was not enough if startup logic later wrote a hardcoded balance again.

**Root Causes**

- Balance was treated like seed data instead of persisted user state.
- Startup code had a path that could write balance unconditionally.
- A one-time local reset was needed, but the durable fix was the invariant that startup must not write balance.

**Fix Pattern**

- DataStore key `balance` is authoritative.
- Missing balance defaults to `0`; no startup seeding is allowed.
- Keep `forceSetBalance(...)` internal and use it only for tests or explicitly guarded migrations.
- Add or keep tests proving startup migrations do not affect balance.

**Preventive Checks**

- Search for `forceSetBalance` before any startup or migration change.
- Any production balance change must go through `adjustBalance`, `recordManualTrip`, `reverseManualTrip`, `applyRecurringDeductionIfEligible`, or `revertRecurringDeductionsForToday`.
- If a balance is wrong after restart, inspect startup writes before changing UI rendering.

## RZ-BUG-002 - Skip deductions persisted beyond the intended day

**Symptoms**

- Skip Deductions Today could continue affecting future days.
- Automatic deductions could stay blocked after the user only intended a one-day skip.

**Root Causes**

- The original skip state was a boolean (`skip_today`) without a date.
- A boolean cannot tell whether it was set today or on a previous day.

**Fix Pattern**

- Store `skip_deduction_date` as an ISO local date.
- Treat skip as active only when the stored date equals today's deduction date.
- Migrate legacy `skip_today = true` into today's date once, then remove the legacy key.
- Remove expired skip dates during startup migration.

**Preventive Checks**

- Do not reintroduce boolean-only skip semantics.
- WorkManager paths must remain defensive because workers can run without the app opening first.
- When debugging skipped deductions, compare the stored skip date to the deduction date.

## RZ-BUG-003 - Automatic deductions could duplicate without same-day period guards

**Symptoms**

- Re-running the same automatic deduction path for a period could subtract fare more than once in a day.
- WorkManager retries or repeated calls would be risky without idempotency.

**Root Causes**

- Recurring work is best-effort and may be retried or rescheduled.
- A deduction is a side effect, so it must be guarded by persisted period/date state rather than trusting scheduler timing.

**Fix Pattern**

- Track `last_morning_date` and `last_evening_date`.
- Before deducting, skip when the matching period was already deducted for that date.
- Morning and evening must have independent guards.
- Store the amount deducted for the period so a later revert can refund the historical amount even if fare settings changed.

**Preventive Checks**

- Any new automatic deduction path needs an idempotency key.
- Tests should call the deduction helper twice for the same date and period.
- Revert logic must block same-day reapply after refund.

## RZ-BUG-004 - Partial fare settings could accidentally recreate default deductions

**Symptoms**

- Malformed or partial fare settings risked defaulting missing trip arrays back to the default R44 period total.
- That could cause deductions the user did not explicitly configure.

**Root Causes**

- Blank fare settings should default for first install, but partial persisted JSON is different from no settings.
- Missing arrays inside an existing JSON blob need to mean "no configured legs" rather than "use default commute legs".

**Fix Pattern**

- `FareSettingsJson.deserialize(null or blank)` returns default settings.
- Existing JSON with missing or malformed trip arrays resolves those arrays to empty lists.
- Negative fares normalize to zero.

**Preventive Checks**

- When changing fare JSON, test blank, malformed, partial, empty-list, zero-fare, disabled-leg, and negative-fare cases.
- Do not use default fare legs as a fallback for missing arrays inside already-present JSON.

## Route native configuration identity (RZ-ROUTE-014)

**Symptom.** Any routine edit replaced the identity of every exercise, so progression and history could not follow an exercise across edits. **Root cause.** The staged configuration derived the routine identity from a hash of its serialized content and derived each exercise ID from that hash and its position. **Fix.** Native configuration assigns an opaque identity once and preserves it. Names, durations, position and rest never feed an identity. Tests cover edits, reordering, insertion, removal, reopen and occurrence materialization. **Preserve.** Do not derive an identity from content or position, and keep `routineRevision` separate from the configuration revision so schedule edits do not mint definitions.

**Ownership retry race.** A retry pressed immediately after a failure was ignored because the failed transition job had not finished. The transition now releases itself before it publishes `Failed`. **Stale service day.** A start taken from a stale overview used the previous service day after midnight and was rejected. The controller now takes the day from the same clock the coordinator samples.
