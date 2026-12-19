# Route Room schema

The `za.route.data` database is app-private under the Route application ID. Opening `route.db` is an explicit operation. This milestone leaves the prototype on its current store. The repository accepts the stable IDs, variant definitions and guided checkpoint semantics from RZ-ROUTE-009 and RZ-ROUTE-010.

## Relationships

```mermaid
erDiagram
    HABITS ||--o{ ROUTINES : owns
    ROUTINES ||--o{ VARIANTS : owns
    VARIANTS ||--o{ VARIANT_VERSIONS : versions
    VARIANT_VERSIONS ||--|{ EXERCISE_TARGETS : orders
    EXERCISES ||--o{ EXERCISE_TARGETS : identifies
    ROUTINES ||--o{ OCCURRENCE_TEMPLATES : schedules
    OCCURRENCE_TEMPLATES ||--o{ PREREQUISITE_BINDINGS : identifies
    OCCURRENCE_TEMPLATES ||--o{ OCCURRENCES : materializes
    PREREQUISITE_BINDINGS o|--o{ OCCURRENCES : snapshots
    OCCURRENCES ||--|{ OCCURRENCE_VERSIONS : includes
    VARIANT_VERSIONS ||--o{ OCCURRENCE_VERSIONS : references
    OCCURRENCE_VERSIONS ||--o{ ATTEMPTS : selects
    ATTEMPTS ||--|| CHECKPOINTS : retains
    ATTEMPTS ||--|{ INTERVALS : records
    INTERVALS o|--o| CHECKPOINTS : identifies_current
    INTERVALS o|--o| CHECKPOINTS : identifies_open_origin
    INTERVALS ||--o{ EXERCISE_EXTENSIONS : extends
    INTERVALS ||--o{ CLOSED_SUSPENSIONS : identifies_origin
    OCCURRENCES ||--o| COMPLETIONS : confirms
    ATTEMPTS ||--o| COMPLETIONS : submits
    CHECKPOINTS ||--o| COMPLETIONS : retains_final_evidence
    OCCURRENCES ||--o{ REMINDER_EVIDENCE : records
```

## Tables and snapshots

| Tables | Representation |
| --- | --- |
| `habits`, `routines`, `exercises`, `variants` | Stable identity and ownership. A habit has a current name and execution kind. The exercised display name is captured with its versioned target. |
| `variant_versions`, `exercise_targets` | Insert-only definitions and targets. A version ID identifies one variant, variant name, planned rest and ordered exercise plan. Target positions distinguish repeated uses of the same exercise ID. |
| `occurrence_templates`, `prerequisite_bindings` | Stable template ownership and optional template-scoped binding identities. The seed is unbound. Persisting a binding reference grants no external access. |
| `occurrences`, `occurrence_versions` | One row per template and Johannesburg service date. Template and routine display names, alarm policy, minute of day, optional binding, and ordered version references form the materialized snapshot. Outcome and observed closure time capture terminal disposition. Version references share immutable definitions across dates and avoid copying the exercise plan on every materialization. |
| `attempts`, `checkpoints` | An attempt selects one version from its occurrence. The checkpoint holds the original start, latest wall and nullable monotonic reading and epoch, control revision, storage version, current interval ordinal and optional open suspension origin. |
| `intervals`, `exercise_extensions`, `closed_suspensions` | Per-attempt, ordinal-based intervals preserve the original plan, explicitly accounted duration, first presentation and result. The attempt's version supplies the exercise target by ordinal. Extensions and closed suspensions are ordered append-only evidence. Only the current interval may change before finalization. |
| `completions` | An explicit, unique submitted completion with request and confirmation wall timestamps and nullable session effort. The linked attempt retains the final evidence. |
| `reminder_evidence` | Stable evidence ID, occurrence, event and provenance, nullable observed wall time and a separate recording time. The future reminder subsystem owns its event and provenance vocabulary. |

Foreign keys use the default restrictive action to protect referenced history. The occurrence's composite key preserves morning and afternoon independence. The attempt's composite foreign key ensures that its version belongs to its dated occurrence. The completion's composite foreign key ensures that its attempt belongs to that same occurrence, and a second foreign key requires the attempt's checkpoint. Unique indexes enforce one completion per occurrence and one per attempt. SQLite permits multiple null values in the unique active-slot index. Repository commands claim value `1` for every active state, including Review, and clear it for terminal states in the same transaction. The repository checks that the claim matches the lifecycle state.

Composite primary keys support ordered evidence reads and cover foreign-key prefixes where possible. Additional indexes cover remaining foreign keys, date/outcome queries, ordered reminder reads and the active claim. Repository transactions enforce variant ownership, immutable version equality, contiguous positions, occurrence eligibility, same-day start and submission, lifecycle consistency and the absence of a completion on missed or overridden occurrences.

## Transactions

| Operation | Atomic work |
| --- | --- |
| Register and materialize | Resolve identities and insert new versions with their targets. A materialization inserts the dated occurrence and its ordered version links together. A repeated materialization returns the existing snapshot. |
| Start | Read the open current-day occurrence, require the global active claim to be free and insert the selected attempt, countdown and checkpoint together. Abandonment releases the claim and permits a fresh same-day attempt while the occurrence is open. |
| Advance | Read and validate the persisted aggregate and require the expected storage version and timer target. Dispatch one captured engine action. Claim the next storage version with a conditional SQL update, then persist current progress, newly finalized intervals, append-only evidence and attempt state. A no-op retains the version. |
| Close | A same-day override or a prior-day miss closes the occurrence and expires its active attempt in one transaction. Closure retains partial credit and the known pause prefix while treating the tail as unknown. |
| Confirm | Read and validate the persisted Review. For a new completion, check the request and transaction wall dates and open outcome, derive submission from the current engine target, then write the final checkpoint, submitted attempt, completed occurrence and completion row together. A repeated request for the committed attempt returns the original completion before checking its now-stale control/version or date. The transaction after the completion insert and before commit is the extension point for RZ-ROUTE-023's receipt outbox. |
| Record reminder evidence | Insert or resolve an identical prior event by ID. Conflicting reuse of an evidence ID fails. |

The storage version is independent of the timer revision. Multiple ticks can have the same timer target while settling progressively newer evidence. A changed checkpoint advances its storage version even with the same timer revision. A delayed writer using the older version fails without replacing any evidence. The future coordinator should capture times in event order and retain the returned version for its next command.

## Reconstruction and evidence

The read path reconstructs the domain attempt against the occurrence's immutable definition and validates checkpoint layout before returning it. It checks clock field pairing, chronological service-day eligibility without assuming wall-clock order, interval identity and contiguous ordinals, planned durations and overflow-safe extensions, valid results, presentation evidence, suspension provenance, and lifecycle consistency. An inconsistent aggregate fails explicitly. A submitted attempt must have a matching completion and completed occurrence.

The current interval and a suspension's origin are separate foreign keys. When a lifecycle interruption settles exactly at a deadline, the engine can close the outgoing presented exercise or rest and block the next pending interval. If an exercise is followed by a zero-duration rest, the rest is recorded structurally between the outgoing origin and the pending exercise. Reconstruction retains both references. Resume returns the pending interval for presentation and preserves the outgoing interval as the interruption origin.

Reading a checkpoint uses only durable evidence. RZ-ROUTE-013 must dispatch Recover before fresh events on a restored checkpoint, then require Resume and Present before accruing again. Review needs no presentation and remains unsubmitted until explicit confirmation. Unsettled elapsed time across a gap is unknown. Nulls retain unknown monotonic readings, interruption durations, optional reminder observation times and optional effort. A pause interrupted by lost continuity may have a measured prefix with an unknown tail. Zero elapsed time is valid for a known unstarted interval or a structural zero-duration rest.

## Schema evolution and handoff

- Room 2.7.2 uses Route's existing Kotlin 2.1 toolchain with Route-only KAPT and keeps minSdk 24. Room exports the version 1 baseline under `route/schemas`. Android instrumentation includes that export as a test asset. [AndroidX Room release notes](https://developer.android.com/jetpack/androidx/releases/room#2.7.2)
- Version 1 is the first Room store. Future schema changes require a version increment, a new exported schema and upgrade tests starting from each supported prior version. The database builder has no destructive fallback. The baseline test opens a database created from the export and checks that an unsupported downgrade preserves its rows.
- Version 2 adds `legacy_imports`, `legacy_facts` and `legacy_observations` with an explicit additive migration. Import runs retain typed preference inventories. Source observations link record locators and dispositions to facts. A self-reference protects selected definitions used by legacy facts. The v1 tables and guided checkpoint validator retain their existing schema and semantics. [Legacy field mapping, reconciliation, and cutover](legacy-import.md)
- RZ-ROUTE-013 adds serialized dispatch, recovery, day reconciliation and confirmation retry without changing either schema export. The transaction checks the effective imported outcome before starting, submitting or closing an occurrence. Expiry scans older open rows and preserves terminal native or imported outcomes, as well as unresolved evidence. [Session coordinator and adapter contract](session-coordinator.md)

## Version 4: native configuration and ownership (RZ-ROUTE-014)

`MIGRATION_3_4` adds three tables and drops the staged `route_configuration` table after copying any staged plan. Nothing else changes.

| Table | Purpose |
| --- | --- |
| `configuration_revisions` | One immutable row per save: revision, `routineRevision`, rest, afternoon opt-in, minute, preparation buffer, creation time, origin (`SEED`, `LEGACY_EVIDENCE`, `STAGED_V3`, `EDITOR`, `SEEDED_ON_FIRST_SAVE`). |
| `configuration_exercises` | Ordered exercises of a revision, keyed `(revision, position)`, with the permanent `exerciseId` (a foreign key to `exercises`), name, seconds and priority. |
| `ownership` | A single insert-only row `ROOM_OWNED` with the verified source fingerprint, import sequence and configuration revision. Its existence ends any fallback to the legacy source. |

A staged v3 database with a saved plan keeps its identities: its exercises become revision 1 using the `editable:<digest>:exercise:<n>` identifiers already referenced by its snapshots. Exports `1.json`, `2.json`, `3.json` (staged evidence) and `4.json` are retained. Upgrade tests run v1 to v4, v2 to v4 and v3 to v4 and validate the result against the export.
