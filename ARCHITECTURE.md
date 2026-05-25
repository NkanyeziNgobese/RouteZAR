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
- Background automation: AndroidX WorkManager remains only to cancel/no-op legacy deduction work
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
  - cancellation of legacy automatic deduction WorkManager jobs
  - in-memory screen switching
  - `RouteZARTheme`
  - Home screen
  - Top Up dialog
  - immediate Add Trip dialog
  - same-day manual Morning/Evening commute deduction controls
- `SettingsScreen.kt`
  - fare settings editor
  - manual commute note
  - commute status entry point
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
  - read-only manual commute status, legacy automatic guards, and fare totals

## Persistence Model
The canonical DataStore is:

```text
preferencesDataStore(name = "transport_prefs")
```

`TransportPreferences.kt` owns all direct reads and writes. Other files should not create their own DataStore for the same state.

Current preference keys:
- `balance`
- legacy `skip_today` (cleared by manual-first migration)
- legacy `skip_deduction_date` (cleared by manual-first migration)
- legacy `last_morning_date`
- legacy `last_evening_date`
- legacy `last_morning_amount`
- legacy `last_evening_amount`
- legacy `reverted_morning_date`
- legacy `reverted_evening_date`
- `manual_first_deductions_enabled`
- `manual_morning_date`
- `manual_evening_date`
- `manual_morning_amount`
- `manual_evening_amount`
- `fare_settings_json`
- `manual_trips_json`

Missing `balance` defaults to `0`. Missing or blank fare settings default to `FareSettings.default()`. Missing manual trips default to an empty list.

## Balance Mutation Boundary
The stored balance is the app's authoritative money state.

Approved balance mutation paths:
- `adjustBalance(amountDelta)` for top-ups and relative adjustments
- `recordManualTrip(trip)` for manual trip deduction plus trip-log insert
- `reverseManualTrip(tripId)` for manual trip refund plus trip-log removal
- `recordManualCommuteDeduction(type, date)` for explicit same-day Morning/Evening commute deductions
- `reverseManualCommuteDeductionForToday(type)` for same-day manual commute correction
- `applyRecurringDeductionIfEligible(type, date)` for legacy compatibility only; production manual-first mode no-ops this path
- `revertRecurringDeductionsForToday(periods)` for legacy automatic recovery compatibility only
- `forceSetBalance(balance)` for tests and explicitly guarded one-time migrations only

Invariants:
- Startup must never write balance unconditionally.
- Every balance mutation must happen inside one `DataStore.edit` transaction.
- `forceSetBalance(...)` must remain internal and should not be used by production UI flows.
- New balance-affecting features must add tests around both the returned value and persisted value.
- Manual commute deduction and reversal both set `manual_first_deductions_enabled = true` and mutate balance atomically in one DataStore edit.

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

## Manual Commute Deduction Model
RouteZAR no longer schedules background commute deductions. App startup calls `WorkScheduler.cancelDeductions(context)` to cancel unique work named `MorningDeduction` and `EveningDeduction`, then runs `migrateManualFirstDeductionsIfNeeded()` to enable manual-first mode without touching balance.

Home exposes explicit same-day Morning and Evening controls:
- `recordManualCommuteDeduction(type, date)` subtracts the configured period total only after a user tap.
- `manual_morning_date` and `manual_evening_date` block repeated taps for the same period and date.
- `manual_morning_amount` and `manual_evening_amount` preserve the exact amount to refund if the user taps Undo later.
- `reverseManualCommuteDeductionForToday(type)` refunds that stored amount once, removes the manual period state, and leaves manual-first mode enabled.

Manual commute deductions are not yet written into `manual_trips_json`; `RZ-TRIPS-003` owns visible combined history.

## Legacy Automatic Containment
`DeductionWorker` remains only so WorkManager can instantiate stale work from older app versions. Its `doWork()` immediately returns success and never calls a balance mutation.

`WorkScheduler.scheduleDeductions(context)` is deprecated and delegates to cancellation. The surviving `applyRecurringDeductionIfEligible(type, date)` compatibility path no-ops when `manual_first_deductions_enabled` is true or when a same-day manual commute period already exists. Legacy last-deduction keys are preserved so a same-day automatic deduction from before upgrade can block a duplicate manual deduction.

Legacy skip keys are cleared by the manual-first migration and are no longer exposed in Settings. Legacy automatic recovery code remains as compatibility surface, but the Settings UI no longer presents automatic recovery controls.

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
- manual commute deduction/reverse
- manual-first stale automatic no-op guards
- legacy recurring deduction compatibility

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
- Visible manual commute deduction history and optional per-leg commute transaction detail.
- More formal navigation if the current screen-key switch becomes too brittle.
