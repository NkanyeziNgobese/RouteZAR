# Route architecture and plan amendment report

16 December 2026 · RZ-DOCS-007

## Repository and scope

The planning work is in the local `feature/route-routines` worktree at `captures/route-planning-worktree`, based on `926665694d7060328df12e7721ba70e842737a22`. It matches the audited commit and the GitHub feature branch tip. The comparison returned zero intervening commits. The original `master` checkout was at `82925e513dddbfa3958558d51fbdc412f89a36c1` and remained in place. [GitHub comparison](https://github.com/NkanyeziNgobese/RouteZAR/compare/926665694d7060328df12e7721ba70e842737a22...feature/route-routines)

Inputs were the approved direction in the request, `AGENTS.md`, `CLAUDE.md`, `CONTEXT.md`, `PLAN.md`, `DONE_TASKS.md`, `ARCHITECTURE.md`, `BUGS.md`, `route/README.md` and `route_comprehensive_architecture_audit.md` (RZ-ROUTE-AUDIT-001). Key audit leads were cross-checked against the feature branch’s module and Gradle config, workflow and source. The user’s audit file is in the original checkout.

## Final architecture decisions

| Area | Decision |
| --- | --- |
| Installed applications | Keep `:app` (`com.example.routezar`) and `:route` (`za.route.routines`) as two independently installable apps. Transport retains its DataStore `transport_prefs` and existing balance and WorkManager boundaries. Route’s records and permissions remain private to its application ID. |
| Route structure | Keep Kotlin and Compose, ordinary packages, a pure transition engine, small controller/ViewModel and injected clocks and platform adapters wired by an app-scoped composition root. Use the current module. Additional modules, a DI framework, microservices and event sourcing require a future concrete justification. |
| Identity and local state | Adopt Room as Route’s proposed authoritative store. Store stable definition/variant identities and versions, a template-and-Johannesburg-date occurrence key, attempts and separate explicit completion records. One active guided attempt can coexist with distinct outstanding occurrences. Use a versioned replay-safe `route_v1` import and preserve the original records and unknown provenance. |
| Timer and confirmation | Account with monotonic elapsed time and separate wall date/history. Settle time at each command and conservatively bound late callbacks at presented intervals. Keep original targets, extensions and individual rest/exercise/pause evidence. Confirm once in an atomic commit and render Saved after persistence. Preserve unsubmitted review and interruption evidence. |
| Alarm delivery | Keep AlarmManager exact delivery for enabled afternoon enforcement. Persist occurrence, stage, generation, due and prep deadlines separately from OS install and playback outcomes. Reconcile on process, power, access and clock changes, reject stale callbacks and keep conflicts independent. WorkManager is suitable for deferred receipt retries. Force-stop, first unlock after reboot, OEM policy, permission/channel state, DND and audio conditions limit delivery. |
| Firebase and AlgoRecall | Keep RTDB for opt-in, versioned, immutable receipts with server-validated windows, distinct writer and reader identities and a transactional phone outbox. The first prerequisite applies solely to explicitly selected morning instances. Route owns execution and confirmation. AlgoRecall’s future consumer is read-only for the receipt, offers no exercise start, finish or duration entry and preserves local learning data, SRS, review history and capacity-aware scheduling. Its implementation gets its own audit and plan. |
| History and UI | Preserve the local Compose journey, definitions and results before expanding to multiple habits or adaptive UI. Report only metrics supported by persisted evidence. Keep elapsed targets, measurements, dispatch, playback started and observed audible playback distinct. |

The initial proposed policies use the `Africa/Johannesburg` calendar day. Midnight preserves unfinished attempts and records the expired occurrence as missed, including when Review was never submitted. Abandonment permits same-day retry while eligible. Interruption preserves measured progress and requires explicit resume. A separate occurrence override records the override and ends afternoon reminders without granting completion. A morning override never unlocks AlgoRecall. All approved variants satisfy their corresponding occurrence, historical definitions and results survive edits, and silent deletion is avoided. Effort is optional and initially session-level. Morning needs no alarm, afternoon has persistent enforcement when enabled, and new habits start without any AlgoRecall binding.

The existing implementation remains the fixed two-slot, SharedPreferences-backed prototype with opt-in afternoon alarms and an optional sample bridge. The roadmap disables that fixed-slot publisher at local cutover. RZ-ROUTE-014 must verify a single-repository afternoon alarm bridge or explicitly expose a temporary limitation until M2. Generic execution engines, full-screen takeover, historic Firebase backfill and automatic backup/restore remain deferred. [Architecture and product policies](ARCHITECTURE.md#route-proposed-architecture)

## Task inventory and dependencies

Thirty new Route tasks use `RZ-ROUTE-008` through `RZ-ROUTE-037`. The existing `RZ-ROUTE-007` retains its intended-phone alarm purpose. The private-integration portion of its former scope moves to `RZ-ROUTE-027` for cross-repository isolated validation and `RZ-ROUTE-028` for both clients on authorized private configuration before enforcement. Existing completed IDs `RZ-ROUTE-001`–`006` stay in history. This documentation task uses `RZ-DOCS-007` to avoid the `RZ-DOCS-006` reservation on the original checkout.

| Milestone | Task ID | Task | Recommended agent | Recommended model | Direct dependencies |
| --- | --- | --- | --- | --- | --- |
| M1.1 | `RZ-ROUTE-008` | Establish the Route build and CI verification baseline | Codex | GPT-6.1 Terra | None |
| M1.2 | `RZ-ROUTE-009` | Define stable habit, occurrence and attempt identities | Codex | GPT-6.1 Terra | `RZ-ROUTE-008` |
| M1.3 | `RZ-ROUTE-010` | Implement the deterministic guided exercise engine | Codex | GPT-6.2 Sol | `RZ-ROUTE-009` |
| M1.4 | `RZ-ROUTE-011` | Add the Route Room schema and atomic repository | Codex | GPT-6.2 Sol | `RZ-ROUTE-009`, `RZ-ROUTE-010` |
| M1.4 | `RZ-ROUTE-012` | Import `route_v1` with replay and source preservation | Codex | GPT-6.2 Sol | `RZ-ROUTE-011` |
| M1.5 | `RZ-ROUTE-013` | Coordinate durable confirmation, recovery and day expiration | Codex | GPT-6.2 Sol | `RZ-ROUTE-010`, `RZ-ROUTE-012` |
| M1.6 | `RZ-ROUTE-014` | Wire Compose and cut over all production Route state paths | Codex | GPT-6.1 Terra | `RZ-ROUTE-013` |
| M1.7 | `RZ-ROUTE-015` | Independently verify the durable local milestone | Claude Code | Claude Sonnet 5.5 | `RZ-ROUTE-014` |
| M2 | `RZ-ROUTE-016` | Model persistent alarm stages and conflict policy | Codex | GPT-6.2 Sol | `RZ-ROUTE-015` |
| M2 | `RZ-ROUTE-017` | Reconcile occurrence-specific exact alarms with Android | Codex | GPT-6.2 Sol | `RZ-ROUTE-016` |
| M2 | `RZ-ROUTE-018` | Handle playback failures and report delivery evidence | Codex | GPT-6.1 Terra | `RZ-ROUTE-017` |
| M2 | `RZ-ROUTE-019` | Bind notification actions and alarm diagnostics to an occurrence | Codex | GPT-6.1 Terra | `RZ-ROUTE-018` |
| M2 verification | `RZ-ROUTE-007` | Verify afternoon alarms on the intended physical phone | Codex | GPT-6.1 Terra | `RZ-ROUTE-019` |
| M3 | `RZ-ROUTE-020` | Specify the versioned receipt and selective prerequisite contract | Claude Code | Claude Sonnet 5.5 | `RZ-ROUTE-009` |
| M3 | `RZ-ROUTE-021` | Separate Firebase phone writer and browser reader identities | Codex | GPT-6.1 Terra | `RZ-ROUTE-020` |
| M3 | `RZ-ROUTE-022` | Enforce trusted receipt windows and immutable acceptance | Codex | GPT-6.2 Sol | `RZ-ROUTE-021` |
| M3 | `RZ-ROUTE-023` | Commit eligible completions and outbox records together | Codex | GPT-6.2 Sol | `RZ-ROUTE-015`, `RZ-ROUTE-020` |
| M3 | `RZ-ROUTE-024` | Deliver the outbox with bounded retries and sync diagnostics | Codex | GPT-6.1 Terra | `RZ-ROUTE-022`, `RZ-ROUTE-023` |
| M3 | `RZ-ROUTE-025` | Independently verify Firebase security and recovery in the Emulator Suite | Claude Code | Claude Opus 5.5 | `RZ-ROUTE-024` |
| M3 | `RZ-ROUTE-026` | Audit MyWorkspace/AlgoRecall in its own repository | Claude Code | Claude Sonnet 5.5 | `RZ-ROUTE-020` |
| M3 | `RZ-ROUTE-027` | Validate the cross-repository contract before any live gate | Codex | GPT-6.1 Terra | `RZ-ROUTE-025`, `RZ-ROUTE-026` |
| M3 | `RZ-ROUTE-028` | Explicitly activate the selected morning prerequisite | Codex | GPT-6.1 Terra | `RZ-ROUTE-027` |
| M4 | `RZ-ROUTE-029` | Manage independent habits and occurrence schedules | Codex | GPT-6.1 Terra | `RZ-ROUTE-019` |
| M4 | `RZ-ROUTE-030` | Edit and version Standard, Short and Priority variants | Codex | GPT-6.1 Terra | `RZ-ROUTE-015` |
| M4 | `RZ-ROUTE-031` | Expose optional prerequisite designation | Codex | GPT-6.1 Terra | `RZ-ROUTE-020`, `RZ-ROUTE-029` |
| M5 | `RZ-ROUTE-032` | Report evidenced completion, misses and variant use | Codex | GPT-6.1 Terra | `RZ-ROUTE-015` |
| M5 | `RZ-ROUTE-033` | Report exercise progression and accounted interval timing | Codex | GPT-6.1 Terra | `RZ-ROUTE-015` |
| M5 | `RZ-ROUTE-034` | Report preparation delays and alarm dependence | Codex | GPT-6.1 Terra | `RZ-ROUTE-007` |
| M5 | `RZ-ROUTE-035` | Filter and export Route history | Codex | GPT-6.1 Terra | `RZ-ROUTE-032` |
| M5 | `RZ-ROUTE-036` | Consolidate semantic Compose styling | Codex | GPT-6.1 Terra | `RZ-ROUTE-019` |
| M5 | `RZ-ROUTE-037` | Make timer and alarm states accessible and verify adaptive layouts | Codex | GPT-6.1 Terra | `RZ-ROUTE-036` |

The current routing guide assigns GPT-6.1 Terra or Claude Sonnet 5.5 to normal work. GPT-6.2 Sol covers the timer, Room schema and recovery, legacy import, alarm deadline/race handling, receipt acceptance and the transactional outbox. Claude Opus 5.5 independently verifies the receipt security and recovery boundary. Independent verification has its own IDs, including RZ-ROUTE-015, 007, 025 and 027. RZ-ROUTE-027 also requires the separately approved AlgoRecall adapter. The two transport tasks retain Codex and use GPT-6.1 Terra. [Agent Routing guide](AGENT_ROUTING.md)

### Recommended execution order

1. **Start with RZ-ROUTE-008.** Reproduce lint and inspect the Fragment dependency path. Close the lint gate and verify shared-build CI coverage, launcher/daemon JVMs and transport JVM regressions.
2. **Finish local durability.** Run 009 → 010 → 011 → 012 → 013 → 014 → 015. The schema, migration, coordinator and Compose cutover each have their own verification. The first local release does not depend on cloud delivery or the future habit manager.
3. **Build reliable alarms.** Run 016 → 017 → 018 → 019 → 007. Record observed device behavior on the intended phone and carry platform limitations into the setup guide.
4. **Validate the selective bridge in parallel where possible.** Run 020 after 009. Then 026 can audit the external repository while 021 → 022 establishes identity and server acceptance. Run 023 after 015 and 020. Join 022 and 023 at 024 → 025. Run 027 after 025, 026 and the separate adapter implementation. Run 028 only after the contract passes and the owner authorizes the exact binding and private configuration.
5. **Extend only on verified foundations.** Variant editor 030 and evidence-based reports 032/033 can follow 015. Habit management 029 and semantic UI 036 follow 019. Designation 031 also needs 020. Alarm analytics 034 follows device evidence in 007, export 035 follows 032, and accessibility verification 037 follows 036. None of these tasks is necessary to establish the first reliable local workout.

## Finding-to-task traceability

Task suffixes in this matrix refer to the full `RZ-ROUTE-xxx` IDs above.

| Finding | Audited issue | Owning tasks or disposition |
| --- | --- | --- |
| F01 | Due alarms can move or disappear during reconciliation. | 016 defines durable due/deadline policy, 017 repairs OS reconciliation, 007 measures physical recovery. |
| F02 | A shared alarm token permits stale, overlapping or wrong-day delivery. | 016 models conflicts, 017 validates occurrence/stage/generation, 019 binds actions, 007 exercises overlap/rollover. |
| F03 | Silent notification fallback and playback errors can hide failed audio. | 018 owns service, focus, outcome evidence and recovery. 019 exposes diagnostics. 007 checks audible behavior. |
| F04 | Unfinished and abandoned attempts or reviews disappear. | 009 models lifecycles, 011/012 preserve records, 013 closes/reopens appropriately, 014/015 prove the workflow. |
| F05 | Delayed ticks and command races misallocate elapsed time. | 010 owns deterministic accounting, 013 owns checkpoint recovery, 015 verifies lifecycle and timer behavior. |
| F06 | Async writes and decoding failures can lose state or block recovery. | 011 owns atomic storage, 012 resilient import, 013 commit/recovery, 014 single-store cutover, 017 alarm-side reconciliation. |
| F07 | Receipt identity, mutability and times are weakly validated. | 020 contract, 021 pairing, 022 trusted validation, 023 durable immutable payload, 025/027/028 verification and activation. |
| F08 | Foreground-only retries and in-memory state lose delivery after restart. | 023 commits outbox with completion, 024 retries/diagnostics, 025/027 exercise recovery and expiry. |
| F09 | Fixed slots and one plan prevent independent habits and selective binding. | 009 stable IDs and templates, 020 first binding contract, 029/030/031 management and designation. |
| F10 | Derived variants and extension overwrite obscure original targets. | 010 separates baseline/extensions, 011 preserves definition versions, 030 enables independent editing, 033 reports recorded evidence. |
| F11 | Missing occurrence, interval and playback evidence limits analytics. | 010–012 establish local evidence, 016/018 add alarms, 032–035 use only evidenced data. Missing imported measurements and historical denominators stay unknown. |
| F12 | Cached reconnect state and weak pairing can give inaccurate access. | 021 identities and rotation, 024 freshness, 025 SDK/emulator coverage, 026–028 consumer validation and pairing. |
| F13 | Transient editor state and generic alarm interactions obscure action/status. | 014 editor/state wiring, 016–019 alarm state and actions, 035–037 history and accessible UI. |
| F14 | Activity and callbacks mix persistence, decisions and side effects. | 009/010 pure model, 013 coordinator, 014 composition and single writable store, 015 independent integration check. |
| F15 | The audited branch has samples without a verified AlgoRecall consumer. | 020 contract, 026 separate audit, 027 isolated cross-repo run and 028 explicit private activation. Consumer implementation belongs to its owning repo. |
| F16 | Lint failure and incomplete CI filters/tests. | 008 owns resolution and CI. 015 verifies both modules. 007 carries any remaining Android permission callback check. |
| F17 | Fixed layouts and generic spoken controls need adaptive accessibility work. | 036 semantic Compose styles and 037 TalkBack, adaptive checks and platform verification. |
| F18 | Single-app wording, stale transport prose and ambiguous JDK setup. | This amendment documents ownership, the current per-leg transport path and launcher/daemon split. 008 verifies the clean toolchain and CI. |

## Expected verification

| Milestone | Automated evidence | Manual/device evidence |
| --- | --- | --- |
| M1 | Route and transport JVM suites, Node bridge tests, Route lint and debug assembly. Fake-clock and repository tests cover delayed accounting, midnight, malformed/replayed imports, transactional failures, duplicate submits and recovery. Run module-specific connected tests for Room/lifecycle and transport DataStore regressions. | Route Today through confirmed History, all variants and Settings/draft restore. Seeded upgrade and process death during intervals/Review/commit. Verify coexistence and independent stores on a test installation. |
| M2 | Pure policy/clock and connected Android tests for generations, permission races, process/clock changes, playback failures and stale notification actions. | Section 22 alarm rows on the intended physical phone with supplemental API coverage. Record due vs installed/delivered time, actual sound and notification visibility under lock, idle, reboot, OEM power modes, DND, volume, calls, routes, permission changes and overlaps. |
| M3 | Shared Kotlin/JS vectors, Auth/RTDB Emulator Suite ACL and window tests, phone outbox recovery and fresh browser read checks, plus the separately identified AlgoRecall test suites. | Paired phone/browser before and after completion, offline/reconnect, expiry, rotation and rollover, and negative afternoon/override/unbound flows. Authorized private smoke with selected practice scope before live enforcement. |
| M4 | Domain, repository and Compose tests for independent schedules, versioned variants, archiving and optional binding. | Edit two test habits and all three variants, revisit history, and verify new habits remain ungated. |
| M5 | Metrics over seeded eligible/unknown/outcome mixtures, DAO/filtered export checks, and connected Compose semantics/layout tests. | Inspect progress/export with partial evidence. Use TalkBack and verify small screens, large font/display size, themes, IME and system bars on target configurations. |

Audit baseline at the inspected commit records 7 Route JVM tests, 5 Node tests, 82 transport JVM tests and debug assembly passing. Route lint failed with `InvalidFragmentVersionForActivityResult`. The audit found Fragment 1.1.0 via Play Services Basement. RZ-ROUTE-008 will investigate and fix the cause. Android instrumentation, intended-phone behavior, actual Firebase rules/credentials and the consumer were unverified. This amendment verifies documentation and Git scope. Runtime evidence remains assigned to the pending tasks.

## Remaining product decisions

| Decision | Default and dependency |
| --- | --- |
| Afternoon clock while travelling, late-start acknowledgement, follow-up cadence and lock-screen actions | Start with Johannesburg clock time, prototype cadence, acknowledgement for the actively due stage and notification entry to the correct occurrence. Confirm any changes in 016/019. Identify the intended phone and OS/power settings for 007. |
| Narrower morning receipt cut-off or offline grace | Use the matching Johannesburg day as the proposed acceptance window. Confirm bounds in 020/022 and prove enforcement with server time. Never reopen a missed occurrence after midnight to accept an upload. |
| Which practice paths and accounts are involved, and what happens to a practice session already open on disconnect or rollover | Identify exact DSA/SQL entry points and local-state boundaries in 026, then test agreed behavior in 027 and name the specific binding and accounts in 028. New practice entry fails closed without a fresh authorized result. |
| First additional habit and any user-defined Priority order | Select a real example for 029 using the existing guided engine. Preserve existing Priority order in 030 unless a different policy is requested. |
| Override denominators and optional backup/retention | In 032 show overrides separately and disclose the denominator. 035 adds user-directed export. Additional excusal formulas, automatic archive/deletion and backup/restore need an explicit use case. |

The first implementation task is **RZ-ROUTE-008 — Establish the Route build and CI verification baseline**. It has no dependencies and gives every later task a clean test, lint and assembly gate.

## Documents modified and actual diff

| File | Change |
| --- | --- |
| [PLAN.md](PLAN.md) | Adds five milestone groups, 30 new Route tasks and the narrowed RZ-ROUTE-007. Records direct dependencies, one current agent/model per task, acceptance and verification. Retains the transport backlog scope and updates its two model assignments. |
| [AGENT_ROUTING.md](AGENT_ROUTING.md) | Brings the new routing guide from the original checkout into the feature worktree verbatim. |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Adds dual-app ownership, current prototype behavior, proposed Room/controller/engine/alarm/receipt boundaries, initial policies, pending device behavior and deferrals. Aligns transport history documentation with per-leg state and legacy records. |
| [CONTEXT.md](CONTEXT.md) | Records inspected build evidence and pending work, points to the first task, and aligns the transport handoff with its current per-leg implementation. |
| [AGENTS.md](AGENTS.md) | Scopes root documentation to both app modules, labels the existing transport guardrails and points to the routing guide. |
| [DONE_TASKS.md](DONE_TASKS.md) | Records the docs-only amendment as RZ-DOCS-007 and updates the prototype verification pointer to the split tasks. |
| [route/README.md](route/README.md) | Distinguishes JDK 17 launcher from Java 21 daemon criteria, labels alarm steps and bridge as prototype behavior, and points to the pending verification. |
| `route_architecture_and_plan_amendment_report.md` | Adds this task inventory, finding map, decision and verification record. |

The changes are confined to Markdown in the feature worktree. Against the audited PLAN, the two existing transport task blocks differ only in their model assignments. The entire `app/` tree was checked against the audited feature commit and `master`. Existing IDE changes, the original audit file and the routing work in the master checkout were preserved. No application code, APK installation, Firebase provisioning or AlgoRecall changes are part of this amendment. Changes remain uncommitted and local.
