# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Each pending task must map to exactly one recommended agent and exactly one recommended model. If a task would need a second model for review, polish, or deeper analysis, split that work into a separate task instead of assigning multiple models to one task.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md` rather than keeping completed checklists inline here. For RouteZAR-only changes, update root docs first because this repository is a single Android app: `ARCHITECTURE.md` for architecture, persistence, routing, or model changes; `CONTEXT.md` for product-state or handoff changes; and `DONE_TASKS.md` for completed-task history.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
No active focus track. RZ-DEDUCTIONS-004 shipped per-leg manual commute deductions and the next-leg Home commute UI.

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

### RZ-FORECAST-001 — Premium shortfall breakdown and forecast calendar view

**Recommended agent:** Codex  
**Recommended model:** GPT-5.4

**Goal:** Redesign `ForecastScreen` with a premium numeric shortfall breakdown and a read-only calendar that visually marks exactly which days are counted in the projection. Remove all explanatory prose from the screen.

---

#### 1. New file — `Holidays.kt`

Create `app/src/main/java/com/example/routezar/Holidays.kt`:

```kotlin
package com.example.routezar

import java.time.LocalDate

internal val LocalHolidays: Map<LocalDate, String> = mapOf(
    LocalDate.of(2026, 1, 1)  to "New Year's Day",
    LocalDate.of(2026, 3, 21) to "Human Rights Day",
    LocalDate.of(2026, 4, 3)  to "Good Friday",
    LocalDate.of(2026, 4, 6)  to "Family Day",
    LocalDate.of(2026, 4, 27) to "Freedom Day",
    LocalDate.of(2026, 5, 1)  to "Workers' Day",
    LocalDate.of(2026, 6, 16) to "Youth Day",
    LocalDate.of(2026, 8, 9)  to "National Women's Day",
    LocalDate.of(2026, 9, 24) to "Heritage Day",
    LocalDate.of(2026, 12, 16) to "Day of Reconciliation",
    LocalDate.of(2026, 12, 25) to "Christmas Day",
    LocalDate.of(2026, 12, 26) to "Day of Goodwill"
)
```

In `CalendarScreen.kt`, delete the private `LocalHolidays` declaration and replace every reference with the package-level `LocalHolidays` from `Holidays.kt`. No other changes to `CalendarScreen.kt`.

---

#### 2. `Forecasting.kt` — add `workdayDates` to `ForecastResult`

Add `workdayDates: List<java.time.LocalDate>` as the last field of `ForecastResult`. Default-value it to `emptyList()` so existing call sites that name other fields compile without change.

Inside `calculateForecast(...)`, collect the dates while counting workdays. Replace the existing call to `countRemainingWorkdays(normalizedToday, observedPayday)` with an inline collection:

```kotlin
val workdayDates = mutableListOf<java.time.LocalDate>()
val cursor = normalizedToday.atStartOfDay()
while (cursor.before(observedPayday)) {
    if (cursor.isWeekday()) {
        workdayDates.add(
            cursor.toInstant()
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
        )
    }
    cursor.add(java.util.Calendar.DAY_OF_MONTH, 1)
}
val remainingWorkdays = workdayDates.size
```

Pass `workdayDates = workdayDates` into the `ForecastResult(...)` constructor. Remove the now-unused standalone call to `countRemainingWorkdays(...)` in `calculateForecast` — the function itself stays for direct tests in `ForecastingTest.kt`.

`Forecasting.kt` must remain free of Android or Compose imports. `java.time` is pure JVM and is allowed.

---

#### 3. `ForecastScreen.kt` — minimal shortfall breakdown card

Replace the entire `ForecastCard` composable. New signature:

```kotlin
@Composable
fun ForecastCard(forecast: ForecastResult, balance: Int, fareSettings: FareSettings)
```

The card is intentionally minimal. Its only job is to show how the projected cost is derived and whether the balance covers it.

**Layout — top to bottom:**

1. **Payday anchor row** — `ForecastDetailRow("Next payday", PaydayForecasting.formatForecastDate(forecast.observedPayday))`. Small, muted label weight — this is context, not the main content.

2. `HorizontalDivider` with `Modifier.padding(vertical = 12.dp)`.

3. **Equation row** — a single row on one line showing how the projected cost is computed:

   ```text
   [N days]  ×  [R daily]  =  [R projected]
   ```

   Render as three `Text` nodes in a `Row(horizontalArrangement = Arrangement.SpaceBetween)`:
   - Left: `"${forecast.remainingWorkdays} days"`, `bodyMedium`, `Color.Gray`
   - Center: `"× ${formatBalance(fareSettings.normalized().totalDailyDeduction)}"`, `bodyMedium`, `Color.Gray`
   - Right: `formatBalance(forecast.projectedCommuteCost)`, `titleMedium`, `FontWeight.SemiBold`, `RouteZarBlack`

4. `Spacer(modifier = Modifier.height(16.dp))`

5. **Result row** — prominent, full-width, color-coded:
   - Sufficient: `"You're covered"` label left, `"+ ${formatBalance(balance - forecast.projectedCommuteCost)}"` right — `titleMedium`, `FontWeight.Bold`, `RouteZarGreen`.
   - Shortfall: `"Shortfall"` label left, `formatBalance(forecast.shortfallAmount)` right — `titleMedium`, `FontWeight.Bold`, `MaterialTheme.colorScheme.error`.

6. If `!forecast.isBalanceSufficient && forecast.runOutDate != null`: a `Text` below the result row — `"Runs out ${PaydayForecasting.formatForecastDate(forecast.runOutDate)}"`, `bodySmall`, error color.

No `ForecastDetailRow` helper needed for anything except the payday anchor. No explanatory prose.

---

#### 4. `ForecastScreen.kt` — forecast calendar section

Add a new composable:

```kotlin
@Composable
private fun ForecastCalendarSection(
    workdayDates: Set<java.time.LocalDate>,
    observedPayday: java.time.LocalDate
)
```

**Section title:** `"Counted workdays"` — `titleSmall`, `FontWeight.Bold`, `RouteZarBlack`. No subtitle or explanation text.

**Calendar grids:** Determine the set of `YearMonth` values that overlap the window `[LocalDate.now(), observedPayday]` inclusive. For each `YearMonth` in chronological order, render:

1. A centered month header: `YearMonth` formatted as `"MMMM yyyy"`, `titleMedium`, `FontWeight.Bold`, `RouteZarBlack`.
2. A read-only 7-column Mon–Sun grid using the same row/cell layout as `CalendarGrid` in `CalendarScreen.kt` (same `aspectRatio(1f)`, `padding(2.dp)`, `RoundedCornerShape(8.dp)` cells). No `clickable` modifier on any cell.

**Cell coloring rules** (evaluated in priority order):

| Condition | Background | Text color | Text weight |
| --- | --- | --- | --- |
| `date == observedPayday` | `RouteZarGreen` | `Color.White` | `Bold` |
| `date in workdayDates` (and not payday) | `Color(0xFFE0F2F1)` | `RouteZarGreen` | `SemiBold` |
| `date in LocalHolidays` | `Color(0xFFFFEBEE)` | `Color(0xFFC62828)` | Normal |
| Weekend | `Color(0xFFF3F4F6)` | `Color.Gray` | Normal |
| All other days | `Color(0xFFF3F4F6)` | `Color.LightGray` | Normal |

**Today overlay:** If `date == LocalDate.now()`, add `Modifier.border(2.dp, RouteZarOrange, RoundedCornerShape(8.dp))` on top of whatever background the cell already has.

**Empty leading/trailing cells:** Render as `Box(modifier = Modifier.weight(1f))` with no background — same as `CalendarGrid`.

No legend. No navigation arrows. Scroll only.

---

#### 5. `ForecastScreen.kt` — updated call site

In `ForecastScreen`, read `fareSettings` from `transportPrefs.fareSettingsFlow` (already collected). Convert `forecast.observedPayday` to `LocalDate` for the calendar section. Replace the existing body with:

```kotlin
ForecastCard(forecast = forecast, balance = balance, fareSettings = fareSettings)
Spacer(modifier = Modifier.height(24.dp))
val observedPaydayLocal = forecast.observedPayday
    .toInstant()
    .atZone(java.time.ZoneId.systemDefault())
    .toLocalDate()
ForecastCalendarSection(
    workdayDates = forecast.workdayDates.toHashSet(),
    observedPayday = observedPaydayLocal
)
```

Delete the "About Payday Forecast" `Text` block entirely.

---

#### 6. `ForecastingTest.kt` — new tests

Add these two tests to `ForecastingTest`:

```kotlin
@Test
fun calculateForecast_workdayDatesCountMatchesRemainingWorkdays() {
    val forecast = PaydayForecasting.calculateForecast(
        balance = 2000,
        fareSettings = FareSettings.default(),
        today = calendarOf(2026, 4, 27)
    )
    assertEquals(forecast.remainingWorkdays, forecast.workdayDates.size)
}

@Test
fun calculateForecast_workdayDatesContainNoWeekends() {
    val forecast = PaydayForecasting.calculateForecast(
        balance = 2000,
        fareSettings = FareSettings.default(),
        today = calendarOf(2026, 4, 27)
    )
    val weekendDays = setOf(
        java.time.DayOfWeek.SATURDAY,
        java.time.DayOfWeek.SUNDAY
    )
    assertTrue(forecast.workdayDates.none { it.dayOfWeek in weekendDays })
}
```

---

#### Constraints

- No explanatory or tutorial prose anywhere on the screen after this change.
- No click handlers, navigation arrows, or interactivity on the forecast calendar cells.
- No changes to any balance mutation path, DataStore key, or WorkManager behavior.
- `Forecasting.kt` must remain pure JVM — no Android or Compose imports.
- Forecasting does not yet account for holidays or unavailable days (existing `ARCHITECTURE.md` limitation). Do not add that scope here.
- Update `ARCHITECTURE.md` Forecasting Model section to note that `ForecastResult` now carries `workdayDates`. Update `CONTEXT.md` Shipped Scope to record this change. Move this task to `DONE_TASKS.md` when complete.

---

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Per-leg automatic deduction reversal only if background automatic deductions are deliberately reintroduced after the manual-first commute model.
- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
