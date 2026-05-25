# RouteZAR Architecture

## Purpose and Source of Truth
This file is the live architecture map for RouteZAR internals.

- Use it as the source of truth for screen ownership, persistence, automation, balance mutation paths, and model boundaries.
- `CONTEXT.md` owns current product state and handoff notes.
- `PLAN.md` owns pending task tracking only.
- RouteZAR is a single-app Android repository, so this root `ARCHITECTURE.md` is the app-local architecture doc.

## Project Shape
- Root Gradle project: `RouteZAR`
- Android module: `:app`
- Package: `com.example.routezar`
- Main activity: `app/src/main/java/com/example/routezar/MainActivity.kt`
- UI toolkit: Jetpack Compose with Material 3
- Persistence: AndroidX DataStore Preferences
- Background automation: AndroidX WorkManager
- Tests:
  - JVM unit tests under `app/src/test/java/com/example/routezar/`
  - Instrumented tests under `app/src/androidTest/java/com/example/routezar/`

## Build and Dependencies
- Android Gradle Plugin: defined in `gradle/libs.versions.toml`
- Kotlin Android and Compose plugin are enabled in `app/build.gradle.kts`
- `compileSdk = 35`, `minSdk = 24`, `targetSdk = 35`
- Key runtime dependencies:
  - `androidx.activity:activity-compose`
  - Compose BOM / Compose UI / Material 3
  - `androidx.datastore:datastore-preferences`
  - `androidx.work:work-runtime-ktx`

## Runtime Navigation
RouteZAR does not currently use Android Navigation or URL-style routes.

`MainActivity` keeps a Compose `currentScreen` string and switches among:
- `home`
- `settings`
- `recent_trips`
- `forecast`
- `diagnostics`
- `calendar`

This is intentionally lightweight. If screen count or back-stack requirements grow, promote navigation deliberately through a plan task rather than adding one-off screen keys indefinitely.

## Screen Ownership
- `MainActivity.kt`
  - app startup
  - edge-to-edge setup
  - WorkManager scheduling call
  - in-memory screen switching
  - `RouteZARTheme`
  - Home screen
  - Top Up dialog
  - immediate Add Trip dialog
- `SettingsScreen.kt`
  - fare settings editor
  - skip-today control
  - automatic deduction recovery UI
  - diagnostics entry point
- `RecentTripsScreen.kt`
  - manual-trip list
  - manual-trip reversal confirmation
- `ForecastScreen.kt`
  - full payday forecast view
- `CalendarScreen.kt`
  - calendar month navigation
  - static 2026 holiday view
  - current read-only workday/holiday/weekend visualization
- `DiagnosticsScreen.kt`
  - read-only automation and fare status

## Persistence Model
The canonical DataStore is:

```text
preferencesDataStore(name = "transport_prefs")
```

`TransportPreferences.kt` owns all direct reads and writes. Other files should not create their own DataStore for the same state.

Current preference keys:
- `balance`
- legacy `skip_today`
- `skip_deduction_date`
- `last_morning_date`
- `last_evening_date`
- `last_morning_amount`
- `last_evening_amount`
- `reverted_morning_date`
- `reverted_evening_date`
- `fare_settings_json`
- `manual_trips_json`

Missing `balance` defaults to `0`. Missing or blank fare settings default to `FareSettings.default()`. Missing manual trips default to an empty list.

## Balance Mutation Boundary
The stored balance is the app's authoritative money state.

Approved balance mutation paths:
- `adjustBalance(amountDelta)` for top-ups and relative adjustments
- `recordManualTrip(trip)` for manual trip deduction plus trip-log insert
- `reverseManualTrip(tripId)` for manual trip refund plus trip-log removal
- `applyRecurringDeductionIfEligible(type, date)` for automatic morning/evening deductions
- `revertRecurringDeductionsForToday(periods)` for Settings recovery
- `forceSetBalance(balance)` for tests and explicitly guarded one-time migrations only

Invariants:
- Startup must never write balance unconditionally.
- Every balance mutation must happen inside one `DataStore.edit` transaction.
- `forceSetBalance(...)` must remain internal and should not be used by production UI flows.
- New balance-affecting features must add tests around both the returned value and persisted value.

## Fare Settings Model
`FareSettings.kt` defines:
- `TripPeriod.MORNING`
- `TripPeriod.EVENING`
- `TripLeg(fare, isEnabled)`
- `FareSettings(morningTripLegs, eveningTripLegs)`

Default commute setup is two enabled `R22` legs in the morning and two enabled `R22` legs in the evening.

Totals only count enabled legs, and negative fares normalize to zero. Missing trip arrays in a partial JSON payload normalize to empty lists rather than silently recreating default deductions.

## Manual Trip Model
`ManualTrip.kt` defines:
- `ManualTripType.UBER`
- `ManualTripType.TAXI`
- `ManualTripType.CUSTOM`
- `ManualTripRecord(id, type, amount, note, timestampMillis)`
- `ManualTripDraft(type, amountInput, noteInput)`

Manual trip persistence is currently a JSON array under `manual_trips_json`. `recordManualTrip(...)` prepends new records. Reversal finds by `id`, refunds the stored amount, and removes the record.

Current limitation: manual trips only store `timestampMillis`; there is no separate planned-trip date yet. `RZ-TRIPS-001` should change this deliberately if future-date trips are implemented.

## Automatic Deduction Model
Work scheduling:
- `WorkScheduler.scheduleDeductions(context)` enqueues unique periodic work named `MorningDeduction` and `EveningDeduction`.
- Morning work targets roughly 08:00.
- Evening work targets roughly 18:00.
- WorkManager timing is best-effort with a small flex window, not exact alarm delivery.

Worker behavior:
- `DeductionWorker` reads input `deduction_type`.
- Unknown deduction type exits successfully.
- Weekends exit successfully without deducting.
- Eligible weekdays call `TransportPreferences.applyRecurringDeductionIfEligible(...)`.

Deduction eligibility:
- Skips when `skip_deduction_date` or legacy `skip_today` applies to the deduction date.
- Skips when the period was reverted for the same date.
- Skips when that period already has a same-day deduction record.
- Skips when configured fare total for the period is zero.
- On success, subtracts the period amount, records last deduction date, records last deduction amount, clears that period's revert block, and removes legacy skip state.

Current limitation: automatic deduction history is period-level, not per-leg. Per-leg reversal requires a new history model.

## Skip Deductions Model
The live model is date-based:

```text
skip_deduction_date = ISO_LOCAL_DATE
```

`saveSkipToday(true)` stores today's date. `saveSkipToday(false)` removes it. `migrateLegacySkipTodayIfNeeded()` converts legacy boolean `skip_today` to a dated key and removes expired skip dates.

Both app startup and automatic deduction paths remove legacy skip state defensively.

## Deduction Recovery Model
`revertRecurringDeductionsForToday(periods)` accepts one or more periods:
- refunds periods that were deducted today
- removes their last deduction date and amount keys
- sets same-day reverted keys to block re-deduction
- refunds using recorded deduction amount when available, falling back to current fare settings

The Settings UI exposes:
- whole day
- morning deduction
- evening deduction

It intentionally describes the current period-level model rather than pretending to have per-leg history.

## Forecasting Model
`Forecasting.kt` is pure calculation code.

Defaults:
- payday day of month: `25`
- weekend observed-payday rule: previous Friday
- remaining commute days: weekdays before observed payday

`PaydayForecasting.calculateForecast(...)` returns:
- observed payday
- remaining workdays
- projected commute cost
- balance sufficiency
- shortfall amount
- estimated run-out date

Current limitation: forecasting does not yet consider holidays, unavailable days, or planned manual trips.

## Calendar Model
`CalendarScreen.kt` currently owns a V1 local holiday list for 2026.

Current day semantics:
- weekdays are scheduled workdays unless a holiday
- Saturday and Sunday are non-workdays
- listed holidays are non-workdays
- today gets an orange border

Current limitation: there is no persisted unavailable-day model and no date-selection mode for Add Trip yet.

## Testing Boundaries
Use JVM unit tests for pure logic:
- fare settings normalization and JSON
- manual-trip validation and JSON
- payday forecasting
- day-key/date helpers

Use instrumented tests for DataStore-backed behavior:
- balance defaults
- startup migration safety
- top-up adjustments
- manual trip record/reverse
- recurring deduction idempotency
- skip-date behavior
- deduction revert behavior

Preferred commands:

```powershell
.\gradlew.bat test
.\gradlew.bat connectedAndroidTest
```

## Asset and Icon Tooling
- Root `assets/` stores source assets such as `calendar.png` and `routezar_logo.png`.
- Android runtime resources live under `app/src/main/res/`.
- `crop_logo.py` and `generate_icons.py` are local helper scripts for logo/icon processing.
- Do not regenerate icons casually; treat icon generation as an asset task and document it in `DONE_TASKS.md`.

## Deferred Architecture
- Persisted unavailable-day model.
- Date-aware manual-trip records with planned trip date separate from creation time.
- Calendar add-trip mode.
- Forecasting that accounts for holidays, unavailable days, or planned trips.
- Per-leg automatic deduction transaction history.
- More formal navigation if the current screen-key switch becomes too brittle.
