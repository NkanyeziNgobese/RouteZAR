# Durable Route session coordinator

`RouteSessionCoordinator` is the process-scoped command owner for the future local Route interface. A single application scope keeps one queue and one Room database for Activity, Compose, and platform adapters. Room owns the authoritative snapshot, the global active-attempt claim, and the unique completion. The guided engine makes transitions from a checkpoint and one captured reading. The prototype still has its existing production entry points pending RZ-ROUTE-014.

## Ownership and commands

```mermaid
flowchart LR
    Adapter["Future Android and Compose adapters"] -->|Typed commands| Queue["Session coordinator FIFO"]
    Clock["Wall clock and elapsed realtime"] -->|Captured together at dispatch| Queue
    Queue -->|Validated transition or consistent read| Repo["RouteRepository transaction"]
    Repo -->|Persisted checkpoint and event| Engine["Guided exercise engine"]
    Engine -->|Progress, suspension or submission intent| Repo
    Repo <--> Native["Room occurrence, attempt and completion ledger"]
    Repo --> Legacy["Verified legacy configuration and effective history"]
    Repo -->|Committed results or actionable failure| Queue
    Queue -->|Read models and confirmation state| Adapter
```

| Command | Result or use |
| --- | --- |
| `Restore` | Reconcile the service day, prepare the active native attempt, and load the current routine, schedule, both seed occurrences, native active state, and source inspection options. Unmaterialized slots still expose imported history if any exists. |
| `RestoreAttempt` | Resolve a known attempt to a recovered checkpoint, current Review, committed Saved, or a terminal rejection. A submitted attempt can be looked up after day change or restart. |
| `Materialize` | Take today's dated snapshot from the seed template and current recovered configuration. Already materialized occurrences retain their own schedule and routine version. Imported settled or unresolved occurrences are returned for inspection without creating a native obligation. |
| `Start`, `RestartImported` | Claim a single attempt in Room and create a pending countdown for an approved variant. The latter requires the latest eligible imported fact ID. |
| `Control` | Present, Tick, Pause, Resume, SkipRest, Extend, or Abandon using `SessionControls`. Await a returned checkpoint before using its next controls. |
| `Interrupt` | End eligibility to accrue for a particular attempt when its foreground surface leaves. The command targets the attempt even across interval or control changes. |
| `OpenReview`, `Confirm` | Open a same-day native Review. Confirm is the sole command that can write completion, using optional effort between 1 and 10. |
| `Override`, `ReconcileDay` | Override an eligible occurrence explicitly or close materialized obligations whose service day has passed. Override grants zero exercise completion. |

`StoredCheckpoint` includes the durable version and immutable guided evidence. Its `SessionControls` carries attempt, interval and control revision alongside that version. `SessionOverview` carries the configuration, dated occurrence views and inspection options. Inspect `OccurrenceView.history` for effective outcomes before offering actions on a raw native snapshot. Native terminal outcomes retain their authority when imported claims disagree. A conflict remains inspectable even when native evidence has settled the effective outcome.

## Capture, ordering, and lifecycle

- Call `dispatch` synchronously where an event is observed. It reads the clock and enqueues the command within one critical section. Await or observe the returned handle separately. Enqueuing from a newly launched coroutine can reorder a departure relative to a tick or presentation. A caller cancelling its wait leaves the queued command with the application owner.
- Use one owner and one ordered foreground adapter. Invalidate the departing surface's callback registrations immediately and enqueue `Interrupt` with the attempt the surface hosted, even if its last drawn interval token is obsolete. Retire old surface callbacks on handoff. The incoming visible surface requires explicit Resume and must acknowledge each actual presentation. Resume alone starts no elapsed credit. Repeated lifecycle events for an obsolete attempt cannot interrupt a replacement attempt.
- The coordinator processes captures serially. Ordinary controls require both persisted version and engine token. A tick can advance storage without changing controls. A stale write returns the relevant durable checkpoint so the adapter can refresh. Treat a stale tap as requiring a new user action. Schedule at most one pending timer callback per checkpoint, and rebuild the next callback from returned controls.
- Departure uses the latest durable interval in the named attempt's transaction. If queued settlement already advanced to a pending interval, departure still freezes it. If departure itself reaches the deadline, the engine retains the outgoing interval as suspension origin. A clock sample older than a competing persisted anchor fails closed and preserves the settled prefix. A database failure during departure leaves the captured departure ahead of later commands, which can proceed only after it settles or the attempt is terminal.
- `AndroidSessionClock` records wall time and `elapsedRealtime` with an owner epoch. Use the wall sample for dates and observed times. Use monotonic differences only within an engine-validated segment. An unavailable reading, regressing monotonic sample, or different epoch cannot add duration. The clock cannot certify that a UI was visible. Route must learn eligibility changes from the foreground adapter.

## Recovery

```mermaid
sequenceDiagram
    participant A as Future adapter
    participant C as Coordinator
    participant R as Room and engine
    A->>C: Restore or first command
    C->>R: Reconcile service day
    C->>R: Recover last persisted active checkpoint
    alt Review ready
        R-->>C: Same Review and evidence
        C-->>A: Review available for explicit confirmation
    else Countdown, work, rest, pending, or suspended
        R-->>C: Interrupted with settled evidence
        C-->>A: Resume available
        A->>C: Resume with current controls
        C->>R: Persist awaiting presentation
        A->>C: Present the visible interval with current controls
        C->>R: Persist a fresh clock anchor
    end
```

Recover discards the pre-restore anchor across same-boot process death, reboot, or owner reconstruction. A settled user pause stays in the suspension history with its measured prefix and unknown tail. Lifecycle interruption retains its separate provenance. A same-day Review has no live clock and needs no new presentation. An expired attempt keeps the durable review or interval evidence for inspection. Restoration introduces no exercise duration between the last successful write and the new presentation.

## Confirmation and retry

```mermaid
sequenceDiagram
    participant A as Future adapter
    participant C as Coordinator
    participant R as Room repository
    A->>C: Explicit Confirm for Review controls
    Note over C: Requested
    C->>R: Resolve committed attempt by identity
    alt Already committed
        R-->>C: Original completion and effort
        C-->>A: Saved, already committed
    else New write
        C->>R: Reconcile day and prepare active state
        Note over C: Transaction pending
        C->>R: Confirm using captured request time
        R->>R: Validate token, storage version, effective history and service day
        alt Commit
            R-->>C: Durable completion
            C-->>A: Saved, committed
        else Recoverable write failure
            R-->>C: Storage failure
            C->>R: Recheck committed identity and review
            C-->>A: Saved if committed, otherwise retry from Review
        end
    end
```

Review readiness comes from the durable guided state. The per-request status starts at Requested, moves to TransactionPending when the coordinator enters the confirmation write, and resolves to Committed, FailedRecoverable, or Rejected. Consumers reading the status as state may observe the newest value after quick transitions. Render Saved only from a committed result or an identity-based read of that result. An explicit retry preserves its attempt identity. Room resolves an existing completion before evaluating stale controls, effort, or the current date. If a competing confirmation closes the attempt during preparation, the coordinator reads the submitted attempt and returns its original committed evidence. If a write fails before commit, restore or retry the original Review. If acknowledgement is lost after commit, an identity lookup recovers the same result.

Stale controls return the latest durable attempt. An invalid transition needs a different action. A busy attempt claim points back to the active attempt. Expiry, imported terminal outcomes, and unresolved evidence route to their respective history states. Retryable SQLite failures retain Review when it can be read. A storage constraint, corrupt data, invalid reconstructed evidence, or invalid stored legacy payload needs inspection.

## Service day and imported history

- Every new start, progress action, override, and confirmation must match the captured Johannesburg date and the transaction's current date. An older captured callback cannot extend a session beyond rollover. The date reconciler considers both the observed event and transaction wall readings and scans only previously materialized open occurrences older than that day, including several days of downtime.
- Eligible open occurrences become missed in the same transaction that expires any associated active or review-ready attempt. Closure retains settled evidence only. If confirmation wins Room's transaction order with a valid same-day request and transaction sample, expiry keeps its completion. If the transaction samples midnight or later, it cannot submit the earlier Review even if the tap occurred before midnight. Expiry that commits first leaves no open Review to submit. The day key always includes the template ID.
- Completed, missed, and overridden outcomes remain terminal after clock rollback. A rollback to before an active attempt's day discards its live anchor. Materialization avoids creating old obligations when the ledger already proves a later service day. The reconciler creates no historical rows or denominator for dates without a materialized obligation. Same-day abandonment releases the claim and allows a new attempt while eligible.
- Start, confirm and closure evaluate imported and native outcomes in the same Room transaction as their writes. Unambiguous imported completion or override settles the effective history. A conflict with no authoritative native terminal result needs inspection. If an older occurrence has either kind of legacy evidence, expiry can release a competing native active claim while preserving the imported outcome or conflict. There is no fabricated native completion or miss.
- The verified importer supplies current configuration independently of dated snapshots. Both existing exercise slots are eligible independently of afternoon alarm opt-in. A same-day imported Review remains inspection-only evidence and cannot be confirmed. Its separate `canRestart` read-model option permits an explicit fresh guided attempt when eligible; partial checkpoints can also be explicitly restarted with the latest fact ID, a new attempt and a fresh countdown. Source elapsed, sync markers, alarms, and override facts convey zero guided credit, prerequisite activation or receipt eligibility.

## RZ-ROUTE-014 integration (implemented)

`RouteController` is the production adapter described in [ARCHITECTURE](../ARCHITECTURE.md#route-production-cutover-rz-route-014). The paragraph below was the plan and is retained for context.

Finish and verify the final prototype import under its writer fence. Create one process-scoped coordinator and Room repository. Restore before enabling controls, render current configuration and history, and keep returned checkpoint controls tied to the rendered surface. Use synchronous foreground event ingress and visible-interval acknowledgements. Wire explicit Review and confirmation retry UX and handle resolved, recoverable and inspection states. Bridge alarm acknowledgements to the alarm owner independently of exercise submission. Retire prototype authoritative writers and the prototype Firebase publisher at cutover. Physical-device lifecycle, display and production app smoke verification follow that wiring.
