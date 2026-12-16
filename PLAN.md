# RouteZAR Plan

## How this plan works
Pending Tasks are the implementation source for RouteZAR work. Each pending task should be detailed enough that a future prompt can say "Please implement task RZ-XXX in the PLAN" and the agent can execute from this file plus the required docs.

Use the [Agent Routing guide](AGENT_ROUTING.md) to choose exactly one recommended agent and one recommended model per pending task. Give work that needs a second model its own task ID.

Parking Lot / Future Ideas is not active work. A parking-lot idea must be promoted into Pending before implementation.

When a task is completed, remove it from Pending and add a compressed two-line summary to `DONE_TASKS.md`. The root docs cover both application modules. Update `ARCHITECTURE.md` for architecture, persistence, routing or model changes, and `CONTEXT.md` for product-state or handoff changes.

Task IDs use `RZ-<TRACK>-<NNN>`, for example `RZ-CALENDAR-001`, `RZ-TRIPS-001`, `RZ-DEDUCTIONS-001`, and `RZ-DOCS-001`.

## Current Focus
Route’s first priority is a verified local exercise workflow in `:route`. Preserve the original transport application in `:app` while advancing the Route roadmap.

Existing commute track: Weekend and holiday commute deduction bypass with settings override (RZ-DEDUCTIONS-005, RZ-DEDUCTIONS-006).

## Pending Tasks

Route tasks use the findings and device matrix from `route_comprehensive_architecture_audit.md` (RZ-ROUTE-AUDIT-001, 16 December 2026). [Architecture](ARCHITECTURE.md#route-proposed-architecture) sets the initial policies. The [amendment report](route_architecture_and_plan_amendment_report.md) maps findings and scope to tasks. Unqualified Kotlin filenames in these entries refer to `route/src/main/java/za/route/`.

After the local milestone, build the alarm track and the bridge in parallel where dependencies allow. The bridge contract and external audit can start after the occurrence model. Progress reports may follow the evidence available from each milestone. `RZ-ROUTE-007` retains the physical alarm check from the prototype plan. `RZ-ROUTE-027` and `RZ-ROUTE-028` own cross-client and intended-private-project verification.

### M1 — Durable habit and exercise engine

#### RZ-ROUTE-009 - M1.2 · Define stable habit, occurrence and attempt identities
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Give each dated obligation its own lifecycle and future-proof its identity.
  - **Audit findings** — F04, F09, F14
  - **Dependencies** — `RZ-ROUTE-008`
  - **Scope**
    - Define stable IDs for habit, routine, exercise, variant, variant-definition version, occurrence template, dated occurrence, attempt, completion and optional external prerequisite binding. Key a dated occurrence by stable template ID and Johannesburg service date. Definition, name and schedule edits preserve existing identities and snapshots. Preserve API 24 support when choosing the date/time implementation.
    - Define independent occurrence outcomes (open, completed, missed, overridden) and attempt states (running work/rest, paused, interrupted, review-ready, submitted, abandoned, expired). A same-day retry creates a fresh attempt for the original occurrence. Guard one active guided attempt while representing distinct outstanding occurrences.
    - Seed the existing routine and Standard, Short and Priority default definitions plus independent morning (no alarm) and afternoon (persistent alarm policy when enabled) templates. Model execution kind and a nullable prerequisite binding. Seed no active binding.
  - **Likely files or packages** — `route/src/main/java/za/route/Routine.kt` and proposed `za.route.domain`, Route JVM tests.
  - **Out of scope** — Room, Android wiring, additional execution engines and habit-management UI.
  - **Acceptance criteria** — Stable IDs survive reconstruction, version changes and date boundaries. Morning, afternoon and a synthetic unrelated template remain distinct. Expired, abandoned and overridden outcomes cannot act as completion.
  - **Automated verification** — `:route:testDebugUnitTest` with fixtures for duplicate materialization, Johannesburg midnight independent of device zone, restart, edits, overlapping obligations and retry.
  - **Manual verification** — Model-only work. Exercise the model through the M1 integration check.

  #### RZ-ROUTE-010 - M1.3 · Implement the deterministic guided exercise engine

  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — Clock settlement and interval boundaries can irreversibly misstate exercise evidence.
  - **Objective** — Account for elapsed time accurately at transitions and user commands.
  - **Audit findings** — F05, F10, F11
  - **Dependencies** — `RZ-ROUTE-009`
  - **Scope**
    - Implement pure Kotlin transitions for start/countdown, exercise and automatic or skipped rest, zero rest, pause/resume, extension, interruption/recovery, abandonment, review readiness and explicit submit intent. Inject wall and monotonic time at the boundary. Keep a submit intent distinct from a committed result.
    - Settle elapsed time to the timestamp of pause, skip, extend and lifecycle commands before applying their state changes. Target commands to the expected attempt and interval. Preserve each planned target and log extensions independently. Capture accounted exercise/rest durations, individual rest outcomes, pause duration/reason and exercise-level results.
    - Bound a late callback to a presented interval. Start the next creditable interval only after presentation and treat untrustworthy elapsed time as interruption. Preserve settled progress and require explicit resume. Use durable state, rather than cross-boot monotonic deltas, to recover.
  - **Likely files or packages** — Proposed `za.route.domain.timer`, `Routine.kt` extraction points, Route JVM tests.
  - **Out of scope** — Repository commits, Compose/platform wiring and physical-effort measurement.
  - **Acceptance criteria** — Elapsed time is nonnegative and assigned once. Missed callbacks, stale actions and reboot never credit unpresented exercises. Review requires valid interval results. Effort is optional and session-level.
  - **Automated verification** — `:route:testDebugUnitTest` with fake clocks for delayed ticks across multiple boundaries, commands between ticks, zero rest, late/rapid commands, extensions, wall-clock changes, reboot/interruption and invalid submit.
  - **Manual verification** — Pure engine work. Device presentation and lifecycle are checked in RZ-ROUTE-015.

  #### RZ-ROUTE-011 - M1.4 · Add the Route Room schema and atomic repository
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — Schema and atomicity choices determine recoverability of user history.
  - **Objective** — Create an authoritative, app-private repository for structured Route state.
  - **Audit findings** — F04, F06, F11
  - **Dependencies** — `RZ-ROUTE-009`, `RZ-ROUTE-010`
  - **Scope**
    - Store definitions and immutable versions, dated occurrences and schedule snapshots, attempt snapshots, exercise/rest/pause results, checkpoints, confirmed completions, missed/override outcomes and timestamped reminder evidence with provenance. Store unknown measurements as absent. Keep outstanding occurrences distinct and preserve old definitions.
    - Enforce unique template/date occurrence, one completion per occurrence and stable attempt-to-occurrence relationships with constraints and transactions. Make session outcome, completion and checkpoint update atomic. Expose transaction commands to the future coordinator and reserve the same transaction boundary for an outbox.
    - Export schema and cover non-destructive migrations. Keep the Room repository Route-only and unwired in production until cutover.
  - **Likely files or packages** — `route/build.gradle.kts`, proposed `za.route.data`, Route schema exports and `route/src/androidTest/`.
  - **Out of scope** — Legacy importer, application cutover, cloud queue/delivery and transport storage.
  - **Acceptance criteria** — A failed write leaves no partial result. Repeated/concurrent confirmation can only persist one completion. Historical snapshots and multiple open occurrences remain queryable. No fallback silently clears the database.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for constraints, transaction rollback/injected write failures, competing inserts, reopen and upgrade schema tests.
  - **Manual verification** — Repository-only work. Reopen and process-death journeys are covered by RZ-ROUTE-013 and 015.

  #### RZ-ROUTE-012 - M1.4 · Import `route_v1` with replay and source preservation
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — A faulty import could lose irreplaceable prototype records.
  - **Objective** — Preserve the recoverable prototype records across cutover.
  - **Audit findings** — F04, F06, F11
  - **Dependencies** — `RZ-ROUTE-011`
  - **Scope**
    - Inventory `journal`, `session`, `next`, `daily`, `minute` and legacy sync marker. Version the import and deterministically identify or deduplicate valid definitions, retained completions, overrides and active/review snapshots. Import prompt/schedule metadata as evidenced history or reconciliation hints. Legacy sync metadata is diagnostic only.
    - Decode independently so a malformed checkpoint cannot block valid journal records. Preserve undecodable or ambiguous source material when practical with an actionable import status, including contradictory records. Preserve genuine stored values and tag unknown provenance. Never reconstruct elapsed exercise, per-rest skip flags, audible playback, expired history or expected denominators from assumptions.
    - Commit records and import version transactionally, verify read-back against the source inventory, and keep the original prefs read-only after verified cutover. On failure/interruption retain the source and provide retry without double-import. Keep both the user’s original file and recovery evidence available.
  - **Likely files or packages** — Proposed `za.route.data.migration`, prototype serializer in `Routine.kt`, `Reminders.kt` preference adapter, Route JVM and instrumented fixtures.
  - **Out of scope** — Transport `transport_prefs`, destructive cleanup, backup service and cloud writes from imported records.
  - **Acceptance criteria** — Fresh and upgraded installs have coherent state. Replaying, crashing or rolling back import cannot duplicate history or lose source data. Existing reviews and checkpoints survive where evidence supports them.
  - **Automated verification** — Run `:route:testDebugUnitTest` for parser/ID fixtures and `:route:connectedDebugAndroidTest` for clean or replayed import, partial or malformed source, rollback, death/reopen around writes, and read-back and uniqueness of imported completions.
  - **Manual verification** — Upgrade a seeded test fixture with retained records and one malformed checkpoint. Compare source inventory, read-back and the resulting history.

  #### RZ-ROUTE-013 - M1.5 · Coordinate durable confirmation, recovery and day expiration
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — Commit/expiry races can create incorrect terminal outcomes.
  - **Objective** — Make the persisted outcome authoritative across commands and process death.
  - **Audit findings** — F04, F05, F06
  - **Dependencies** — `RZ-ROUTE-010`, `RZ-ROUTE-012`
  - **Scope**
    - Route typed commands from UI/lifecycle and platform adapters through a single coordinator. Rehydrate work, rest and paused/interrupted attempts from the last trustworthy checkpoint. Restore same-day review as unsubmitted. Separate user pauses from interruptions and reclaim only evidenced elapsed time.
    - Serialize submission and expiry under repository transactions. Resolve a retry by persisted completion identity first and check current Johannesburg day and eligibility inside the transaction for a new write. Publish Saved only after commit. On recoverable write failure retain Review with actionable feedback. After death around commit, return the existing result or resumable review.
    - Close eligible unfinished occurrences as missed at Johannesburg midnight and preserve all attempt evidence, including expired reviews. Later clock changes cannot reopen terminal outcomes. Keep abandonment eligible to retry while open, and explicit override terminal without credit. Never turn a tick, acknowledgement, override or abandonment into completion.
  - **Likely files or packages** — Proposed `za.route.session` and `za.route.data`, lifecycle adapter seam, Route tests.
  - **Out of scope** — Compose screen wiring, exact alarm reconciliation and Firebase delivery.
  - **Acceptance criteria** — Invalid transitions cannot save. Same-day retries after abandonment are independent attempts. Before/after-commit restarts converge on a single completion or intact review. Expired review cannot be submitted into either day.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for restored work/rest/paused/interrupted/review state, two submitters, failed writes, kill around commit, and just-before/at/after-midnight commands.
  - **Manual verification** — Reopen a seeded pending review and a seeded committed result through the normal app after RZ-ROUTE-014.

  #### RZ-ROUTE-014 - M1.6 · Wire Compose and cut over all production Route state paths
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Run the existing local exercise journey on Room and the coordinator.
  - **Audit findings** — F04, F06, F13, F14
  - **Dependencies** — `RZ-ROUTE-013`
  - **Scope**
    - Use a small controller or ViewModel and a manual composition root. Wire Today, independent morning/afternoon, Standard/Short/Priority, editor, exercise/rest countdowns, pending Review, committed Saved and History to read models and typed intents. Preserve editor drafts through recreation and a permission settings round trip. Keep the UI hierarchy.
    - Finish import and read-back before enabling mutations. Remove Activity, screens and callbacks as authoritative writers to the prototype journal. Disable the legacy Firebase publisher path at cutover so slot-based gating cannot bypass the future opt-in. Preserve its prototype evidence/fixtures.
    - Bridge the opt-in afternoon alarm to repository-backed state and typed commands where safely possible. Keep AlarmManager delivery separate from workout state. Prove basic delivery/quieting through the bridge or show the exact temporary limitation in-app and in the README until M2. Prevent the legacy receiver or playback service from mutating a competing journal or ringing for a terminal occurrence.
  - **Likely files or packages** — `MainActivity.kt`, `Screens.kt`, `Routine.kt`, `Reminders.kt`, `MorningSync.kt`, proposed `za.route.ui`, `route/README.md` (Kotlin paths in `za/route/`).
  - **Out of scope** — Visual redesign, robust alarm redesign, live receipt delivery and new habit-management controls.
  - **Acceptance criteria** — All supported local entry points use one repository. The editor and variants work, and History displays imported records and committed outcomes. Notification/lifecycle callbacks cannot grant completion. Alarm status reflects any verified interim limitation.
  - **Automated verification** — `:route:testDebugUnitTest :route:lintDebug :route:assembleDebug` and `:route:connectedDebugAndroidTest` for controller/Compose journeys, editor restoration, failed confirmation and competing legacy write paths.
  - **Manual verification** — Smoke Today → editor → each variant → countdown/rest → review → confirm → History. Exercise app Settings/recreation and a basic afternoon alarm workflow or verify its explicit degraded status.

  #### RZ-ROUTE-015 - M1.7 · Independently verify the durable local milestone
  - **Recommended Agent** — Claude Code
  - **Recommended Model** — Claude Sonnet 5.5
  - **Objective** — Collect evidence for the integrated local workflow and transport isolation.
  - **Audit findings** — F04, F05, F06, F10, F11, F13, F14, F16
  - **Dependencies** — `RZ-ROUTE-014`
  - **Scope**
    - Run boundary cases through public entry points: SAST midnight with partial/never-started/review states, invalid commands, delay accounting, same-day retry, draft/review recovery, process death, idempotent confirmation, legacy import and definition edits. Confirm afternoon cannot credit morning.
    - Compare `app/` to the audited branch and inspect module/application IDs and storage ownership. Run the transport regression suite and record any connected tests that were unavailable. Use the timer, local recovery and module coexistence rows of audit §22.
    - Record exact test revision and outcomes. File separately scoped corrections for failures.
  - **Likely files or packages** — Route JVM and connected tests, `app/` diff, `CONTEXT.md` and milestone evidence.
  - **Out of scope** — Implementing fixes, live Firebase and certifying M2 audio reliability.
  - **Acceptance criteria** — Each local acceptance invariant has repeatable evidence. Report any unrun device case as pending. Transport keeps its application and DataStore boundaries.
  - **Automated verification** — `:route:testDebugUnitTest :route:lintDebug :route:assembleDebug :app:testDebugUnitTest`, Node bridge tests, `:route:connectedDebugAndroidTest :app:connectedDebugAndroidTest` and `git diff --exit-code` for `app/` against the audited baseline.
  - **Manual verification** — Exercise seeded upgrade, process kill and review recovery. Run both apps on an authorized test install and verify Route exercise state and transport balance/history/commute reminder actions are independent.

### M2 — Reliable afternoon alarms

  #### RZ-ROUTE-016 - M2 · Model persistent alarm stages and conflict policy
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — Deadline and conflict policy must remain correct across repeated and concurrent signals.
  - **Objective** — Give each enabled afternoon occurrence an independent, durable reminder lifecycle.
  - **Audit findings** — F01, F02, F11, F13
  - **Dependencies** — `RZ-ROUTE-015`
  - **Scope**
    - Model original scheduled due time, acknowledgement, preparation deadline, overdue start, repeat and completion prompts. Use stable occurrence/stage/generation keys and persist effective deadlines and evidence. Default to current cadence/acknowledgement policy as documented in architecture unless the owner opts to change it.
    - Support early, during-prep and late start, explicit cancellation/disable, override, completion, expiry and retry after abandonment. Acknowledgement quiets audio but grants zero credit. End the prompt sequence on terminal commit and preserve outcome evidence. Keep a recoverable paused/review obligation.
    - Represent a blocked/conflicting attempt as a distinct state. Preserve both obligations, original due time and current attempt. On clearance resume eligible enforcement without creating a false acknowledgement or counting an unplayed reminder.
  - **Likely files or packages** — Proposed `za.route.alarm.policy`, `za.route.data` alarm state, `Reminders.kt` policy extraction.
  - **Out of scope** — OS scheduling, playback and notification UI.
  - **Acceptance criteria** — Policies are idempotent, deterministic and occurrence-specific. Early/late paths, prep/review follow-ups, cancellation/override and concurrent active routines have defined outcomes.
  - **Automated verification** — `:route:testDebugUnitTest` and targeted Room instrumented tests for deadline transitions, overlap, repeated acknowledgement, prep at midnight, abandon/retry and submit-versus-delivery ordering.
  - **Manual verification** — Confirm chosen policy in the intended-phone sequence under RZ-ROUTE-007.

  #### RZ-ROUTE-017 - M2 · Reconcile occurrence-specific exact alarms with Android
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — OS registration, cancellation and callbacks race across reboot, access and date changes.
  - **Objective** — Make exact delivery recoverable and generation-aware.
  - **Audit findings** — F01, F02, F06, F13
  - **Dependencies** — `RZ-ROUTE-016`
  - **Scope**
    - Use occurrence, stage and generation in `PendingIntent` identity and validate each dispatch against durable expected state. Persist intended deadline separately from OS install/delivery outcome. Isolate cancellation and supersession to the target occurrence and reconcile legacy tokens at cutover.
    - Reconcile on startup/process recreation, boot including documented first-unlock behavior, package replacement, exact-alarm permission changes/return from settings and clock/timezone changes. A consumed or missing due alarm reconciles promptly without moving its due deadline on repeated opens. Avoid duplicate catch-up commands.
    - Reject obsolete, reordered, duplicate and cross-midnight callbacks before stage mutation, notification or playback. Surface exact-alarm access and schedule/install failures independently. Keep AlarmManager as the delivery mechanism.
  - **Likely files or packages** — `Reminders.kt`, `AndroidManifest.xml`, proposed `za.route.alarm.schedule`, Room alarm state and Route tests.
  - **Out of scope** — WorkManager delivery, audio focus and notification UX.
  - **Acceptance criteria** — An unrelated occurrence cannot replace an existing obligation. Repeated refresh never postpones due work. Stale callbacks cannot resurrect yesterday or a completed/overridden occurrence. Permission races remain recoverable and observable.
  - **Automated verification** — `:route:testDebugUnitTest :route:lintDebug` and `:route:connectedDebugAndroidTest` for token identity, due/install/reconcile races, injected permission loss, reboot/time events and terminal-vs-delivery invalidation.
  - **Manual verification** — On a test device compare expected and installed deadlines before/after reopen, denied/regranted exact access, reboot and a clock change.

- **RZ-ROUTE-018** - M2 · Handle playback failures and report delivery evidence
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Give an active alarm one recoverable playback owner and accurate delivery status.
  - **Audit findings** — F03, F11, F13
  - **Dependencies** — `RZ-ROUTE-017`
  - **Scope**
    - Use a single media playback foreground service with token revalidation before playback or foreground notification updates. Handle foreground-start exceptions, missing tones, asynchronous player errors, audio-focus grant/loss and cleanup across repeat, stop and watchdog paths.
    - Persist separate dispatch, playback-started, notification-only, blocked/failed and stopped outcomes keyed to the occurrence and generation. Surface actionable diagnostics for notification permission, channel, alarm access, schedule and playback. Use policy-driven retry/recovery when eligible and word status so playback initiation cannot be read as proven audible sound.
    - Check behavior under volume, DND, calls, Bluetooth and manufacturer restrictions. Record platform limitations around force-stop, first unlock, battery policy and allowed starts.
  - **Likely files or packages** — `Reminders.kt`/`RingService`, `AndroidManifest.xml`, proposed `za.route.alarm.playback`, `route/README.md`.
  - **Out of scope** — New alarm policy, forced full-screen takeover and any claim of guaranteed audibility.
  - **Acceptance criteria** — A stale start cannot play. Failed playback exposes a recoverable or explicit degraded state. One occurrence’s cleanup leaves unrelated future obligations scheduled.
  - **Automated verification** — `:route:testDebugUnitTest :route:lintDebug` and `:route:connectedDebugAndroidTest` with fake player/focus adapters, failure callbacks, competing generations and service cleanup.
  - **Manual verification** — Exercise broken/missing tone, zero and audible volume, call/focus loss, Bluetooth and denied notifications on available hardware. Complete the remaining matrix in RZ-ROUTE-007.

- **RZ-ROUTE-019** - M2 · Bind notification actions and alarm diagnostics to an occurrence
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Let the user reach and act on the right obligation from Android surfaces.
  - **Audit findings** — F02, F03, F13
  - **Dependencies** — `RZ-ROUTE-018`
  - **Scope**
    - Open the matching dated occurrence from a notification or alarm-clock entry and route supported acknowledgement/start interactions to typed commands with the expected identity, stage and generation. Apply lock-screen visibility policy and validate again before any mutation.
    - Show initial, preparation, overdue, completion-pending and conflict states, plus separate alerts for access, channel, scheduling and playback issues. Expose an explicit occurrence override distinct from abandoning a workout or disabling future alarms. Keep editor drafts on Settings round trips.
    - Return obsolete actions to a truthful current screen without rearming old work or displaying a false acknowledgement. Keep existing navigation conventions unless an occurrence entry requires local routing.
  - **Likely files or packages** — `MainActivity.kt`, `Screens.kt`, `Reminders.kt`, proposed `za.route.alarm.notification` and `za.route.ui`.
  - **Out of scope** — Full-screen intent, visual redesign, device sign-off and granting credit from notifications.
  - **Acceptance criteria** — A notification tap and each supported action resolve the exact current obligation. Permission and playback diagnostics can be understood independently. Terminal/overlap behavior matches the coordinator policy.
  - **Automated verification** — Run `:route:connectedDebugAndroidTest` for Intent/action identity, stale clicks, editor restoration and status rendering. Run `:route:lintDebug`.
  - **Manual verification** — Check lock/unlock, notification tap and acknowledgement, permission/channel settings, overlap and override/abandon controls on the intended phone.

- **RZ-ROUTE-007** - M2 verification · Verify afternoon alarms on the intended physical phone
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Close the physical alarm portion of the original RZ-ROUTE-007 smoke test with observed evidence.
  - **Audit findings** — F01, F02, F03, F11, F13, F16
  - **Dependencies** — `RZ-ROUTE-019`
  - **Scope**
    - Run audit §22’s alarm and permission rows: clean install/grant/deny/regrant, cold/idle/locked delivery, Doze/Battery Saver/OEM restrictions, initial ring and prep expiry, early/late start, Review reprompt, submit-once/override/abandon, overlap, obsolete delivery and SAST rollover/time edits.
    - Cover Recents swipe, process kill, FGS task stop, Settings force-stop/relaunch, reboot before/after first unlock and signed update. Test channel and lock-screen visibility, DND, zero/audible volume, missing tone, Bluetooth/headsets, calls and focus interference. Record phone model, OS, target/API, test settings, intended/installed deadlines, actual audio/notification outcomes and recovery.
    - Use appropriate emulator/API coverage for platform branches the intended phone cannot exercise. Route §22’s timer/data/coexistence rows to RZ-ROUTE-015, bridge to 027/028 and accessibility to 037. Track failed rows and unsupported platform conditions explicitly.
  - **Likely files or packages** — Verification evidence and Route limitations in `CONTEXT.md` and `route/README.md`.
  - **Out of scope** — Implementation corrections, Firebase project testing and AlgoRecall activation.
  - **Acceptance criteria** — Each applicable alarm row has evidence on the intended phone plus supplemental coverage where needed. Force-stop, OEM/access/audio limits are documented. Any outstanding row stays pending and any defect gets a separate scoped task.
  - **Automated verification** — Run Route JVM, lint and connected alarm/notification tests from the revision under test. Record their versions alongside the device matrix.
  - **Manual verification** — Intended physical phone required for real audio and OEM power results. Include applicable API 24–25, 26+, 31–32 and 33+ paths via available emulator/device coverage, with particular attention to API 34 and target 35 behavior.
  - **Carried from RZ-ROUTE-008** — On an isolated Android 13+ test install, exercise and record both notification permission grant and denial callbacks. No suitable attached test device was available during the baseline work.

### M3 — Firebase and selective AlgoRecall integration

- **RZ-ROUTE-020** - M3 · Specify the versioned receipt and selective prerequisite contract
  - **Recommended Agent** — Claude Code
  - **Recommended Model** — Claude Sonnet 5.5
  - **Objective** — Define the smallest verifiable receipt for an explicitly linked occurrence.
  - **Audit findings** — F07, F09, F15
  - **Dependencies** — `RZ-ROUTE-009`
  - **Scope**
    - Specify schema/version, prerequisite ID, dated occurrence ID and Johannesburg date, stable receipt identity, explicitly confirmed fact and server acceptance evidence. Use one canonical key per prerequisite/day with exact immutable replay semantics. Exercise names, variant, measured duration, effort and learning state stay local.
    - Define shared Kotlin/JS validity fixtures, legacy v1 rejection/containment, expiry and freshness semantics. The proposed first window ends at SAST midnight. Early or delayed uploads outside the trusted window cannot unlock practice. Keep day identity independent of phone/browser clock.
    - Specify activation as explicit selection of the first morning exercise template/binding and derived dated instances. All approved variants of that occurrence qualify after durable submit. Afternoon, unbound mornings and other habits have no receipt eligibility.
  - **Likely files or packages** — `route/bridge/` contract and fixtures, `Routine.kt`/proposed `za.route.sync`, `ARCHITECTURE.md`.
  - **Out of scope** — Rule deployment, identity setup, outbox implementation and changes in AlgoRecall.
  - **Acceptance criteria** — Fixtures express valid selected morning and negative cases including unbound, afternoon, unknown version, partial/malformed and stale/future values. The contract identifies trusted bounds and distinguishes local completion from acceptance.
  - **Automated verification** — `node --test route/bridge/*.test.mjs` and `:route:testDebugUnitTest` for shared contract vectors and payload minimization.
  - **Manual verification** — Review fixtures with the AlgoRecall audit owner during contract handoff. Live pairing belongs to RZ-ROUTE-028.

- **RZ-ROUTE-021** - M3 · Separate Firebase phone writer and browser reader identities
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Establish explicit pairing with least-privilege identities.
  - **Audit findings** — F07, F12, F15
  - **Dependencies** — `RZ-ROUTE-020`
  - **Scope**
    - Establish a phone-writer and distinct authenticated browser-reader identity and scope the pairing to the explicit prerequisite. Provide an authorized pairing/re-pairing path with clear wrong account, no configuration, revoked, reinstall and rotation states.
    - Keep local config private and use emulator/sample configuration in the repo. Provide shared identity fixtures and a default-off Route integration state. Reject same-UID pairing and remove trust in outdated pairings when rotated.
  - **Likely files or packages** — `MorningSync.kt`, `route/bridge/firebase_local.example.xml`, `route/bridge/` fixtures and `route/README.md`.
  - **Out of scope** — Live project deployment, trust policy for receipt dates and AlgoRecall implementation.
  - **Acceptance criteria** — Unconfigured Route remains local, reader and writer are distinct and scoped, and mismatches surface without changing local completion.
  - **Automated verification** — `:route:testDebugUnitTest` and Node tests for pairing/error cases. Deployed ACL behavior is asserted in RZ-ROUTE-025.
  - **Manual verification** — Use test identities to exercise pair/re-pair, wrong account and a phone UID change. Live use waits for activation.

- **RZ-ROUTE-022** - M3 · Enforce trusted receipt windows and immutable acceptance
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — Receipt authorization, time validation and immutability control practice access.
  - **Objective** — Enforce the versioned contract using server-side validation.
  - **Audit findings** — F07, F12
  - **Dependencies** — `RZ-ROUTE-021`
  - **Scope**
    - Constrain reads and writes to intended identities and prerequisite paths. Validate complete payload shape and types, date/path/occurrence identity and trusted bounds. Establish the acceptance timestamp with RTDB server time. Avoid treating a client-supplied SAST date or created-at value as evidence of a valid window.
    - Allow only the first valid canonical creation and exact idempotent replay. An exact replay may resolve to already accepted even after expiry, while an expired first creation or a changed payload cannot succeed. Reject overwrites, deletes, stale/future keys, superseded identities and unrelated prerequisites.
    - Prove the SAST window rules can be enforced using trusted bounds in the emulator. If rules alone cannot prove the chosen policy, keep enforcement disabled and write a separately scoped plan for the smallest trusted validation path.
  - **Likely files or packages** — `route/bridge/database.rules.json`, contract fixtures and focused emulator tests under `route/bridge/`.
  - **Out of scope** — Production deployment, custom services without a scoped decision, reader integration and outbox retries.
  - **Acceptance criteria** — The server rejects unauthorized, untrusted-window and altered writes. Reader, writer and schema checks agree. Acceptance evidence remains immutable.
  - **Automated verification** — Run targeted RTDB/Auth emulator cases for SAST boundaries, invalid dates/types, wrong path, UID rotation, concurrent creates, replays and attempted modification/deletion.
  - **Manual verification** — Rule-only task. Real-config checks belong to RZ-ROUTE-028.

- **RZ-ROUTE-023** - M3 · Commit eligible completions and outbox records together
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.2 Sol
  - **Model rationale** — An interrupted completion/outbox transaction can lose the only valid delivery intent.
  - **Objective** — Persist the exact delivery intent when an eligible local completion becomes durable.
  - **Audit findings** — F07, F08
  - **Dependencies** — `RZ-ROUTE-015`, `RZ-ROUTE-020`
  - **Scope**
    - Reserve a unique outbox row per canonical receipt with immutable payload, binding, date and expiry. Commit it in the same Room transaction as explicit eligible confirmation. Keep status and acknowledgement metadata separate from the immutable payload.
    - Enqueue only for an explicitly enabled binding and its eligible completion. Disable legacy slot-based/foreground sending paths. Imported completions, afternoon, overrides and unbound templates create no delivery intent. Document prospective activation and the evidence required for any later backfill decision.
    - Return the same local completion and outbox state after retry or crash. Keep Room upgrade non-destructive and leave delivery to the worker task.
  - **Likely files or packages** — Proposed `za.route.data.outbox`, Room migrations/schema, `za.route.session`, `MorningSync.kt` cleanup.
  - **Out of scope** — Network delivery, private Firebase configuration and backfill.
  - **Acceptance criteria** — Transactions cannot split completion and eligible outbox state, and receipt/attempt/occurrence uniqueness survives repeated confirmation. Local confirmation performs independently of connectivity.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for table upgrade, rollback, concurrent submits, reopen, disabled bindings and ineligible/imported fixtures.
  - **Manual verification** — Verify offline confirmation through Route in RZ-ROUTE-024.

- **RZ-ROUTE-024** - M3 · Deliver the outbox with bounded retries and sync diagnostics
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Recover delivery across offline periods and process death.
  - **Audit findings** — F08, F12
  - **Dependencies** — `RZ-ROUTE-022`, `RZ-ROUTE-023`
  - **Scope**
    - Add a process-independent publisher using network-constrained retry work and a single in-flight claim per receipt. Reconcile pending work on restart and preserve backoff/expiry. WorkManager is used for deferred receipt delivery only.
    - Resolve duplicate or uncertain acknowledgements against the stable canonical receipt. Stop retrying permanent denial and expired first delivery, recover retryable errors and display pending/retryable/synced/failed/expired and pairing status. Local success remains visible even during cloud failure.
    - Adapt the JavaScript observer to the versioned schema and require a fresh, authorized same-day result after reconnect. Fail closed on cache-only, denied, offline or rolled-over state. Ensure teardown unsubscribes and clears stale access state.
  - **Likely files or packages** — `MorningSync.kt`, proposed `za.route.sync` worker/adapters and Route status UI, `route/bridge/morning_gate.mjs`/tests.
  - **Out of scope** — Live gate activation, changing local confirmation semantics and changes to AlgoRecall.
  - **Acceptance criteria** — Offline confirmation stays durable, retry survives process death and canonical acceptance is idempotent. Reader cannot unlock on retained data after disconnect/reconnect until authorization and freshness are confirmed.
  - **Automated verification** — Run `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for publisher claims, death, expiry, lost acknowledgement and denied auth. Run Node tests for observer freshness and cleanup.
  - **Manual verification** — Confirm offline on a seeded test device, kill/restart, reconnect before/after expiry, verify UI evidence and retry outcomes.

- **RZ-ROUTE-025** - M3 · Independently verify Firebase security and recovery in the Emulator Suite
  - **Recommended Agent** — Claude Code
  - **Recommended Model** — Claude Opus 5.5
  - **Model rationale** — Independent verification must catch authorization and stale-read failures before the gate can control practice access.
  - **Objective** — Run the real rules and SDK paths under isolated test identities.
  - **Audit findings** — F07, F08, F12
  - **Dependencies** — `RZ-ROUTE-024`
  - **Scope**
    - Provide repeatable isolated Auth/Realtime Database emulator checks for unauthenticated and unpaired identities, paired reader/writer, wrong paths, reader writes, malformed and unknown-version payloads, expired/future window, concurrent creates, identical replay, overwrite/delete denial and identity rotation.
    - Exercise the phone outbox and browser observer against emulator SDK events. Cover precompleted day, offline/reconnect, expiry, fresh authorization or denial after reconnect, rollover, listener cleanup and negative afternoon/unbound cases. Where the client cannot prove freshness, keep the gate locked and record the limitation. Record tool commands and observed behavior.
    - Report failures with separate correction tasks and keep live enforcement pending verification.
  - **Likely files or packages** — `route/bridge/` emulator tests/config and evidence, Route test harness and setup docs.
  - **Out of scope** — Live project or rules deployment, production signing and AlgoRecall changes.
  - **Acceptance criteria** — Both actual SDK clients exercise rules with distinct identities. A stale/local-only receipt or unauthorized read cannot unlock. Local completion remains durable if delivery fails.
  - **Automated verification** — Repeatable Firebase Emulator Suite runner, `node --test route/bridge/*.test.mjs` and connected Route test client against the emulator where required.
  - **Manual verification** — Inspect the emulator run and verify one offline/reconnect scenario across both actual clients in a test environment.

- **RZ-ROUTE-026** - M3 · Audit MyWorkspace/AlgoRecall in its own repository
  - **Recommended Agent** — Claude Code
  - **Recommended Model** — Claude Sonnet 5.5
  - **Objective** — Identify the consumer entry points and prove where a read-only gate can live.
  - **Audit findings** — F12, F15
  - **Dependencies** — `RZ-ROUTE-020`
  - **Scope**
    - Obtain the intended repository, revision and instructions. Inspect DSA/SQL entry points, deep links, existing locks/precedence, sign-in, offline lifecycle, local learning state, SRS, review history and capacity-aware scheduling.
    - Produce audit evidence and refine a separate, repository-owned adapter task with owner-selected practice scope, pairing/freshness policy and tests. Supply representative fixtures and the command/test entry points back to Route.
    - Keep phone execution and confirmation exclusive to Route. The consumer must offer no exercise start, finish or manual duration entry.
  - **Likely files or packages** — AlgoRecall repository audit/plan location to be identified there. Route contract and handoff notes.
  - **Out of scope** — Editing AlgoRecall application code in this task, live integration and learning data migration.
  - **Acceptance criteria** — Record the audited revision, verified boundary, candidate gate paths, prerequisites and agreed handoff. Implementation is separately scoped in the owning repo.
  - **Automated verification** — Run existing AlgoRecall tests relevant to the inspected entry points when available. Record commands/results or an actionable reason they could not run.
  - **Manual verification** — Walk selected practice and unrelated learning entry points on an isolated sample if available. Record anything still unverified.

- **RZ-ROUTE-027** - M3 · Validate the cross-repository contract before any live gate
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Validate Route and the separately implemented read-only consumer as a system.
  - **Audit findings** — F07, F08, F12, F15
  - **Dependencies** — `RZ-ROUTE-025`, `RZ-ROUTE-026`
  - **Scope**
    - Requires the approved AlgoRecall adapter from its own repo and known test revisions of both clients. Compare shared contract fixtures and run their actual integration through the isolated emulator.
    - Exercise completion before and after opening practice, all approved variants, offline/reconnect, stale/cached/denied reads, expiry/retry, reload, rollover, wrong pairing and unrelated afternoon or unbound habits. Check only selected practice entry points receive the prerequisite decision.
    - Prove practice state, review history, SRS and capacity-aware scheduling remain local and unchanged by receipt events. Check no laptop duration or exercise action exists.
  - **Likely files or packages** — `route/bridge/` contract/integration tests and evidence, AlgoRecall test entry points from RZ-ROUTE-026.
  - **Out of scope** — Implementing the AlgoRecall adapter, private project deployment and enabling enforcement.
  - **Acceptance criteria** — Record reproducible evidence by client revision that the selected contract works end to end and unrelated practice/learning pathways are unaffected.
  - **Automated verification** — Run shared Kotlin/JS fixture suites, Firebase emulator end-to-end tests and the consumer regression suites named by the audit.
  - **Manual verification** — With isolated phone/browser test clients, rehearse waiting and precompleted paths, reconnect denial and rollover.

- **RZ-ROUTE-028** - M3 · Explicitly activate the selected morning prerequisite
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Enable the first optional prerequisite only after explicit selection and verified pairing.
  - **Audit findings** — F07, F08, F12, F15
  - **Dependencies** — `RZ-ROUTE-027`
  - **Scope**
    - Record the owner’s exact approved morning occurrence template/binding and affected practice entry points. Require authorized private project configuration and separate phone-writer/browser-reader identities. Keep unconfigured installs and all other templates independent.
    - Verify both clients in the intended private RTDB project before enabling enforcement on the agreed entry points. Check default-off, explicit activation, disable/re-pair behavior and failure messages. Verify no learning data crosses the boundary and Route continues to own all exercise actions.
    - Record tested revisions, binding and evidence without including credential values. Leave enforcement off if authorization or pre-activation contract evidence is missing.
  - **Likely files or packages** — Route pairing/binding configuration and `route/README.md`, cross-repo activation evidence. Consumer-side changes follow its own accepted plan.
  - **Out of scope** — Broad gate rollout, generic habit management and changes to learning state or scheduler.
  - **Acceptance criteria** — Only the explicitly selected confirmed morning grants the first prerequisite. Afternoon, morning override, unbound mornings and unrelated practice remain independent. Either client’s default configuration can run without the integration.
  - **Automated verification** — Re-run RZ-ROUTE-025 and 027 suites at activation revisions and record selected binding validation.
  - **Manual verification** — With authorized private config and test data, verify both paired clients, precompleted and waiting paths, negative afternoon and override, denied read and disable before live enforcement.

### M4 — Habit management and variants

- **RZ-ROUTE-029** - M4 · Manage independent habits and occurrence schedules
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Make the existing guided workflow reusable across separate habits and schedules.
  - **Audit findings** — F09
  - **Dependencies** — `RZ-ROUTE-019`
  - **Scope**
    - Add ordinary management for multiple independent habits/routines with stable IDs and editable occurrence templates. Scope the first new habit to an existing supported execution kind. Use the existing alarm policy boundary per template, preserving opt-out and independent scheduling.
    - Version schedule edits, keep existing dated records and historical definition links, and let users archive records’ definitions without erasing history. The seeded workout opens directly as before.
    - Keep new habits and templates unbound by default, including another morning on the same day.
  - **Likely files or packages** — Proposed `za.route.domain`, `za.route.data`, Compose management screens and scheduler adapter.
  - **Out of scope** — New execution engines, configurable variants UI and broad cloud activation.
  - **Acceptance criteria** — Two independent habits can have distinct schedules/open occurrences. Editing or archiving one preserves the other's history, alarms and gate behavior.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for two habits, overlaps, schedule changes, archival and an unbound morning.
  - **Manual verification** — Create a second habit and change each schedule on a test device. Check that the existing seeded workflow and history still work.

- **RZ-ROUTE-030** - M4 · Edit and version Standard, Short and Priority variants
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Let users tune each supported routine variant without changing historical results.
  - **Audit findings** — F09, F10
  - **Dependencies** — `RZ-ROUTE-015`
  - **Scope**
    - Seed prototype Standard, rounded-up half-length Short and priority-filtered targets as editable defaults. Allow separately configurable valid durations for each approved variant and editable Priority exercise selection. Preserve stable exercise and variant IDs across rename and edits.
    - Store new immutable versions on edit, snapshot execution templates at attempt start, and keep prior versions available to history. Keep session extensions separate from planned targets and let all supported variants satisfy the corresponding occurrence.
  - **Likely files or packages** — Proposed `za.route.domain`, `za.route.data`, existing editor in `Screens.kt` and Route tests.
  - **Out of scope** — User-defined exercise ordering policy, new variants beyond the three and analytics.
  - **Acceptance criteria** — Independent edits survive restart. Existing attempts/history reference prior definitions. A configured Short or Priority session confirms exactly as its corresponding Standard would.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for version references, validation, default seeds, all approved variants and editor persistence.
  - **Manual verification** — Edit each variant and Priority selection during a test journey, then compare old and new history.

- **RZ-ROUTE-031** - M4 · Expose optional prerequisite designation
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Manage explicit per-template prerequisite intent while retaining default local operation.
  - **Audit findings** — F09, F15
  - **Dependencies** — `RZ-ROUTE-020`, `RZ-ROUTE-029`
  - **Scope**
    - Expose optional designation and removal for supported templates. Use stable binding IDs with applicability dates and preserve historical binding snapshots. Show inactive or unavailable state when the companion contract or pairing is missing.
    - Apply the first integration’s selective morning restriction to eligible designation. Keep newly created habits, nonselected mornings and afternoons independent. Changing designation must not retroactively create receipts or activate a new practice gate.
  - **Likely files or packages** — Management UI, proposed `za.route.domain` and `za.route.data` binding records and options.
  - **Out of scope** — Private activation, additional practice contracts and new execution kinds.
  - **Acceptance criteria** — Default templates are unbound. Removing or moving a designation affects only eligible future behavior under the approved contract. No independent template inherits another's binding.
  - **Automated verification** — `:route:testDebugUnitTest` and `:route:connectedDebugAndroidTest` for designation default, switching, removal, historical state and negative cases.
  - **Manual verification** — Create an ungated habit and inspect designation, removal and inactive status from the management flow.

### M5 — Progress and UI refinement

- **RZ-ROUTE-032** - M5 · Report evidenced completion, misses and variant use
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Compute trustworthy occurrence-level outcomes and expose variant usage.
  - **Audit findings** — F11
  - **Dependencies** — `RZ-ROUTE-015`
  - **Scope**
    - Base counts and rates on known scheduled/eligible occurrences with recorded outcomes. Show completed, missed and overridden separately and disclose the denominator and coverage period. Treat open, disabled and imported unknown periods according to recorded evidence. Defer an excused-rate interpretation until explicitly chosen.
    - Report Standard, Short and Priority counts separately with explicit population (submitted or attempted) and coverage. Leave missing attempts or denominators unknown. Group by stable IDs/date and handle no-data and partial-data states.
  - **Likely files or packages** — Proposed `za.route.analytics`, DAO queries, progress UI and JVM fixtures.
  - **Out of scope** — Timing, alarm dependence and unsupported historical estimates.
  - **Acceptance criteria** — Counts and rates reconcile with known occurrences and stay clearly marked when evidence is partial. Variants report separately without double-counting attempts as completion.
  - **Automated verification** — `:route:testDebugUnitTest` plus DAO fixture tests for completed/missed/open/overridden/unknown dates, variant mix and edits.
  - **Manual verification** — Compare the progress screen to a mixed seeded fixture and verify the disclosure for imported history.

- **RZ-ROUTE-033** - M5 · Report exercise progression and accounted interval timing
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Show progression and timing from stable IDs and measured evidence.
  - **Audit findings** — F10, F11
  - **Dependencies** — `RZ-ROUTE-015`
  - **Scope**
    - Group progression by exercise ID across definition versions and display planned targets, extensions and actually accounted interval time separately. Summarize rest outcomes, pauses and interruptions from recorded events with clear sample coverage.
    - Keep effort optional and session-level. Show legacy aggregate or target-only data with its provenance and omit unsupported per-exercise or interruption metrics.
  - **Likely files or packages** — Proposed `za.route.analytics`, exercise result queries and progress UI.
  - **Out of scope** — Physical-effort measurement, exercise-specific effort, inferred historical durations and alarm analytics.
  - **Acceptance criteria** — Rename preserves progression identity. Measured durations and targets remain distinguishable. Partial rest, skip and interruption are attributed only when individually recorded.
  - **Automated verification** — `:route:testDebugUnitTest` plus DAO fixtures for target vs measured time, extensions, rename, skips, pauses, interrupted sessions and legacy gaps.
  - **Manual verification** — Inspect progression after editing a seeded exercise and compare a resumed attempt with an imported target-only record.

- **RZ-ROUTE-034** - M5 · Report preparation delays and alarm dependence
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Present alarm timing and reliance trends from persisted, attributable events.
  - **Audit findings** — F11
  - **Dependencies** — `RZ-ROUTE-007`
  - **Scope**
    - Use original due, acknowledgement, preparation deadline, start and review-ready/submit timestamps to report supported delays. Distinguish no dispatch, notification-only, playback started, degraded/failed and unknown. Use playback signals for playback-start metrics. Keep observed audibility separate.
    - Define any dependence trend with a clear eligible population including missed/overridden and early/no-reminder cases where evidenced. Duplicate signals, old generations and imported incomplete evidence must not inflate metrics.
  - **Likely files or packages** — Proposed `za.route.analytics`, alarm evidence queries and progress UI.
  - **Out of scope** — Audible-alarm estimates and unsupported causal or historical inference.
  - **Acceptance criteria** — Fixtures reconcile early, overdue, missed, overridden, failed, duplicated and partial evidence. Delay trends require both relevant timestamps and identify coverage.
  - **Automated verification** — `:route:testDebugUnitTest` plus DAO fixtures for delay, deduplication, absent timestamps and rollover.
  - **Manual verification** — Compare reported trends to a seeded sequence covering early start, prep delay and notification-only failure.

- **RZ-ROUTE-035** - M5 · Filter and export Route history
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Let the user find and export locally recorded outcomes and their evidence.
  - **Audit findings** — F11, F13
  - **Dependencies** — `RZ-ROUTE-032`
  - **Scope**
    - Filter by date, habit/routine, occurrence outcome and variant. Use stable IDs, archived versions and readable fallback names for legacy records. Ensure the scope of an export is visible and use a user-directed file picker/share flow.
    - Export a documented format containing outcomes and supported timing/definition fields with explicit missing/provenance markers. Keep partial file failure actionable and preserve all original records. Keep transport data, credentials and raw pairing config outside the export.
  - **Likely files or packages** — `Screens.kt`/history UI, repository history queries, proposed `za.route.export` and Route tests.
  - **Out of scope** — Automatic backup/sync, import/restore and destructive pruning.
  - **Acceptance criteria** — Filtered views and exported rows match the chosen scope and retain recorded history faithfully. Canceled/failed export is recoverable. Export introduces no cloud or transport coupling.
  - **Automated verification** — `:route:testDebugUnitTest` for formatting and filtering plus `:route:connectedDebugAndroidTest` for picker/cancel/failure and query parity.
  - **Manual verification** — Export a filtered fixture, open the selected output and verify archived names, variant/outcome data and missing fields.

- **RZ-ROUTE-036** - M5 · Consolidate semantic Compose styling
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Give Route screens consistent Material 3 styling without rewriting workflow.
  - **Audit findings** — F13, F17
  - **Dependencies** — `RZ-ROUTE-019`
  - **Scope**
    - Extract semantic color, typography, shape and spacing tokens with readable light/dark states. Reuse components for status, timer and primary/secondary actions across existing entry points. Apply consistent insets, scrolling and error/fallback states.
    - Keep today and active timer actions easy to reach. Preserve navigation and controller behavior while adjusting visual layouts.
  - **Likely files or packages** — Proposed `za.route.ui.theme`, `Screens.kt`, Activity theme and Route resources.
  - **Out of scope** — Changing scheduling, attempt logic, metrics and device accessibility sign-off.
  - **Acceptance criteria** — Existing screens use semantic styling and retain functional controls across compact/typical widths and system themes.
  - **Automated verification** — `:route:lintDebug :route:assembleDebug` and focused Compose tests for rendered status/actions and layout variants.
  - **Manual verification** — Review small and typical devices in light/dark, including editor keyboard, review and alarm conflict screens.

- **RZ-ROUTE-037** - M5 · Make timer and alarm states accessible and verify adaptive layouts
  - **Recommended Agent** — Codex
  - **Recommended Model** — GPT-6.1 Terra
  - **Objective** — Make every core decision and action available on small screens and with assistive settings.
  - **Audit findings** — F13, F17
  - **Dependencies** — `RZ-ROUTE-036`
  - **Scope**
    - Add meaningful labels for duration steppers and priority controls, readable timer semantics, focus traversal and phase-change announcements without announcing each tick. Cover alarm stage, action and degraded status in spoken and visual UI.
    - Verify compact width, landscape/windowed, large font/display scaling, light/dark contrast, 48dp touch targets, IME, gesture/three-button navigation and one-handed access. Use the UI/accessibility row of audit §22 and record exact devices and results.
  - **Likely files or packages** — `Screens.kt`, `za.route.ui` components/resources and Route Compose tests.
  - **Out of scope** — Alarm delivery or timer behavior changes outside UI accessibility.
  - **Acceptance criteria** — TalkBack identifies phases and actions and primary controls remain reachable at large fonts on small screens. Record any outstanding issue with a reproducible case.
  - **Automated verification** — `:route:lintDebug` and `:route:connectedDebugAndroidTest` for Compose semantics, announcements/actions and compact/large-font journeys.
  - **Manual verification** — Complete TalkBack and adaptive screen checks from audit §22 on an emulator and intended physical phone where supported.

### Transport backlog

- **RZ-DEDUCTIONS-005** - Persistent manual commute override state and Settings UI
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-6.1 Terra
  - **Description**: Implement a persistent, dated manual commute override in DataStore and expose it conditionally in the settings screen.
  - **Scope**:
    - Add `MANUAL_COMMUTE_OVERRIDE_DATE_KEY = stringPreferencesKey("manual_commute_override_date")` to `TransportPreferences.kt` companion object.
    - Implement `manualCommuteOverrideTodayFlow: Flow<Boolean>` that returns `true` if the stored key matches `DeductionDayKey.today()`.
    - Implement `saveManualCommuteOverrideToday(enabled: Boolean)` that saves `DeductionDayKey.today()` when `enabled` is `true`, and removes the key otherwise.
    - In `SettingsScreen.kt`, check if today is a weekend (using `DeductionDayKey.isWeekend(LocalDate.now())`) or a holiday (checking `LocalHolidays[LocalDate.now()]`).
    - If today is a weekend or holiday, show a context-aware Card and Switch under the Commute Controls section: "Enable Commute Today" (labeled "Commute Override Active" when enabled) that toggles the `saveManualCommuteOverrideToday` flow.
    - Add instrumented tests in `TransportPreferencesTest.kt` to verify that the override key is correctly saved, read, cleared, and naturally expires on a future date.

- **RZ-DEDUCTIONS-006** - Home screen commute bypass and override integration
  - **Recommended Agent**: Codex
  - **Recommended Model**: GPT-6.1 Terra
  - **Description**: Hide commute deductions on weekends/holidays unless the today-only settings override is enabled, displaying custom visual states on Home.
  - **Scope**:
    - In `MainActivity.kt` (`RouteZARHomeScreen`), collect `manualCommuteOverrideTodayFlow` as state.
    - Determine if today is a weekend or public holiday.
    - If today is a weekend or public holiday AND the manual commute override is NOT active:
      - Hide the leg deduction row and "Deduct" button in `ManualCommuteControlsCard`.
      - Show a clean, premium card state stating: "No commute scheduled today" (exactly this text, without any subtitles, holiday details, or Settings navigation/instructions).
    - If today is a weekend or public holiday AND the manual commute override IS active:
      - Display the next commute leg deduction row normally.
      - Add a small premium tag or indicator: "Commute override active" or "Weekend/Holiday commute enabled".
    - Ensure the "Undo" button continues working normally if a leg is deducted on a weekend/holiday.
    - Run instrumented Compose tests to verify Home Screen state rendering on weekdays, weekends, and holidays, both with and without the override.

## Done Tasks

See [`DONE_TASKS.md`](DONE_TASKS.md) for the compressed history of completed RouteZAR work.

## Parking Lot / Future Ideas
These are not active until promoted into Pending.

- Per-leg automatic deduction reversal only if background automatic deductions are deliberately reintroduced after the manual-first commute model.
- Broader holiday model beyond the current local 2026 static list.
- Configurable payday policy beyond day 25 with previous-Friday weekend observation.
- Richer diagnostics for WorkManager execution timing and missed background windows.
