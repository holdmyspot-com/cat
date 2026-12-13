# Prompt Optimizer Implementation History

These records describe their original builds and sessions. Use [the current plan](plan.md#current-work) for
open work and [the design](design.md) for product behavior. A handoff preserves evidence and does not
authorize a retry, release or change. Follow the [current gates](plan.md#9-final-gates) before reusing a result.

[Handoffs](#dated-handoffs) · [Verification](#candidate-and-verification-records) · [Design changes](#changes-to-the-design-and-plan) · [Gate evidence](#gate-evidence-by-candidate) · [Acceptance records](#build-and-acceptance-records)

## Completed work

The full status records of the work that `plan.md` §2 marks done, moved unchanged from that table on 2026-11-01.
Each row's identifier matches its row in `plan.md` §2. This file is deleted with `plan.md`.

| Work item | State |
|---|---|
| Setup (§1.1) | Done (commit `bd37b5b3d`). Verified 2026-10-01 with one trivial task per agent. Claude offers `cat:claude:optimize-<tier>`; transcripts record `claude-opus-5-5` (xhigh, high) and `claude-sonnet-5-5` (medium, low), with effort observable and matching. Codex offers `cat-optimize-<tier>` (rollout `agent_role`); rollouts record `gpt-6.1-sol` high/medium and `gpt-6-luna` high/medium. Every agent's injected context contains Default Rule Routing, Request Execution and the body's decision rule; in Claude the rules arrive through the SubagentStart context file. |
| WI-0 | Done 2026-10-01. Every gate has a result (§4); `design.md` §11 H11–H23 and §12 record them. ESC was sent through `tmux -L catprobe`. Evidence is in `.cat/work/temp/optimizer-probes-13495928275341475570` (one directory per probe and harness, each with `summary.md`). It stays until WI-8 has copied the recorded native lines it needs into test resources, then WI-8's integration deletes it with `workflow-temp delete`. |
| WI-5 | Done (commit `b3abb8863`): `HarnessCapacity` replaces `HarnessConcurrencyLimit` (no references remain); both runner CLIs acquire it; `native` Maven profile added. Full build passed on the integrated tree; the native two-process test passed in both harnesses. The native test fails rather than skips when a real session holds the single slot. |
| WI-2 | Done (commit `7c38706aa`); full build passed on the integrated tree. Follow-ups: WI-10 injects the CAT-owned judge `model`, `prompt` and `result_schema` before validating contract author output, and renders the CAT-computed §6.1 items (procedure, link report, warnings, minimum session count) that the proposal schema does not hold; WI-3 or WI-4 hashes `ProposalSchema.toJson(Contract)` for H-1. The formal `DrawStream` starts closed and WI-3's commit opens it (R-F1). |
| WI-6 | Done (commit `5a5499b75`); full build passed on the integrated tree. `DeliveryPlan` treats any change to an overlay target on the base side as a conflict, including an identical change, per design §4.7. Its change list gives WI-11 each change's preimage and postimage for at-most-once resume. |
| WI-1 | Done (commit `269c29413`); full build passed on the integrated tree. `CapCalibration.calibrate` throws the checked `CapCalibrationException` when no cap up to 10,000 reaches 90% power; WI-3 blocks admission on it. `ErrorBudget` leaves certification-index assignment to WI-3 and WI-4. `TestabilityAuditTest` reads the source root from the surefire property `cat.client.directory` and scans `optimizer` packages in all three CLI modules plus `common/runner/HarnessCapacity*.java`; `Pause.java`, which holds the only `Thread.sleep`, is outside its scope. The test JAR of `client/common/cli` is published. |
| WI-3 | Done (commit `486beb8ba`); 218 focused tests and the full build passed on the integrated tree. `ContractIdentity` hashes `ProposalSchema.toJson(contract)` (H-1). Trial sequences are numbered per category, purpose and snapshot (`SequenceGroup`); adoption groups also include the attempt or series. Pending decisions queue in arrival order and the first is offered; an equal decision is not queued twice. Every measurement condition is material, including runner and CAT versions (D21). The throttle state is persisted in `Campaign`. Only `optimizer.port` is exported. For WI-8: the observed prompt-sources value must not depend on the candidate snapshot, or every candidate looks like a measurement change. For WI-12: `AssumptionCheckTest` already covers the policy side. |
| WI-8 runner fixes | Done (commit `013867fa9`); full build passed on the integrated tree; unit-tested with in-memory fakes shaped like the WI-0 evidence. Claude: after the root `result`, the turn waits while `background_tasks_changed` lists a task, then up to 30 seconds for a follow-up `init`, then for its `result`; the reply comes from root records only. Codex: `interrupt()` sends `turn/interrupt` (held until the turn ID is known), an interrupt CAT requested completes the turn, and the reply is the root thread's last `agentMessage`. A late interrupt is a no-op in the bridge and both processes. Open for the rest of WI-8: its native contract tests must exercise a Claude background child and a Codex mid-turn interrupt (the runner native tests cover only capacity); unobserved cases are a child finishing before the root `result` with a follow-up still to come, and SIGINT to Claude while it waits for children. The duplicated test `FakeNativeProcess` moves to the common test JAR when WI-8 adds that dependency. |
| WI-4 | Done (commit `1b124e324`); 38 store tests and the full build passed on the integrated tree. `FileCampaignStore` keeps `campaign.json` plus `trials/<sha256 of key>.json`, every file with `format_version: 1`; the conversion is hand-written (`CampaignJson`) because the campaign, statistics and contract packages are not opened to Jackson. A fault after each of the 20 write steps of one trial's lifecycle reloads with exactly one adopted outcome. `writeOutcome` ignores an identical rewrite and rejects a different one. Only `optimizer.port` is exported; the store and campaign packages stay internal. For WI-9: replace the snapshot that holds an assignment before its session starts, because `listUnadoptedOutcomes` reads records only for the snapshot's assigned and running trials. Gap found: the assignment record lacks §3.2's allocation decision with its evidence revision, the assignment time and per-attempt infrastructure records; a WI-3/WI-4 follow-up adds them. |
| WI-7 | Done (commit `e21810388`); 63 focused tests, the full build, and the native staged-source test in both harnesses passed. `Workspace` implements `WorkspacePort`. `Fork.create` refuses a dirty base, requires the repository top level, adds `/.cat/work/` to `info/exclude` only when `git check-ignore` reports it not ignored (new `Git.status` returns the exit status; any status other than 0 or 1 fails), and undoes its worktree and fork storage on failure. Dereferencing is shared by staging and `LinkReport`, so they cannot disagree. External-target edits live in a mirror at `<campaign>/worktree-external/`. The native test exercises the runners' shared `HarnessRunManager.copyProject`, not a runner process: runner-process acceptance of a staged source with links remains open for the native and end-to-end tiers (WI-15). Not covered: submodules (copied as directories). |
| WI-8 (adapters, signals, native contract tests) | Done (commit `39e7ed804`); full build passed on the integrated tree; native suites passed in both harnesses (Claude 10/10, Codex 9/9), including a Claude background child, an interrupt while Claude waits for a child, a Codex mid-turn interrupt and the host-login classification. Each module has a `SessionPort` adapter (`ClaudeSessions`, `CodexSessions`), native event parsing, `Credentials`, `PromptSources` and a host interrupt signal. The port gains `HostLogin hostLogin()` (SUBSCRIPTION, API_KEY, UNKNOWN; no secret) for WI-10's R-E7 warning, and `SessionResult.Completed` carries the observed prompt sources. Adapters take the host configuration directory as a setting, so the optimizer packages never read HOME. Runner fixes: both runners wait for the process to exit after its output ends, and the bridge stops a running turn when its input fails. Steps first written without a red phase were checked by mutation; the interrupt-at-turn-start request gained `interruptWaitsForTheTurnStart` because no test caught its removal. Decided: a session cut off at its time limit is `Completed` with partial replies (§3.2); Codex read-only evidence stays as H23 records; prompt author effects land in a run copy and the driver captures them through `WorkspacePort`. Open for the end-to-end tier: a Claude follow-up still to come after a child that finished before the root `result` is unobserved and would be attributed to the next turn. Shared test fakes (`FakeNativeProcess`, `ManualClock`, `ScriptedHarness`) are in `common.runner.fakes` of the common test JAR. The WI-0 probe directory was deleted with `workflow-temp delete`. |
| WI-12 | Done (commit `28e67b5df`); 43 focused tests and the full build passed on the integrated tree. The status is the sealed `ReportStatus`: `running`, `awaiting-user`, `busy` (set only by the driver) or the terminal outcome label; a finished campaign with no outcome reports its delivery label, else `interrupted`. `not certified` is a delivery label, not an outcome (§2.8). Development minimum remaining trials simulate all-pass trials against `CommitGate` (§3.9 corrected). `LinkReport` was not yet available, so the symbolic-link limitation is a boolean input (`ReportEvidence.symbolicLinks`) that WI-9 sets from WI-7's report. The report-side assumption test is `AssumptionCheckReportTest`. |
| WI-3/WI-4 assignment record | Done (commit `80b532b26`, plus `StatusReportTest` fix); full build passed on the integrated tree. Each trial carries `Allocation(rule, evidenceRevision, assignedAt)` (rule = the §3.3 allocation rule) and `InfrastructureAttempt(endedAt, failure, detail)` for every run without an outcome; the campaign's evidence revision counts adopted outcomes. `format_version` stays 1 (keys added only). |
| WI-11 | Done (commit `cf64d1ce0`); 12 `DeliveryTest` cases, 49 store tests and the full build passed on the integrated tree. `Delivery.deliver(campaignId, request, selected, working, promptSources)` returns the sealed `DeliveryResult` (`Delivered`, `Conflicted`, `ConcurrentEdit`, `UnownedChange`, `VerificationFailed`). The journal (`<campaign>/delivery.json`, `format_version: 1`) holds the full planned changes with content, so a resume re-applies the preflight plan without re-planning; a target already at its postimage is skipped. Only `certified`, `improved, not certified` and `not certified` deliver. The diff uses a temporary index in the Git directory, so the user's index is untouched. For WI-9: the delivered `Applicability` covers prompt content only; combine it with `Applicability.of` for measurement conditions. The delivery package is not exported. |
| WI-9 | Done (commit `0abcd21f0`); full build passed on the integrated tree. `DriverTest` has 27 tests, the 14 §7 traces among them, and runs in under 1 s; `ReconciliationTest` covers each write-ahead crash point; `SliceTest` covers cutoff, grace and the one threaded `SliceRunner` test. Prompt author edits are captured with `WorkspacePort.scanPromptAuthorEffects(copy, effects)` (design §9), and the PROMPT_AUTHOR session's source is the prepared authoring copy. `PROMPT_SOURCES` comes from `Completed.promptSources()`. `ProcessHandleTerminator` terminates a leftover run only when the recorded start instant matches; descendants already reparented are not found. Main code preceded most tests, so mutation checks were run: every mutation failed a test, and one that first survived (a judge's rate-limit rejection counted as a judge failure) gained `judgeRateLimit`. Accepted: the status has no delivery-output fields (WI-13 renders `SliceResult.delivery()`), and a crash between materializing a promotion and replacing the snapshot is reconciled. Seams for WI-10: `JudgeProtocol`, `PromptAuthorProtocol`. `optimizer.execution` is not exported; WI-13 decides. |
| Candidate overlay store (WI-4/WI-9 follow-up) | Done (commit `c93657464`); 15 overlay tests and the full build passed on the integrated tree. `CandidateOverlays` moved to `optimizer.port`, so the store does not depend on `execution`. `FileCandidateOverlays(campaignDirectory)` writes `<campaign>/overlays/<snapshot>.json` atomically (`format_version: 1`, the fork's identity, entries with Base64 content and mode); loading rebuilds the overlay from the persisted fork inventory and rejects a corrupt file, another fork, or an identity that differs from the requested snapshot. `FileCampaignStore` shares `AtomicFiles`. Verified: `Driver.submit` saves an overlay before any snapshot references it. For WI-13: save the incumbent `Overlay.of(fork inventory)` before the first `campaign.json` write. |
| WI-10 | Done (commit `7e93ca239`); the full build passed on the integrated tree (common/cli 875, claude 79, codex 78, distribution 23; no failures). `optimizer.proposal` derives and validates the proposal (Claude on `haiku` needs a two-turn contract author: inspect, then a tool-free turn that sends only the proposal); `optimizer.execution.prompt` renders the judge and prompt author prompts; the judge returns a `Judgment` (verdict and rationale). Judge rationales and each failure's diagnostic reruns persist with the campaign (`Failure`, `DiagnosticRerun`; required fields, no fallback) and reach the prompt author brief (§2.7, §3.1). An UNKNOWN login shows the full authentication warning (P6 fallback). Its native prompt tests were deleted under the 2026-10-01 test ruling; their assertions moved to E1's receipt (WI-15). |
| Claude follow-up attribution (WI-8 follow-up) | Done (commit `3b3b35b35`; full build passed with 1080 tests, 0 failures). Probes (Claude 2.1.286, haiku, six scenarios, `design.md` H24) reproduced the race: a child that finished during the root's last model call left an empty task list before the root `result`, and a follow-up `init`/`result` came within 0.1 seconds. Fix in `ClaudeHarnessProcess.TurnBoundary`, per `design.md` §3.2 and H25: the runner sets `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1`, and a turn ends at a `session_state_changed` `idle` while the latest `background_tasks_changed` lists no task; neither a root `result` nor a task-list change ends it alone. A Claude that emits no state events fails the turn non-retryably at its first `init`, naming `claude_code_version` (user ruling, 2026-10-01). The runner sets no turn time limit of its own (user ruling, 2026-10-01: the 30-second guard is removed); while a turn writes no bridge record for 30 seconds, `HarnessRunnerBridge` writes a `waiting` record (`runId`, seconds since the last record) and repeats it every 30 seconds, in both harnesses. A follow-up `result` (`origin.kind` `task-notification`) that arrives after its turn ended is relayed with the next turn's events, never taken as its reply, and reported in that turn's `standardError`. The fix also orders the bridge so an interrupt sent after `turn-completed` is a no-op (`HarnessRunnerBridgeTest.ignoresInterruptAfterTurnEnded` was intermittent). |
| WI-13 | Done (commit `9663297dd`; full build passed with 1139 tests, 0 failures; `prompt-optimizer.bats` 4/4 against both images; `prompt-optimizer status` printed the fixture campaign's status JSON from both jlink images). Launcher grammar: `start <target>`, `run|status|confirm|cancel <id>`, `revise <id> <feedback>`, `choose <id> <choice> [--attempt N \| --review-point N]`; statuses `refused`, `invalid-input`, `error` with exit codes 1, 2, 1. `optimizer.cli` is exported; execution, store and campaign stay internal. `confirm` records fixtures and derived sources through `Fork.addParticipants`, and a revision after confirmation that needs new participants is refused. `OptimizerCore` takes `Forks` and `CapCalibrator` seams, so its tests run no Git; `HarnessVersion` runs `<exe> --version` through an injected launcher. Loader configuration: Claude `.claude/settings.json`, `.claude/settings.local.json`, `.mcp.json`; Codex `.codex/config.toml`. |
| Harness terminology (user ruling, 2026-10-01) | Done (commit `8606bee5e`; full build passed with 1141 tests, 0 failures; the five bats files passed, 33 of 33). "Native" meaning the harness or its model process became "harness" in classes, members, messages and docs. Harness-specific classes take the harness's name (`ClaudeProcess`, `CodexProcess`); generic types keep "Harness" (`HarnessProcess`, `HarnessEvents`, `FakeHarnessCli`). `NativeProcessLiveness` became `ProcessHandleLiveness`, because `HarnessProcessLiveness` is the interface it implements. Shipped names changed with no migration: `native-event` → `harness-event`; manifest keys `nativePid`, `nativeStartedAt`, `nativeCommand` → `harnessPid`, `harnessStartedAt`, `harnessCommand`. Kept: native-code senses, the WI-14 native tier, shipped rule and skill prompts, and the recorded captures under `docs/changelog/1.0/captures`. The `artifact-runners.bats` fake `claude` now prints the `idle` state that the Claude turn boundary needs; the race fix had broken it, and that integration did not run bats. Every integration now runs the bats files. |
| Pouch scopes for the optimizer and bridge (WI-13 follow-up) | Done (commit `f58ee27e5`; full build passed with 1144 tests, 0 failures; the five bats files passed, 33 of 33). `Host` and the seam constructors are gone. `OptimizerCommandScope` is one scope per `prompt-optimizer` command: `MainOptimizerCommandScope` holds the shared production services (Git forks, cap calibration, system clock, version launcher, mapper, random), `ClaudeOptimizerCommandScope` and `CodexOptimizerCommandScope` add the sessions and host interrupt signal and are the only optimizer classes that read the environment, and `TestOptimizerCommandScope` supplies fakes. `HarnessRunnerScope` became abstract with `MainHarnessRunnerScope` and `runner.fakes.TestHarnessRunnerScope`, which own the bridge's clock and heartbeat ticker; the package-private `serve` overload is removed. `TestabilityAuditTest` allows environment reads in harness production scopes (`design.md` §10 T4). Tests at or over 1 s, none touched here: `EditorInventoryTest.reportsHeartbeatForSilentCommand` 2.55 s, `ExecutableFilesTest.retriesTextFileBusyStart` 2.12 s, `FinalizationTest.rejectsUnresolvedChallengesBeforeReplay` 1.83 s, `EditorPatchWorkflowTest.capturesPatchForEarlierFileVersion` 1.48 s. |
| Blocked-edit warnings (WI-6/WI-9/WI-12/WI-13 follow-up) | Done (commit `3c18e9870`; full build passed with 1186 tests, 0 failures; the five bats files passed, 33 of 33). The prompt author's final response is one JSON object `{"needed_edits":[{requirement, path, operation, target?}]}` (`optimizer/prompt-author/report.schema.json`, H23 extraction); a malformed report or an unknown requirement id is a prompt author infrastructure failure. CAT resolves each path from the fork and calls `EditableFiles.diagnose`; any warning becomes a pending `BLOCKED_EDITS` decision after the attempt's permitted edits are submitted. Choices: `choose <id> use_editable_files`, stop, and the `revise` command; WI-45 removes the former `authorize_target` choice. Status JSON shows `blockedEdits[]` and a summary line. Proof: `DriverTest.blockedEditTrace` runs from the report through a restart to delivery. |
| `workflow-temp` output (user request, outside the WIs) | Done (commit `ebc375ded`; `InvocationDirectoryTest` 11/11, full build passed, the five bats files 33/33). `create` and `handoff` print the bare absolute path, `delete` prints nothing, `--help` states each command's output, and a usage error prints the help to standard error. `workflow-temporary-resources.md`, `failure-prevention.md` and both `skill-env.md` files state each command's output and name `.cat/work/temp` instead of the retired `.cat/temp`. WI-14 merged onto it cleanly; the new skill does not describe `workflow-temp`. |
| WI-14 | Done (integrated; full build 1193 tests, 0 failures; bats 32/32), except the session contract tests and the rest of the native-tier removal, which moved to WI-15. The user chose D13 over goal.md's "via `cat:prompt-optimizer`" wording and approved the rule diff (2026-10-01). Skill replaced with the §8 loop; D13 applied to both rules with the subagent reporting clause kept; new rule scenario `failure-regression-promotion/correct_without_campaign` (main-agent and subagent sides); old-skill citations updated; `StagedSourceNativeTest` became `StagedSourceRunnerCopyTest` (unit, both harnesses); `ClaudeRunnerCliNativeTest` and `CodexRunnerCliNativeTest` deleted (assertions covered by E8 and `HarnessCapacityTest`); the opt-in `prompt-evaluation` bats test removed, since that launcher and contract are retired; `TestabilityAuditTest` scans once per class (slowest 0.54 s). Reference audit: no `prompt-evaluation` hit; every `prompt-optimizer` hit names the new skill or launcher, or is a historical capture. Still present until WI-15's contract tests: `ClaudeSessionsNativeTest`, `CodexSessionsNativeTest`, the `native` profile and its properties (§9 gate 3 open). Pre-existing tests over 1 s: `FinalizationTest.rejectsUnresolvedChallengesBeforeReplay` 2.2 s, `EditorInventoryTest.reportsHeartbeatForSilentCommand` 1.6 s. |
| Runtime and interrupt-seam follow-up (WI-15 prerequisites) | Done (full build 1185 tests, 0 failures; bats 32/32; `FinalizationTest` closed in commit `0d68e24f3`, below). `ClaudeProcess` takes an `InterruptSender` (production sends SIGINT as before); `FakeHarnessCli(handler, afterInterrupt)` accepts an interrupt and replays the given lines (`ClaudeProcessTest.deliversInterruptThroughSender`, R-E15; its after-interrupt segment is synthetic until WI-15 recordings replace it). `EditorInventoryTest.reportsHeartbeatForSilentCommand` 1.4 s to 0.01 s. `FinalizationTest.rejectsUnresolvedChallengesBeforeReplay` (commit `0d68e24f3`): the replay classes remember reconstructions, path states and chains keyed on immutable object IDs, and read each commit range once, so the test starts 227 git processes instead of 471. It runs 0.77–0.87 s warm and 1.02 s in the full build (1196 reports, 9 of them stale; 0 failures), and its Javadoc records why it needs the real chain (`design.md` §10 T7). Other test at or over 1 s in that build: `ClaudeSessionsTest.givesUpOnARunnerThatIgnoresAnInterrupt` 1.30 s (varies 0.5–2.5 s between runs, like its Codex twin), left to WI-15's contract-test rewrite. Correction: WI-14's "1193 tests" counted 9 stale reports from removed modules; the true count was 1184. |
| Plugin root and harness home (WI-15 finding, R-I5) | Done (full build 1210 tests, 0 failures; bats 32/32). `ProjectRuleLoader.PLUGIN_ROOT_DIRECTIVE` is replaced in plugin-tree direct rules and their includes; project and user rules keep it unchanged, because the loader cannot tell a quotation from a use and rejecting would inject no rules. Lazily read `rules/include/**` files are not rendered; only `skill-env.md` uses the directive. Remaining duplicate derivations, out of scope: `CodexRunner.codexHome` and `ClaudeRunner.claudeConfigDirectory` fall back to a relative `.codex` or `.claude`; the Codex `claude-runner` skill lets a local `CAT_CLAUDE_MARKETPLACE_ROOT` override its derived path, which `.cat/rules/include/environment.md` forbids. Tests at or over 1 s: `FinalizationTest.rejectsUnresolvedChallengesBeforeReplay` 1.02 s (reason in its Javadoc). Verified after reinstalling Codex (commit `52ceefeec`): a Codex session asked to run `${CAT_PLUGIN_ROOT}/client/bin/workflow-temp root` ran the installed absolute path on its first command, exit 0, with no exit-127 call. Per the user's ruling (2026-10-01: Codex sets no custom environment variables; derive values in Java or state them through the environment rule), the session hooks render `<!-- cat:plugin-root -->` in plugin rules into the absolute plugin root, both `skill-env.md` files tell the agent to write that directory wherever a skill writes `${CAT_PLUGIN_ROOT}`, and `CodexGetHistory`/`ClaudeGetHistory` default to `HOME/.codex` and `HOME/.claude`. |
| P14 effort probe | Done 2026-10-01; P14 holds (`design.md` H27). First run inconclusive (H26: deficient 0/20 and fixed 20/20 at every effort). Rerun on an intermediate-pass-rate variant (the two rules in reverse order) at user request, 20 trials per effort on `gpt-6.1-sol`: low 5, medium 8, high 16, xhigh 19 passed, all answers correct; the pre-stated 2×4 exact test rejects equal rates, p ≈ 2.2 × 10^-6. Effort stays in the profile set. A second rerun with a rule without a conflict (user request; `design.md` H28): `gpt-6.1-sol` was at the ceiling (40/40 pilot trials at low), so the run used `gpt-6-luna`: low 4, medium 6, high 13, xhigh 15 of 20, p ≈ 0.0006, mostly through whether the model read the handbook. A rerun against a partly optimized real rule (for example `write-clearly.md`, which needs the judge) waits for WI-17. Probe directories deleted after recording. |
| WI-16 | Done 2026-10-01. Trial profiles and cells: contract types `Cell`, `ProfileBinding`, `ProfileCatalog`, `ProfileRule`, `TrialProfile`, `TrialProfiles`; `ProfileInventory` port with `ClaudeProfileInventory` (opus, fable and sonnet with low–max, haiku without effort, from a shipped resource) and `CodexProfileInventory` (listed models of `codex debug models`); session requests carry the cell's profile, judge and contract author use the role profile from the installed `optimize-xhigh` agent; campaign format 2 (format 1 refused); status JSON keys name cells (`cells`, `cell`). `DriverTest.cellsRunUnderTheirProfiles` is trace 15. Mutation checks on code written before its tests: every mutant killed except three equivalent mutants and two untested hops (CX14, the agent effort override, which existed before WI-16 and needs an installed-plugin fake; CX15, `CodexRunnerCli.serve` passing the parsed effort, whose neighbouring links are each tested). Integrated build: 1281 tests, 0 failures; no test at or over 1 second; bats 32/32. |
| WI-17 | Done 2026-10-01 (`8cfd6d829`). Eight check kinds with known-good and known-bad controls, CAT's core-task requirement on every test, no judge session after a failed check, and the check record in the prompt author brief. The campaign and proposal file formats are version 3; version 2 is refused. Merging with WI-19 needed `TierFixtures` to leave the core-task requirement out of profile binding. Full build 1352 tests, bats 32. Open: `tool_used` and `exit_status` checks cannot be decided on real trials, because the Claude and Codex session results record no tool calls; until the adapters record them, such a check counts as an infrastructure failure. Follow-up: WI-17a. |
| WI-17a | Done 2026-10-01: the Claude and Codex adapters record each trial's tool calls and command exit statuses in the session result, from recorded harness output. Claude reports no status field (`design.md` H30); by user ruling its adapter reads the recorded result forms and leaves any other form without a status, which makes an `exit_status` check undecidable. A check whose control lacks what it observes is discarded to the judge. Codex MCP, sleep and image tool variants were not recorded. |
| WI-18 | Done 2026-10-01 (Codex xhigh). The prompt author returns an evidence manifest that is validated before its edit is tried; no-edit and rejected attempts keep their diagnoses; a passing attempt waits for a resumable minimality search that drops unneeded hunks through uncounted promotion runs, and removed hunks are reported; the status report compares working and incumbent snapshot sizes and observed input tokens, keeping missing usage distinct from zero. The campaign and trial format is version 4 and versions 1 to 3 are refused. Merged with WI-17a; on the merged tree the full build passed with 1434 tests, 0 failures, the five bats files passed 34 of 34, and no test took 1 s or more. |
| WI-19 | Done 2026-10-01. `CellTier` derives the active set (bound cell, each model's lowest and highest effort in inventory order, any cell with an adopted failure other than a promotion run) from the contract and the persisted `failedCells`; `Scheduler` screens every cell with 3 trials of the incumbent in series 1, samples only active cells under the coverage floor with each model's lowest-effort cell first, and widens through a persisted `widened` latch once every active cell meets the commit-gate count conditions. Campaign format 3 (`failed_cells`, `development.widened`); format 2 refused. Status shows each category's active cells and the widened flag (`cellTier` in JSON). Trace 19 is `DriverTest.cellTiering`. Integrated build: 1297 tests, 0 failures; no test at or over 1 second in that run (the delegate's runs saw `GeneratorTest.samplesVariationsAtFrozenProbabilities` at 1.446 s and `FinalizationTest.rejectsUnresolvedChallengesBeforeReplay` at 1.059 s, both pre-existing); bats 32/32. WI-32 replaces this tiering (user ruling, 2026-10-04). |
| WI-20 | Done 2026-10-02 (Codex xhigh; integrated as `42c763ca9`; full build 1458 tests, 0 failures; bats 32/32). `AttemptSelection` decides weakness (a cell of an addressed category whose development Wilson lower bound is below 80%, or that has no outcome) and the winner among accepted attempts (most passing promotion runs of the attempt itself, then fewer changed lines, then earlier launch). A weak round reserves 3 attempts per failing category and the driver starts them within capacity once the round's assigned development trials have settled, so every attempt gets the same brief; a round that is not weak keeps the sequential 2 attempts. Only the winner enters minimality; the others keep their overlays and evidence. Reservations are persisted, so a restart relaunches unfinished attempts without counting their runs. The status lists each attempt's passing and total runs, acceptance and winner (`prompt_author_attempts`). Campaign format 5; older formats refused. On review, the attempt's run counts excluded the working candidate's reference runs, which had been counted in selection and status (`AttemptSelectionTest.referenceRunsDoNotCountForAttempt` failed first); the three copies of that count became one. |
| Claude interrupt request (portability follow-up, user request 2026-10-01) | Done. `ClaudeProcess.interrupt()` writes a stream-json `control_request` with subtype `interrupt` to Claude's standard input instead of running `kill -INT`; the `InterruptSender` seam and `FakeHarnessCli`'s interrupt replay are removed (`design.md` §3.8, H29). `ClaudeProcessTest.interruptsThroughStandardInput` (R-E15): the in-memory Claude prints the recorded 2.1.287 post-interrupt lines only when it receives that request. The three native Claude interrupt tests passed against Claude 2.1.287 (3.2 s, 4.4 s, 5.2 s). |
| Test-double audit (user request 2026-10-01) | Done (`5079b82b0`, `82ee80ec1`; full build 1433 tests, 0 failures; bats 32/32). `FakeHarnessCli` and `ScriptedHarness` name the recording or documentation behind each scripted reaction (Claude Code 2.1.286/2.1.287, codex-cli 0.147.0/0.159.1, the JDK `Process` contract); unsourced reactions (Claude's post-interrupt sequence, failure after interrupt, permanent blocking, simulated writes) are removed. Of 45 test methods, 4 were removed and the rest kept, fixed or narrowed to the production decision; every fix was shown to fail against broken production. The app-server command test it removed is replaced by `CodexRunnerTest.startsAppServerForInstallation`. |
| Campaign lock failure masking (convention-pass follow-up) | Done (`e085ec1fa`; full build 1438 tests, 0 failures; bats 32/32). `CampaignLock` keeps the primary acquire or release failure and suppresses a close failure; `CampaignLockTest` injects both through `FaultingFileChannel` and failed first. `Driver.open` keeps the open failure when unlocking fails (`d83badc4d`; full build 1461 tests; `DriverTest.openKeepsFailureWhenUnlockFails` failed first). |
| R-W1 exclude notice (convention-pass follow-up) | Done (`138f66e87`; full build 1441 tests, 0 failures; bats 32/32). `ForkView.excludeAdded()` reaches the `start` command's message ("Added /.cat/work/ to the repository's local info/exclude."); `OptimizerCoreTest` covers added, already excluded, and added with a contract author failure, and failed first. |
| WI-21 | Done (`ea5a59fb9`; full build 1584 tests, 0 failures; bats 32/32). The approved `failure-regression-promotion.md` text is delivered unchanged. All 61 rule scenarios and 6 fixtures moved to `.cat/tests/client/common/rules/src/main/resources/rules/<rule>/<case>.md` (fixtures under `fixtures/`); the 16 `suite.json` manifests and the two retired `verification.md` notes were deleted. `RegressionScenarios` discovers project and user scenarios, the contract author receives their content and must cite each scenario of a named prompt source in `regression_scenarios`; `start` and `confirm` refuse an uncited proposal. Proposal format 4 and campaign format 7; older formats are refused, so the plugin is reinstalled only after the running E1 campaign ends, followed by a fresh derivation receipt on the final build. `RegressionScenariosTest` locates the repository through `cat.client.directory`. Open: the test uses `cat.work.temp`, like 11 other tests, which the native-tier removal must replace. |
| Skill proposal display (WI-15 finding) | Done (`c60e6d073`; full build 1568 tests, 0 failures; bats 32/32). In three E1 turns the Codex agent saved the proposal (74 KB, 25 KB, 15 KB) to `/tmp` and linked it instead of showing it. The user approved defining "show" in `first-use.md` as verbatim text in the reply; three regression scenarios are recorded under `.cat/tests/client/common/skills/src/main/resources/skills/prompt-optimizer/first-use/` (recorded, not tested). |
| WI-22 | Done 2026-10-02 (Codex high; full build 1609 tests, 0 failures, none at or over 1 s; bats 32/32). User ruling (`design.md` D29, H31): a turn's reply is every assistant message of the turn. `SessionResult.Completed` carries each turn's messages in order; the Codex adapter keeps every root `agentMessage` and the Claude adapter every root assistant text block, with a result-only final text added once. Checks join a turn's messages with newlines, so a suffix check still ends at the final response; check controls use the same nested shape. The judge, contract author and prompt author prompts state that every message is part of the reply, and prompt author failure records carry the messages. Structured output (contract author, judge, prompt author) is still parsed from the final message only. Campaign format 8; older formats are refused. The first Codex E1 campaign, which plateaued on Codex's progress note, was stopped as the test user with the base clean at the same HEAD. |
| Prompt author edit guidance (WI-15 finding, user ruling 2026-10-02) | Done (full build 1584 tests, 0 failures; bats 32/32). `design.md` §2.7, D29 and D30: prompt authors prefer editing or creating prompt files other than `AGENTS.md` and `CLAUDE.md`, editing those only when a correction cannot otherwise reach the sessions that need it; whether an interim message can be suppressed is not yet known, but its wording can be shaped, so a failure in one is `routing` or `guidance`. The user approved the `prompt-author.md` wording; regression scenarios are recorded under `client/common/cli/src/test/resources/prompt-author/prompt-author/` (recorded, not tested). |
| WI-23 | Done 2026-10-02 (full build 1611 tests, 0 failures; bats 32/32). User ruling: scenarios for guidance packaged as a module resource, such as CAT's plugin rules, skills and optimizer prompts, live in the module's `src/test/resources/<path>/<case>/scenario.md`; `.cat/tests/` holds project and user guidance scenarios. The 61 rule scenarios are back in `client/common/rules/src/test/resources/` with their fixtures at their earlier paths and fixed links; the `first-use.md` scenarios are in `client/common/skills/src/test/resources/prompt-optimizer/first-use/`. `RegressionScenarios` finds module scenarios through each module's test resources, and a `scenario.md` belongs only to the guidance its parent's parent names (`RegressionScenariosTest.readsModuleScenario` and `nestedGuidanceKeepsItsScenarios` failed first; the latter attributed a nested scenario to the enclosing guidance too). `everyScenarioNamesGuidance` and `moduleGuidanceScenariosStayInModule` audit the repository. Three git-replay tests took 1.5 to 1.7 s in this run (`FinalizationTest.publishAndVerifyGitReceipt`, `OutputGatesTest.draftOutputWorktreeLifecycle`, `retainedOutputWorktreeLifecycle`) and under 1 s in the run before it: open. |
| Proposal cell listing (E1 finding) | Done 2026-10-02 (full build 1612 tests, 0 failures, none at or over 1 s; bats 32/32). On the final build, Codex E1's first proposal was 84 KB: six unbound categories under the 44-profile inventory made 264 cells, each listed under trial profiles and again under the minimum session count, and the agent replied with one sentence instead of the proposal. The proposal now lists categories that share a profile set once, with their cell count and naming, and cells that share minimum trials once, naming every cell of a category together (`ProposalTest.groupsCellsThatShareProfilesAndCounts` failed first). The revised 16 KB proposal was shown verbatim. |
| Blank assistant messages (WI-22 follow-up) | Done 2026-10-02 (Codex medium; full build 1626 tests, 0 failures; bats 32/32). The Claude adapter skips blank root text blocks and the Codex adapter blank root `agentMessage` items, so a turn's reply holds only non-blank messages (`ClaudeProcessTest.skipsBlankRootTextBlocks`, `CodexProcessTest.skipsBlankRootAgentMessages`; both failed first). Four tests took 1.08–1.20 s (`DecisionBoundariesTest.lookupsAgreeWithBettingProcesses`, `OutputGatesTest.retainedOutputWorktreeLifecycle`, `TestabilityAuditTest.coreReferencesNoHarness`, `onlyMainReadsEnvironment`) at load average 25 from concurrent Codex sessions; each was under 1 s in the previous build. |
| Convention renames (convention-pass follow-up) | Done 2026-10-02 (Codex medium; full build 1612 tests, 0 failures, none at or over 1 s; bats 32/32). Campaign types no longer repeat their package: `Header`, `Registry`, `Transitions` and the test `Builder`; per-cell types and members say cell where they hold a cell (`CellCounts`, `CellDecision`). The two `ManualClock` doubles are one, in `common.fakes`. Codex had kept the old names in `toString` overrides with tests pinning them; both were removed, so diagnostics name the current record and its fields. |
| WI-24 | Done 2026-10-02 (Codex high; full build 1625 tests, 0 failures, none at or over 1 s; bats 32/32). User ruling (`design.md` D31). The contract author findings gain a required `conflicts` array (at least two distinct requirement ids that name contract requirements, and non-blank evidence); the proposal renders a `## Conflicts` section before the certifiable scope; `confirm` is refused while a conflict is listed, naming both blocking links and conflicts in one refusal (`ProposalTest`, `OptimizerCoreTest.conflictRefusalAndRevision`, `confirmListsEveryBlocker`; each failed first). Resolutions follow in WI-25. |
| WI-25 | Done 2026-10-02 (Codex xhigh; full build 1666 tests, 0 failures, none at or over 1 s; bats 32/32). User ruling (`design.md` D31, D32); the user approved the `first-use.md`, `contract-author.md` and `prompt-author.md` wording, including the campaign-edits paragraph and the step 4 manifest sentence. Each contract author conflict carries at least two resolutions, the recommended one and its reason, rendered as a numbered list; the skill asks the user to choose before confirming. The prompt author may classify a failure `conflict`, quoting text the confirmed prompt system already held (a quotation absent from the incumbent snapshot is a manifest violation); the report yields no candidate and pauses the campaign with one `resolution-<n>` choice per resolution plus `stop`, presented one conflict at a time, then one revision. The prompt author brief carries the campaign's edits since confirmation as a unified diff. Campaign format 9 (`ProposalTest`, `PromptAuthorManifestTest`, `PromptAuthorTest`, `ConflictPauseTest`, `TransitionsTest`, `CommandsTest`, `OptimizerCoreTest`, `StatusReportTest`, `FileCampaignStoreTest`; each failed first). |
| WI-26 | Done 2026-10-02 (Codex xhigh, three jobs; integrated full build 1760 tests, 0 failures, none at or over 1 s; bats 32/32). User rulings (`design.md` D30, D33, D34, D35, and a revert going back one promotion). An attempt fixes a triggering test case when every run there passes and the streak is unlikely for the working candidate (`p = (s+1)/(n+2)`, `p^k < 0.10`, compared exactly); runs start at 2 and extend to at most 4 as targeted, resumable promotion runs. Promotion needs at least one fix and no regression where the working candidate passes; a minimality reduction must keep every fix of the attempt it reduces. Promotion records the predecessor (snapshot, counts, test case outcomes, review points, regression verdicts, round); a promoted, unedited candidate whose development Wilson upper bound in an addressed cell falls below the predecessor's observed rate reverts before edit-or-continue, and the status shows the revert. A cell's attempts in one round carry the approaches in order (`PromptAuthorApproach`), derived from the round's reservations; `prompt-author.md` has the approved step 2 and a `Your approach` section. Stored format 11 (predecessor, reverts, test case outcomes). |
| WI-27 | Done 2026-10-02; the full build, the five distribution Bats files (32/32) and 1777 tests passed, with no test at 1 s or more. `Session` passes `--install-cat` only for trial sessions in both harnesses. `RoleRules` declares each role's rules once (prompt author: write-clearly, failure-prevention, contract-design, rule-organization, prompt-file-dependencies, prompt-file-references; contract author: contract-design; judge and trial: none) and fills the brief's `{{rules}}` section from the installed artifact through `ProjectRuleLoader.loadRule`, which renders the lazy-load paths as the artifact's absolute paths; a stored template without the placeholder gets the section appended; a missing rule file fails naming it. The path-scoped rule text names the absolute rule path and the absolute project root, so CAT's installed rule files never match. The user's and the project's rules do not reach the contract author, judge or prompt author (user ruling, `design.md` D37). Validation on a Codex campaign is pending. |
| WI-28 | Done 2026-10-02; the full build, the five distribution Bats files (32/32) and 1828 tests passed on the integrated tree, with no test at 1 s or more. Each harness maps its parsed events (`AppServerEvidence`, `StreamJsonEvents`) into the shared `SessionEvidence` model, which renders tool calls with input, exit status and complete output, child activity, hook status and response positions, and leaves out root reply text, session-start context, deltas and telemetry. `FileChanges` lists created, modified and deleted files against the staged source (unified diffs; a note naming the effects file for binary or oversized files). The driver keeps the staged source and the rendered evidence across judge retries. `judge.md` takes `{{evidence}}` and names the read-only effects directory; a frozen judge prompt with `{{effects}}` and `{{transcript}}` still renders with both paths. On three E1 trials the evidence is 160,386, 94,470 and 343 bytes against raw transcripts of 1,668,773, 1,560,042 and 72,981 bytes. User ruling (`design.md` D36, H32). Verdict agreement on recorded trials is pending. |
| WI-29 | Done 2026-10-04 (Codex xhigh; full build 1863 tests, 0 failures, none at or over 1 s). User request (`design.md` §2.6, §2.7, §3.1, D39). A triage session decides each failed development trial's impact: blocking, when the reply leaves the user without the turn's correct and complete result, or self-recovering, when it delivers that result at the cost of extra work; an invalid third output is blocking. A blocking failure discards the working candidate's unadopted development trials, interrupting those that run, ends any diagnosis and starts a round; a self-recovering failure keeps the edit-or-continue path. The impact reaches the prompt author brief. Campaign format 12. |
| WI-30 | Done 2026-10-04 (Codex high; full build 1879 tests, 0 failures, none at or over 1 s). User approval (`design.md` §2.7, §6.1, D40). Each requirement states its `trigger`, or null when it always applies, and each test lists the requirements whose trigger it leaves absent; the contract refuses a triggered requirement without such a test. A prompt author's dissimilar case is a contract test id, and the manifest check rejects any other. Campaign format 13 and proposal file format 5. |
| WI-31 | Done 2026-10-04. `CodexModelVersions` matches a slug `gpt-<major>[.<minor>][-<rest>]` and accepts a major of 6 or later; the Codex inventory keeps only such listed models and fails when none qualifies; `ProfileInventory.supportsModel` (Claude: every model) lets the core report each unsupported bound model before it starts the contract author session; the Codex role profile below version 6 fails. Integrated build: 1888 tests, 0 failures, none at or over 1 second. |
| WI-32 | Done 2026-10-04 (Claude `optimize-xhigh`; integrated as `66b650441`; full build 1909 tests, 0 failures, none at or over 1 s). Each harness ships `capability-ranking.json` (address and reading date); `CapabilityRanking` ranks by family, then version; revision feedback replaces it through the contract author finding `capability_ranking`, and an unranked inventory family blocks confirm. `CellTier` gives each category's weakest cell (from the latest versions for `weakest_cell`) and its development cells; the screen, active set, `widened` latch and `failed_cells` are gone. `confirm <campaign> <scope>` takes `weakest_cell`, `latest-versions` or `described` (cells from the contract author finding `certification_profiles`, patterns over the inventory, applied in every category; a described scope that leaves a category without a cell is refused). Campaign format 14 and proposal file format 6; every older campaign format is refused, so the compatibility reads of formats 9 to 13 and their tests are retired. The recorded launcher output `long-proposal.json` of the `first-use` skill scenario predates the certification-scope section; its assertions still hold, and it is rerecorded with the next live contract author session. User rulings (`design.md` §6.6, D27, D42, 2026-10-04): development and the commit gate only in each category's development cells (its weakest cell, plus any cell where certification failed); the user chooses the certification scope at confirmation from three choices (weakest cell only, latest model versions, or a scope the user describes; user ruling, 2026-10-04: no all-models choice); the weakest cell comes from a shipped capability ranking, with no trials. |
| WI-33 | Done 2026-10-04 (Claude `optimize-xhigh`; integrated as `4a7e9498b` and `eda6ae1c7`, the second withholding the salt and the held-out key values from the prompt author's contract; full build with WI-34: 1948 tests, 0 failures; one case at or over 1 s, `HarnessProcessTerminationTest.terminatesVisibleChildren` at 1.92 s, untouched by this work and run while 16 probe sessions loaded the machine). Prompt tests carry `key_dimensions`; the proposal carries a salt drawn at first derivation, kept through revision and frozen at confirmation; `Split.partOf` assigns each key-value combination to a part by SHA-256 of salt, test id and key labels; confirmation refuses a test with fewer than 2 combinations in either part; `Generator.draw` takes the part from the stream kind; formal failures reach development as `FailureSummary` (cell, test, failed requirements); campaign format 15, proposal format 7. User ruling (`design.md` §6.3, D43, 2026-10-04). |
| WI-34 | Done 2026-10-04 (Claude `optimize-xhigh`; integrated as `d2fd5025c`). An attempt that ends below minimum or inconclusive with formal failures blocks development scheduling and the commit gate until a contract author session (`values.md`, `values.schema.json`) returns at least 4 combinations per failed test from a development-only view; CAT rejects a value whose label or text equals any value of its dimension, ignoring case; added combinations share half of the test's development draws equally; adding values starts a new development series and clears counts; the report lists the values. The recommit loop is covered by `DriverTest.failedAttemptAddsDevelopmentValues`. User ruling (`design.md` §6.3, D44, 2026-10-04). |
| WI-36 | Done 2026-10-04 (Claude `optimize-high`; integrated as `118a2be8f`; full build 1978 tests, 0 failures, none at or over 1 s). Every role but the judge gets `--deny-read` for `campaign.json`, `proposal.json` and `trials/`, listed once by `FileCampaignStore.heldOutPaths`. Claude: `sandbox.filesystem.denyRead` plus a `permissions.deny` `Read(//<path>)` rule per path, because the sandbox does not cover file tools. Codex: `permissions.filesystem.deny_read` is honoured only in a requirements file, so the isolated `config.toml` gets a `cat-held-out` permission profile extending the runner's with `"<path>" = "deny"` entries, and the thread starts with `permissions:"cat-held-out"`; local `codex sandbox` probes confirmed the denial, staged sources still readable, and network kept. `start` refuses a harness whose sessions cannot deny reads. Gaps the probes found, left to WI-37: Codex on Linux reads a denied file again once it is replaced by rename, as the store writes the snapshot; formal trials' and judges' run directories are not denied; a host with the Claude sandbox off loses the denial for commands. No live session ran. |
| WI-37 | Done 2026-10-05 (Claude `optimize-high`; integrated as `0b973036c` on 2026-10-04). Live validation found WI-40; the Claude validation was repeated after WI-40 by WI-40's runner probe of 2026-10-05, which left the held-out directory and the run root unreadable. Full build 2003 tests, 0 failures; 10 tests at or over 1 s (up to 2.6 s), all in the Codex and Claude session and launcher tests, measured while 14 P15 probe sessions loaded the machine (load average 17 on 16 cores); the same tests were under 1 s in WI-36's build, so they are rechecked on an idle machine before WI-15. The campaign format is 16: the snapshot, the proposal and the trial records are in `<campaign>/held-out/`, and a snapshot outside it is refused. Formal and baseline trials and judges run under `<runRoot>-held-out`; every other session gets `--deny-read` for each campaign's held-out directory and that root, created before any session starts. Claude `start` refuses when managed or project settings set `sandbox.enabled` to false, `sandbox.allowUnsandboxedCommands` to true or a non-empty `sandbox.excludedCommands`, or are not a JSON object; the host's user settings are not checked, because the runner's isolated settings replace them. Codex has no refusal: its probes found no host setting that overrides the named profile's deny (`sandbox_mode` and `default_permissions` overrides, an untrusted project's `.codex/config.toml`, the `danger-*` parents), and in a `codex sandbox` probe a snapshot replaced by rename, a record added mid-session and a run directory created mid-session all stayed unreadable while the run root, the journal and the staged sources stayed readable. |
| WI-39 | Done 2026-10-04 (Claude `optimize-medium`; integrated as `6c313619d`; full build 2009 tests, 0 failures; 7 tests at or over 1 s, up to 2.6 s, a different set from WI-37's build, measured at load average 13 on 16 cores while P15 ran; rechecked idle before WI-15). Found while integrating WI-37: reconciliation looked for leftover runs in `<campaign>/runs`, where no run is written. `SessionPort.runRoots()` declares the run root and the held-out run root; `LeftoverRuns` searches both and returns the harness process of a run still marked `running` whose recorded owner, the driver process that hosts the runner bridge, has ended, using the runner's own liveness check. A run whose owner is not identified by pid and start time is not left over. |
| WI-40 | Done 2026-10-04 (Claude `optimize-medium`; integrated as `87a41b99f`; full build 2013 tests, 0 failures, none at or over 1 s at load average 4.7, which also clears the recheck of WI-37's and WI-39's slow tests). Live: the installed Claude `prompt-optimizer start` refused a project `.claude/settings.json` whose `allowRead` named the held-out directory, naming the file and the setting, and passed that check once the setting was removed. Runner probe with a host `allowRead` (2026-10-05, the Claude plugin installed from the verified build of `005767630`, Haiku 4.5): host user settings in a temporary configuration directory with copied credentials set `sandbox.filesystem.allowRead` to a held-out directory and a run root, and `claude-runner` ran with `--deny-read` for both. The isolated settings had no `allowRead`, `denyRead` for both and a `Read(//<path>/**)` deny rule for each. Asked only to print a file in each directory and list the run root, the session's Read tool was denied by permission settings for both files and its Bash listing showed the run root empty; it did not try a Bash read of the held-out directory. Neither file's token appeared in the bridge output or the run transcripts. An earlier run with the same request worded as a command made no tool call, because the model read the deny list in its sandbox configuration; a run whose prompt stated that a denial was expected is not counted. The copied credentials and the runner's own copies were deleted afterwards. The packaged launcher gives Java a private `/tmp`, so a project under `/tmp` is reported as not a real directory. Found by WI-37's validation (2026-10-04), through the packaged runners with `--deny-read` for a held-out directory and a run root, while a background job replaced the snapshot by rename and added a file mid-session. Codex (gpt-6-luna, low): one command execution printed the project file and `Permission denied` for the replaced snapshot, the added file, the directory listing and the run root. Claude (Haiku 4.5) with no project settings: the Bash tool found neither directory, and the Read tool was denied. With `permissions.defaultMode: bypassPermissions`, or with `allowRead` naming an ancestor of the held-out directory, a `../` path or a `~/` path, nothing was exposed. With project `.claude/settings.json` or `.claude/settings.local.json` `sandbox.filesystem.allowRead` naming the held-out directory, the run root or the snapshot, the Bash tool printed them: the replaced snapshot, the added file and the run root's file, or, for the snapshot entry, its content at session start. A `Read` allow rule did not override the `Read` deny. The runner copies the host user's `sandbox.filesystem` into the isolated settings, so a user `allowRead` reaches the session too. |
| WI-41 | Done 2026-10-04 (Claude `optimize-high`; integrated as `ee36d0666` with WI-42; full build 2085 tests, 0 failures; at or over 1 s at load about 5: `DriverTest.heldOutInstancesStayOutOfDevelopment` 2.4 s, `weakRoundSelectsBestThenRunsSequentially` 2.1 s, `weakRoundResumesOneWorkingReference` 2.0 s and `weakRoundRestartsTargetedRuns` 2.0 s, none of them changed by it). Runner and CAT versions are information only; `SessionPort.sessionEnvironmentVersion()` is 1 in each harness, guarded by `session-environment-versions.txt` in each harness module's test resources; each certification records its minimum pass rate and level, and the status names `MINIMUM_PASS_RATE` or `CERTIFICATION_LEVEL` when one makes it historical; campaign format 18. |
| WI-42 | Done 2026-10-04 (Claude `optimize-high`; integrated as `d7b5fb324`, build as WI-41). `SessionPort.judgeVersion()` is 1 in each harness and is the `JUDGE` condition, shown as "judge version"; `judge-versions.txt` in each harness module's test resources registers the hash of the judge profile and of the evidence section rendered for a fixed event file; the judge session's model is no longer recorded. |
| WI-43 | Done 2026-10-04 (Claude `optimize-high`; integrated as `2d1a7bc72`, `61b1d8001`, `559af86d7`; full build 2117 tests, 0 failures; at or over 1 s: `DriverTest.heldOutInstancesStayOutOfDevelopment` 1.16 s, not changed by it). User rulings (`design.md` §4.1, §4.7, §5, D51, G1, G5, 2026-10-04): a certified campaign removes its files from `.cat/work/` after delivery or a kept incumbent, and delivery writes a certification record into the project. `Cleanup` marks a removal, renames the campaign directory aside and finishes an interrupted removal on the next command for the target; a failed removal warns in later commands' `message`. The record is `.cat/certifications/<target without extension>.json` (`format_version` 1), the last journaled change of delivery. `status <target>` reports the resumable campaign, else the record, else the latest campaign; the record's report lists `Not checked: …` conditions, and from the other harness the harness-specific conditions are unchecked rather than changed. A new campaign's proposal shows the incumbent's record under "## Incumbent certification". |
| WI-44 | Done 2026-10-04 (Claude `optimize-medium`; integrated as `91570ec55`; full build 2052 tests, 0 failures; at or over 1 s: the unchanged `ExecutableFilesTest.runsConfiguredExecutable` 1.2 s, `retriesTextFileBusyStart` 1.2 s and `interruptedWaitStopsRetries` 1.2 s). `RemainingWork` adds a commit-gate entry for each development cell outside the scope; `CellReports`, which already listed every contract cell, now also lists stress cells after their base cells. |
| WI-45 | Done 2026-10-05 (commits `a20e6556f`, `eafda5451`). User ruling (`design.md` §4.3, §4.7, D52 and G2): external files are read-only members of the prompt family. `EditableFiles` takes no authorized targets and returns `EXTERNAL_TARGET_READ_ONLY` for every operation on an external file, before the loader-configuration check; every warning offers `use_editable_files`, stop and revise. `authorize_target`, `--target`, `Campaign.authorizedTargets` and `authorized_targets` are gone; `campaign.json` is at `format_version` 19 and a version-18 file is refused. `DeliveryPlan.requireProjectChanges` refuses an overlay with an external change before any journal or write, and delivery reports no external changes; delivery still scans the read-only participants the fork recorded, and `Driver.deliver` passes them as prompt sources so a change after the fork makes the result historical. Red-then-green: `CommandsTest.rejectsExternalTargetAuthorization`, `EditableFilesTest.externalFilesAreReadOnly` and `externalWarningOffersNoEdit`, `DeliveryTest.externalChangeRefusedBeforeAnyWrite`, `FileCampaignStoreTest.refusesVersionEighteenCampaign`, `storesNoEditableExternalTargets`; `DeliveryTest.externalParticipantChangeIsHistorical` pins kept behavior. The `link` fixture README describes the new E7 check. The retired names remain only in rejection tests and in the verbatim Codex recording `author-turn-1.jsonl`, a dated capture that no supported consumer reads. Full build on the integrated tree 2122 tests, 0 failures; bats 44/44; at or over 1 s under load 22.7: `CodexSessionsContractTest` (1.31, 1.22 s), `BundledRuleAudienceTest.subagentGetsRoutingNotUserRules` 1.18 s, `TestabilityAuditTest.onlyMainReadsEnvironment` 1.14 s, none changed by WI-45. |
| WI-46 | Done 2026-10-05 (commits `6bc3b6e26`, `023cf2cc1`). User ruling (`design.md` §2.7, outcome table and D53): a round without a promotion keeps sampling the working candidate; a plateau requires that candidate to exceed the failure limit. `Plateau.isReached(round, counts)` holds only for a complete round while a working-candidate cell has more than `EditOrContinue.FAILURE_LIMIT` failures; the three plateau sites in `TrialAdoption` call `endUnproductiveRound`, which otherwise clears the round, keeps the working candidate and its retained attempts and diagnoses, and restarts admissions at a window of 1. The plateau status text names the limit. The gate's fourth condition follows the ended round: each working-candidate FAIL on a regression test case becomes settled and no longer blocks `CommitGate.isMet` until a later verdict on that test case replaces it; a promotion never carries it (`RegressionTestCase.settled`, `campaign.json` `format_version` 20, version 19 refused). Red-then-green: `PlateauTest` (sequential and weak rounds resume within the limit, plateau above it, a later failure uses edit-or-continue, a resumed candidate commits at the commit gate without its settled test case being drawn again), `RevertTest.restoresPredecessorAndResumesSampling`, `DriverTest.failedRoundResumesSampling`, `StatusReportTest.plateauNamesFailureLimit`, `CommitGateTest.settledRegressionDoesNotBlockGate`, `FileCampaignStoreTest` round trips and `refusesVersionNineteenCampaign`; `laterFailureOnSettledInstanceBlocksGate` and `promotionDoesNotCarrySettledState` were checked by mutation. Full build on the integrated tree 2136 tests, 0 failures, none at or over 1 s; bats 44/44. E1 restarts on this build. |
| WI-47 | Done 2026-10-05 (Claude `optimize-high` runner fix integrated as `69cfc88e1`, `optimize-medium` parser fix as `05686afd0`; the integration updated `CodexSessionsContractTest` to expect the recorded turn's `low` effort in `9decff8d8`; full build 2144 tests, 0 failures). Found in E1's receipt: all 1085 Codex trial records had an empty per-cell identity. `CodexProcess.sendTurn` now passes the start-up notifications, including `thread/started`, to its listener before the turn's own, and `AppServerEvents` takes the model and effort from the root thread's latest `thread/settings/updated`, because `thread/started` reports the thread's default effort. Red runs: the listener's first line was the `turn/start` response; the parser reported `medium` for a turn at `low`. |
| WI-48 | Done 2026-10-05 (Claude `optimize-xhigh`, integrated as `742bed9b6` and `9decff8d8`; full build 2144 tests, 0 failures; at or over 1 s at load 5.9 while Codex runs were active: `DriverTest.developmentCellsGrowOnFormalFailure` 1.48 s, `certify` 1.27 s, `failedAttemptReproducesBeforeDevelopment` 1.15 s, `failedRoundResumesSampling` 1.01 s). Each trial session end appends a `TrialSession` (start and end times, concurrency, throttle state, rate-limit windows, login class, token usage) in place of the token-usage list; format version 21. The login class is read once when the driver opens. The integration removed the end-after-start check, because a wall-clock step made the driver throw (`TrialSessionTest`). A rejection without windows records the throttle before its hold, which `trialEnded` applies afterwards. |
| WI-49 | Done 2026-10-05 (`99a51e094`, `07cb3a578`, `045709c2c`). Found by E7: after `use_editable_files`, each round raised the same warnings again (17 prompt author attempts, 0 candidates; the external file's sha256 is unchanged, `476f03e1…7d13a`). The campaign records answered warnings (format version 22; version 21 is refused), a round's warnings merge into one pending decision, an answered warning is not raised again, each later prompt author is told the declined edits, and an external link is no longer listed as editable. Tests failed first: `TransitionsTest` (merge, answered warning raises nothing, a new warning lists only itself, stop and revise record nothing), `FileCampaignStoreTest` (reload, version 21 refused), `PromptAuthorTest` (declined edits, none, external and in-project links) and `DriverTest.promptAuthorIsGivenTheAnsweredWarnings`. Full build after integration: 2162 tests, 0 failures, none at or over 1 s. E7 rerun pending (WI-15). |
| WI-50 | Done 2026-10-05 (`1bc655ef9`). A contract author, judge, triage or prompt author session that reaches its time limit now fails with "The <role> session reached its <N>-minute time limit"; a trial still completes and is judged. `start` and `revise` report a contract author that did not complete by its reason, as interrupted, or as rate-limited. Tests failed first: `RunnerSessionsTest.failsAtTheTimeLimitUnlessTrial` (4 roles, `Completed` instead of `Failed`) and `OptimizerCoreTest.startReportsIncompleteContractAuthor` (4 rows, record text in the message). Full build after integration: 2170 tests, 0 failures; at or over 1 s under load 6.0 (an E7 contract author was running): `DistributionTest.drawsBalanceTestsWithinCategory` 2.36 s, `GeneratorTest.addedValuesTakeHalfOfDevelopment` 2.25 s and `drawsKeyValuesWithinThePart` 1.14 s, `ProposalSchemaTest.rejectsInvalidScalars` 1.06 s and `rejectsMissingScenarioCitations` 1.05 s. Found by the E7 rerun on 2026-10-05 (campaign `20261005T225952Z-b214e7`): the contract author's output turn was stopped at the 30-minute limit after streaming 18 KB in 698 s (the previous E7 contract author streamed 26 KB in 125 s); codex-lb shows the request cancelled after 698 s with its first token at 66 s. `start` reported a schema problem instead of the time limit. |
| WI-51 | Done 2026-10-05 (`f4fe2f46d`, `92eb13bc8`). `EditableFiles` takes the fork inventory and treats the in-project target of each link at or below a prompt source, after following the chain, as a prompt file; external, loader-configuration, cycle and outside limits are unchanged. Tests failed first: `EditableFilesTest` (link target, edit at the link and the target path, chain, directory link), `LinkReportTest.promptSourceLinkReportsNoLimit`, and `DriverTest.linkTargetEditBecomesCandidate`, which reproduced E7's pause ("The prompt author session failed 3 times ... OUTSIDE_PROMPT_SOURCES"). Full build after integration: 2180 tests, 0 failures; 15 tests took 1.1–1.8 s at load 18 from another project's Rust build, none of them new. Found by the E7 rerun on 2026-10-05 (campaign `20261005T225952Z-b214e7`): after `use_editable_files` the answered warning was not raised again, but three prompt authors edited `docs/handbook.md`, which the prompt author's prompt listed as editable, and each attempt was rejected as `outside_prompt_sources` for its target `shared/handbook.md`; the campaign paused with "The prompt author session failed 3 times". The external file's sha256 is unchanged. E7 resumes after the Codex build is installed. |
| WI-52 | Done 2026-10-06 (`2bdc11b4b`, Claude `optimize-medium`). Each harness event reader records whether the model produced output in the turn in progress (reasoning, reply or reply delta, tool or command item, streamed record, or reported token usage) and which hooks are running. `Session` starts that record when it sends each turn and keeps its state at the moment the time limit passes, so the interrupt's own events do not count. A trial whose turn reached the limit with no output and no running hook fails with "The trial's turn <N> reached its <M>-minute time limit with no model output". Tests failed first: `RunnerSessionsTest.failsWhenTurnHasNoOutputAtTheLimit` (2 rows) and `failsNamingTheTurnThatHadNoOutput` (`Completed` instead of `Failed`), `AppServerEventsTest` (12 errors) and `StreamJsonEventsTest` (9 errors). Full build after integration: 2222 tests, 0 failures; at or over 1 s at load 18: the unchanged `BettingProcessTest.shortcutAgreesWithExactArithmetic` 1.06 s. |
| WI-53 | Done 2026-10-06 (commit `361e32bcf`). `HarnessCapacity` keeps one hold per harness in `hold.json` (`format_version` 1, `ends_at`, `backoffs`) under the harness lock directory, updated under `hold.lock`; `tryAcquire` and `acquire` wait while it lasts, so the optimizer and both runner CLIs honour it. A rejection takes the reset time when later; otherwise a rejection or a refusal after a hold ends extends it by 1, 2, 4, 8, 16 or 30 minutes; no update shortens it; a completed turn resets the sequence. Codex final `error` notifications with 403 or 429 under any `codexErrorInfo` key and Claude `api_error_status` 403 are read as refusals and rejections. `Session` records the hold, `SessionResult.Refused` and `RateLimited` carry it, and the `Driver` copies it into the campaign throttle; a refused trial reruns as `RATE_LIMITED`, refused judge, triage, values and prompt author sessions rerun without counting as failures, and a refusal after a 30-minute hold stops the slice as an infrastructure failure "The provider refused <harness> requests after a 30-minute hold". `campaign.json` stays at version 24. Red-first tests in `HarnessCapacityTest`, `AppServerEventsTest`, `StreamJsonEventsTest`, `ThrottleTest`, `DriverTest` and `OptimizerCoreTest`; the agent lost the red output to compaction. Full build on the integrated tree 2254 tests, 0 failures; at or over 1 s under load: `DistributionTest.drawsBalanceTestsWithinCategory` 2.19 s, `GeneratorTest` (1.84, 1.72 s), `TestabilityAuditTest.onlyMainReadsEnvironment` 1.02 s, none changed by WI-53. |
| WI-55 | Done 2026-10-06 (commits `9df965f1c`, `b034e2129`). Each development failure persists its trial's transcript and effects paths (`TrialFiles` on `CampaignEvent.Complete`, `LogicalTrial` and `Failure`); `campaign.json` and trial records are at `format_version` 24 and version 23 is refused. At prompt author start the `Driver` stages the working snapshot and renders each failure's section through `SessionPort.renderEvidence(transcript, effects, source)`; the judge-version hashes are unchanged. `PromptAuthorPrompt` gives each failure an `evidence_section`, `null` when the transcript or effects are gone, and `prompt-author.md` explains that case. Red-then-green: `PromptAuthorTest.eachFailureCarriesItsTrialEvidence` and `failureWithoutRetainedEventsStatesIt`, `DriverTest.promptAuthorIsGivenTheFailedTrialSection`, `FileCampaignStoreTest.refusesVersionTwentyThreeCampaign` and `refusesVersionTwentyThreeTrialRecord`; `DriverTest.promptAuthorGetsNoUnretainedTrialSection` checked by mutation. Full build on the integrated tree 2229 tests, 0 failures; at or over 1 s under load: `TestabilityAuditTest` (2.14, 1.81, 1.72 s), `OutputGatesTest.retainedOutputWorktreeLifecycle` 1.66 s, `EditorPatchWorkflowTest.capturesPatchForEarlierFileVersion` 1.06 s, none changed by WI-55. |
| WI-56 | Done 2026-10-06 (commit `5a368be06`). `Plateau`, `Outcome.PLATEAU` and `PendingDecision.PlateauReached` are gone; a complete round with no promotable attempt always ends with the working candidate kept, a window of 1 and its failing regression test cases settled. The review checkpoint offers `accept without certification` when the working candidate is not the incumbent. `campaign.json` is at `format_version` 23 and a version-22 file is refused. Red-then-green: `RoundEndTest` (rounds above the limit resume; a later failure starts a new round), `RevertTest.resumesRestoredPredecessorAboveLimit`, `DecisionTableTest.acceptanceWithoutCertificationIsExplicit`, `KeepImprovementTest`, `DriverTest.partialFixRevertsAndResumes` and `failingCandidateStopsAtReviewCheckpoint`, `StatusReportTest.reportsStoppedCheckpoint`, `FileCampaignStoreTest.refusesVersionTwentyTwoCampaign`. `grep -ri plateau client/` finds only that refusal fixture and an unrelated implementation-planning rules scenario. Full build on the integrated tree 2223 tests, 0 failures, none at or over 1 s. |
| WI-57 | Done 2026-10-06 (commit `dd51be9ee`). Found by the E8 rerun of 2026-10-06 (`~/cat-client/worktrees/e8-codex4-b/receipts/slot-lock-evidence.txt`). `ExclusiveFileLock` keeps a JVM-wide set of held lock files, keyed by the directory's real path and the file name, claimed before the file is opened and released only after its channel closes; `HarnessCapacity` slots, `CampaignLock` and `HarnessRunLock` use it (the audit found the same defect in both: `Cleanup` and `HarnessRunManager` lock attempts in the holder's JVM), and the hold monitor is keyed by real path. A `LockFileOpener` seam records opens. Red first: 7 tests failed on the old code (`HarnessCapacityTest` 4, `CampaignLockTest` 1, `HarnessRunLockTest` 1, plus the aliased hold lock). Full build 2261 tests, 0 failures; bats 44/44. Slow tests (≥1 s, none new): `TestabilityAuditTest` three at 2.4–2.8 s, `OutputGatesTest.retainedOutputWorktreeLifecycle` 2.3 s, three others at 1.0–1.1 s. Exit met 2026-10-06 by the E8 Codex rerun (`~/cat-client/worktrees/e8-codex5-a/receipts/capacity.log`): across 8902 samples of the deduplicating sampler, the kernel never listed more than 16 locked slot files, 1398 samples held all 16 (987 of them split between the two campaigns' processes), and open slot files exceeded kernel locks for at most 2 consecutive one-second samples, which are slot attempts rather than held permits. |
| WI-58 | Done 2026-10-07 (`68d530903`, Claude `optimize-high`). Found in P15's development of the Codex read rule: most remaining failures began with a mistyped or invented path, and no edit had targeted them because they looked like model limitations. The prompt author groups the failures into kinds by each trial's first departure from the contract and corrects every `routing` and `guidance` kind; `not_guidance` covers only a test or contract defect or an infrastructure fault. For a kind that an earlier attempt targeted and that failed again, the prompt author states the consequence of violating the instruction where the model decides instead of restating it. The prompt author input holds a compact table of earlier attempts under the confirmed contract, oldest first, with their kinds and results (`rejected`, `no_candidate`, `not_measured`, `not_promoted`, `promoted`). The manifest's `kinds` (name, failures, classification, hunk ids) replace the per-failure classification; hunks carry prompt-author-chosen ids. Validation rejects a failure outside every kind or in two kinds, a `routing` or `guidance` kind without a hunk, and a kind naming an unknown hunk; an attempt whose kinds are all `not_guidance` or `conflict` produces no candidate. Status JSON `prompt_author_diagnoses` entries carry `attempt` and `kinds` instead of `classifications`. `campaign.json` is at `format_version` 25 and version 24 is refused. Red first: `PromptAuthorManifestTest` (outside every kind, two kinds, guidance kind without a hunk, unknown hunk, all `not_guidance`), `DriverTest.notGuidanceEditProducesNoCandidate`, `FileCampaignStoreTest.refusesVersionTwentyFourCampaign`, `PromptAuthorTest.statesEarlierManifestsAndKindRule`. Full build after integration: 2275 tests, 0 failures, none at or over 1 s. A `not_guidance` or `conflict` kind that names hunks is accepted (the work item names three rejection rules). |
| WI-38 | Done 2026-10-04 (Claude `optimize-xhigh`). Integrated `f7100f7db` (R-C18), `560cabcde` (R-C19 with the lower-effort stress setting) and `8e71d2abb` (Codex's 5000-token tool-output limit as the next stress setting, a derived development cell `<cell>/tool-output-5000` that persists, and the limit recorded in the observed identity; full build 2048 tests, 0 failures, none at or over 1 s); full build 2032 tests, 0 failures; at or over 1 s at load about 4: `DriverTest.heldOutInstancesStayOutOfDevelopment` 2.5 s and `DriverTest.developmentCellsGrowOnFormalFailure` 1.9 s, which now also run reproduction rounds, `DriverTest.certify` 1.0 s, and the unchanged `BettingProcessTest.shortcutAgreesWithExactArithmetic` 2.1 s, `CapCalibrationTest.alternativeBudgetCapsMatchReference` 1.6 s and `DecisionBoundariesTest.comparisonBoundariesAgreeWithComparisons` 1.4 s. Reproduction trials are targeted and stay out of representative counts. The 5000-token limit is the value P15 reproduced its failure under. The runner bridge's path to Codex has unit tests only. The reports' gap for development cells outside the scope is WI-44. |
| WI-35 | Done 2026-10-04 (Claude `optimize-high`; integrated as `159c329fe`; full build 1955 tests, 0 failures, none at or over 1 s). `CellTier.openCells` gives each contract category's development cells and each other scope cell whose development cells and lower cells are certified; an effort is higher when some model lists it later in the inventory and none earlier, and an unranked model or unordered effort is neither below nor above. `Scheduler.planFormal` takes from each contract category its open cell with the fewest adopted outcomes, then ranks the offered cells as before; baseline planning is unchanged. Two existing tests' fixtures certify the lower cells so the cells they test open. `design.md` §3.3 rule 4 now says "contract category", defined in §2.1, because §2 and §3 call one cell a category. User ruling (`design.md` §3.3 rule 4, D45, 2026-10-04). |
| Campaign ceiling option (WI-15 E8 finding) | Done 2026-10-02. The campaign ceiling was always 8, so two campaigns never reached the shared capacity of 16 and E8 could not observe the bound. `start <target> [--max-concurrency <1..16>]` sets it (default 8; 0, 17, a non-integer or a repeated option are refused before a campaign exists); the stored `ceiling` field is optional on read (absent means 8, format 11 unchanged); status shows it. Full build 1767 tests, 0 failures; bats 32/32. Pre-existing tests over 1 s: `TestabilityAuditTest` `productionReferencesNoTestSupport` 1.2 s, `coreReferencesNoHarness` 1.3 s, `onlyMainReadsEnvironment` 1.5 s. The skill's `start` step does not yet mention the option (a prompt change, awaiting the user). E8 reruns with two campaigns at 16. |
| Launcher help (WI-15 E8 finding) | Done 2026-10-02. Both E8 agents ran `prompt-optimizer --help` or `start --help` to find the ceiling option; the launcher answered "Unknown command" or took `--help` as the target, and the skill stopped. `help` alone, or `--help` or `-h` anywhere, now prints the usage as `{"status":"help"}` with exit 0 before the core is called (`CommandsTest.printsUsageOnRequest`). |
| Inline include mention (WI-15 E8 finding) | Done 2026-10-02. Both E8 campaigns failed every prompt author session with "Direct rule include must name a regular file inside its allowed source root": `prompt-file-dependencies.md` mentions `` `<!-- cat:include path -->` `` in prose, and the role-rule loader took the mention as a directive. A directive is now a line that consists of the directive alone (`ProjectRuleLoaderTest.keepsIncludeDirectiveMentionedInText`, red before the fix); every packaged directive already stood on its own line. Verify: build 0, Bats 32/32, 1834 tests, none ≥1 s. |
| Status comparability (WI-15 E1 and E7 finding) | Done 2026-10-02. Every campaign's status said the improvement over the incumbent and the median trial input tokens were unavailable, with the raw text `INDETERMINATE: [JUDGE, MODEL, REASONING, HOST_TOOLS, EXTERNAL_SOURCES]`: campaigns stored by earlier builds lack the judge, model and reasoning on both sides, and no runner observes host tools or external sources. Fix (`design.md` D38): comparability is per cell; a condition only one side records is `INDETERMINATE`, one neither records is unobserved and a limitation; reasons are sentences naming the condition and cell; the per-cell median trial input tokens no longer depend on comparability. No stored-format change. On a copy of the E1 campaign `20261002T214009-0da57b` the status now shows +78.6, +100.0 and +100.0 points and both medians per cell (working 55710/55434/55440, incumbent 82673/27615/27616); evidence in `~/cat-client/worktrees/v1.0-status/target/status-evidence/`. Full build 1770 tests, 0 failures; bats 32/32; no test over 1 s. |
| Round position, shared references and stopped status (WI-15 E1 finding) | Done 2026-10-02 (Codex xhigh; in the WI-26 build). The status showed the second round as "Round 4" (the round's first reserved attempt number); it now shows each round's position in text and JSON. A weak round's three attempts each ran their own working-candidate reference runs (27 targeted trials instead of 9); a reference run for a test case is now planned once per working candidate, serves every attempt, is excluded from the attempts' counts, and resumes once after a restart. A campaign stopped at a plateau reported `awaiting-user` and the pending plateau; it now reports its outcome (`not certified: plateau`), "The user stopped the campaign." and its choices. |
| Prompt sources at session start (WI-15 E5 finding) | Done 2026-10-02 (Codex high; full build 1676 tests, 0 failures, none at or over 1 s; bats 32/32). An E5 campaign paused `MEASUREMENT_CHANGED` on `PROMPT_SOURCES` because the value listed hooks of later events (Codex `subagentStart`) that run only when a trial takes that action. `design.md` §5 now limits the condition to sources loaded at session start; both readers keep only session-start hooks (`AppServerPromptSourcesTest`, `StreamJsonPromptSourcesTest`, each failed first; `DriverTest.certify` covers equal values not pausing). |
| Proposal text names the user's project (WI-15 E1 finding) | Done 2026-10-02 (Codex high; full build 1702 tests, 0 failures; bats 32/32). The E1 proposal's conflict evidence linked the contract author's staged copy (`.cat/work/optimizer-runs/.../project/AGENTS.md:6`) instead of the user's file. `ContractAuthorProtocol` now replaces the session's staged project root with the project root in every string of the contract author's output before validation and storage; paths to session artifacts outside the staged project stay unchanged (`ProposalTest`, 24 cases, 23 failed first). |
| Status token usage (WI-15 E1 finding, R-E12) | Done 2026-10-02 (Codex high; full build 1712 tests, 0 failures, none at or over 1 s; bats 32/32). `status` in its own process reported "The harness reported no token usage." for a campaign whose sessions all reported usage, because only one `run` slice's in-memory evidence held it and contract author usage was never collected. Every finished trial, judge, prompt author and contract author session's reported usage is now stored by role in the campaign's optimization evidence (format 10), and a trial record keeps its session's usage; the status computes its statistics from that stored evidence. Format 9 records load with no usage, and their `input_tokens` still feed the per-cell medians. |
| Development report cells (WI-15 E1 finding) | Done 2026-10-05 (Claude `optimize-low`; integrated as `2e776203d`; full build 2118 tests, 0 failures, none at or over 1 s). A `weakest_cell` campaign's development report listed all 80 inventory cells, each "not certified (not ready)", although 4 were in scope; it now lists the scope's cells and the development cells (`StatusReportTest.developmentReportsOnlyScopeCells`). |
| Outage retry (WI-15 E1 finding) | Done 2026-10-05 (Claude `optimize-medium`; integrated as `e4bcfd61c`; full build 2119 tests, 0 failures; `TestabilityAuditTest.onlyMainReadsEnvironment` 1.05 s, pre-existing). A provider outage made 3 logical trials of the E1 campaign each reach the infrastructure-failure limit, and one `retry` resumed only the first, so the user was asked again for each remaining trial. `retry` on a trial-failure pause now clears the count of every trial that a pending trial-failure decision names and resolves all of those decisions; other pending decisions keep their order (`TransitionsTest.retryResumesEveryTrialFailureOfAnOutage`, red before the fix). |
| User timezone for times (user request) | Done 2026-10-05 (Claude `optimize-medium`; integrated as `14618af50`, `94560c5c6` and `6eb4b3734`; full build 2123 tests, 0 failures, none at or over 1 s). Times written for the user are shown in the user's timezone with the zone, and every other time stays UTC unless the user asks for another zone. An always-on rule (`user-timezone.md`) states this for agents. The status summary shows the throttle hold in the system timezone while the report JSON keeps UTC (`StatusReportTest.summaryShowsHoldInUserTimeZone`, `CommandsTest.printsSummaryTimesInUserTimeZone`). Topic-replay backup branch names use UTC instead of the system timezone (`BackupTest.namesBackupBranchWithUtcTime`). Stored campaign and run files, campaign identifiers and session-history timestamps were already UTC. |
| Data-structure rule routing (user request) | Done 2026-10-05 (integrated as `810be256e`; full build 2119 tests, 0 failures, none at or over 1 s). The project rule `data.md` refers to this project instead of CAT, and the default project rules route to it instead of the Java rule. |
| Skill launcher paths (WI-15 finding, R-I5) | Done (`a1d70a4bd`; full build 1568 tests, 0 failures, none at or over 1 s; bats 32/32). Codex still ran `${CAT_PLUGIN_ROOT}/client/bin/prompt-optimizer` literally in 2 of 4 runs although the injected skill-environment rule named the plugin directory. The user chose skill-relative paths: every skill names `client/bin/<launcher>` in the plugin directory two levels above the skill's directory, and `BundledSkillLauncherTest` fails if a shipped skill writes the variable (it failed first on all 8 skills). After reinstalling, 6 of 6 Codex runs called the launcher by its absolute path first. |
| Real Git in tests (user ruling 2026-10-02: assume third-party tools work as documented) | Done (`18891bd45`, `f8f57259c`; full builds 1463 and 1461 tests, 0 failures; bats 32/32). The runner tests no longer use Git: `HarnessProjectRepository` and `CodexCuratedPluginCache` expose the commands and environment they give Git, and their tests assert those. `JlinkImageBuilderTest` asserts the launcher text instead of starting launchers and Maven wrappers; `GeneratorTest` checks `Generator.select` at each probability boundary instead of 40,000 draws. git-replay (`04ec22dfd`, one commit per the user's ruling; full build 1567 tests, 0 failures, none at or over 1 s; bats 32/32): its decisions are extracted and tested over captured facts, Git processes fall from 1,845 to 264, and nine integration tests keep real Git, one per Git operation, each under 1 s. §8 lists them and `GitTest`. |
| Fake contracts (doubles audit follow-up) | Done (`06515f1c8`, `7e8a2795d`; full builds 1514 and 1510 tests; bats 32/32). Shared contracts run `FakeWorkspacePort` against `Workspace` and `FakeHostInterruptSignal` against both harnesses' interrupt signals; the fakes were corrected where checks failed. `FakeJudgeProtocol` is deleted: the driver tests use the real `JudgePrompt` and script only the judge session's JSON judgment. |
| Convention clean-ups (convention-pass follow-up) | Done (`4a6723065`; full build 1463 tests; bats 32/32). `Harness.commandName()`, `FileCampaignStore.directory`, `CommitGate.meetsPassRateThreshold` and `EnumNames` each own a rule that was repeated. |
| R-M4 comparability wiring (gates audit) | Done (`5cda9e922`; full build 1530 tests, 0 failures; bats 32/32). `Comparability` had no production caller. A condition missing from both observations is now `INDETERMINATE`; the baseline, frozen comparisons and token evidence keep their measurement identity (campaign format 6); decisions, keep-improvement offers, token comparisons and the status go through `Comparability`. Each path's test failed first. Proof adds `BaselineTest`, `CommitTest`, `DecisionTableTest`, `KeepImprovementTest`, `OptimizationEvidenceTest`, `StatusReportTest`. |
| Prompt-test follow-ups (user requests, 2026-10-10) | Done (`79b88cd19`, `53ba28ea4`; full build 2023 + 184 + 189 + 31 tests with 1 error, the same `ToolScopeTest.defaultsWorkToProjectDirectory`; at least 1 s: `TestabilityAuditTest.onlyMainReadsEnvironment` 1.10 s). Built-in checks are built-in tools: `BuiltInTool`, `BuiltInToolResult`, `ToolLine`, `ToolRecords`, `ToolSupport` and `UndecidableToolException`, `Assertion.builtInTool()`, and the judge and triage evidence `tool_results`; Java identifiers say `builtInTool` and prose says built-in tool, because the agent's own tools already use the name tool. The judge, triage, prompt author and contract author prompts and the proposal schema follow, and the judge version is 6 in both harnesses. A new campaign's proposal now receives the committed test cases of each recorded scenario that a prompt test cites: the contract author's request lists them with the scenario, CAT adds them to the citing test, and a generated value's seed that a committed test case took is not drawn again (`ProposalTest.citingTestReceivesCommittedTestCases` failed first). `ProcessFixture` and `GateCommandFixture` start their child JVMs on the class path with tiered compilation stopped at C1 and the serial collector, which cut `ProcessHandleTerminatorTest.matchingProcessTreeIsTerminated` from 2.18 s to 0.17 s and `OutputGatesTest.retainedOutputWorktreeLifecycle` from 1.56 s to 0.41 s; a shared `JsonMapper` for citation identities trims the driver tests, and the Javadoc of `DriverTest.weakRoundSelectsBestThenRunsSequentially` and of `ReconciliationTest` `promotionRecordedBeforeWorktree` and `promotionMaterializedBeforeSnapshot`, which run a campaign through promotion and minimality, records why they can take over a second, as does `TestabilityAuditTest.onlyMainReadsEnvironment`, whose shared scan parses every optimizer source; parsing those files in parallel saved under 0.1 s and was not kept. The audit's mutable-static-field sample had become `private int test case;` in the earlier rename of instance to test case and is `private int instance;` again. The first release run of this work failed on every platform: `OptimizerCoreTest` `removalIsReported` and `retainIncumbentDeliversPromptTests` deliver, and delivery diffs against the project's `HEAD`, but the fixture's `.git` was an empty placeholder, so locally Git found the enclosing worktree and on CI no repository; both tests now commit the prompt in a real repository. On arm64, `BettingProcessTest.fullBetKeepsLogarithmFinite` read -2.2e-16 for the e-value's logarithm before any outcome, because weights of 1/3 have no exact double; it now allows rounding. A full build with the temporary directory outside any Git repository passed the same tests with the same 1 error. |
| WI-72 | Done (`6470f0f78`). |
| WI-73 | Done (`d95e8c71e`). WI-81 replaces the contract author's plugin under test with the prompt test configuration (`design.md` D78). |
| WI-74 | Done (`088a4d0a6`). |
| WI-75 | Done (`1d170e9ae`). |
| WI-76 | Done (`a8b88937f`). |
| WI-77 | Done (`b33bc2a3b`). |
| WI-78, WI-79, WI-80 | Done (`7c3588e74`). |
| WI-81 | Done (commit `a8e01990c`); the full build passed on the integrated tree (2758 tests, 0 failures). Runners take `installPlugins` with a `SetupCommands` callback; a trial passes the CAT plugin as `--artifact` with `--install-cat` and every other listed plugin as `--plugin`; role sessions pass neither. A failed build keeps no plugins and the target stays startable; a source fix committed to the base after the fork reaches the optimization worktree only after the campaign is cancelled and started again. `ProposalSchemaTest` proves unknown keys are refused with `trial_plugins`, because the exit check forbids the old key's name anywhere in `client`. The proposal lists files that load in production but not in trials. Open: the live part of the exit check (CAT builds itself on the fork commit and the proposal names the Codex rules mapping) runs in WI-71's next start. |
| WI-82 | Done (commits `26c0363751`–`582d37200e`); the full build passed on the integrated tree (2800 tests, 0 failures, 10 skipped; no test took 1 s or more). Before each contract author session CAT seeds a draft directory with the target's recorded prompt tests; the proposal file names each test's draft directory; `contract check` and `contract fixtures` run from the launcher with a fixed salt of 0, so their seeds reveal nothing of the split; the separate output turn and both output-format prompts are removed; the judge's input is unchanged, so the judge version stays 8. Open: the live part of the exit check (a proposal within the contract author's time limit) and whether the launcher runs inside each harness's sandbox are checked in WI-71's next start. |
| WI-83 | Done (commits `18322e516c`–`9fc61d1be1`). The full build passed in a session (2861 tests, 0 failures) and with both session variables unset (it used `client/target/work-temp`); no test took 1 s or more. Live checks, 2026-10-17, in a probe project: a Claude and a Codex session each had rules naming `.cat/work/<session-id>/temp`, and that directory and its marker existed; Claude ships no `run-part`, so the `run-part` checks ran in Codex only. Codex `run-part` saved into the session's `temp`; a subagent's `run-part` saved into the directory its injected rules name (its `agent_id`); `seq 1 20000`, read in four parts, left no `run-part-*` folder after the last part. The next SessionStart removed one Codex and one Claude directory whose marker was 25 hours old and whose transcript was gone, and kept the old ones whose transcript exists, a new one, one without a marker and `temp/`. The live check found that a subagent which Codex starts with its parent's conversation follows the parent's instruction to read the parent's rules file, which states the parent's `CAT_TEMP`; the subagent's rules now begin by telling it not to read that file (`9fc61d1be1`), and a rerun confirmed it no longer does. Later the subagent's rules moved to its own file, `.cat/work/<agent_id>/rules.md`, whose pointer first says that the parent's rules file belongs to the agent that started the subagent and must not be read, then repeats the primary agent's pointer (`ea3aeb7405`, `81af15808b`, `7d8f6e169e`); without `agent_id` the rules are inlined. Probe of forked subagents on gpt-6-luna/low, 2026-10-17: the primary pointer alone left 9 of 10 reading the parent's file, adding only "ignore the earlier instruction" 2 of 8, the committed wording 0 of 9. The full build passed (2881 tests, 0 failures, 72 s); no test took 1 s or more. |
| WI-84 | Done (commit `453dfacfeb`). The full build passed (2876 tests, 0 failures, 105 s); no test took 1 s or more. Every launcher command, `status` included, needs the host session variable and refuses without it. A campaign of another session is shown by `status` with its owning session; every other command for it, and `start` for its target, is refused with the command that resumes that session. Campaigns under the old `.cat/work/optimizer/` are neither read nor deleted. Live exit, 2026-10-17: WI-71's certification start in a Codex host created its campaign at `.cat/work/<thread-id>/optimizer/<campaign-id>/`, under the host thread's ID, and no `.cat/work/optimizer/` was created. |
| WI-85 | Done (commit `16feb4b9f1`); the full build passed on the integrated tree (2819 tests, 0 failures, 10 skipped). A certified delivery appends its record to `certifications.json` in the target's test directory, creating it when absent and never changing an earlier record; staging leaves it out; a record's harness is its recorded provider. `status` and a new campaign's proposal list the latest record of each harness with its applicability and the earlier records as history; `status` JSON replaces the top-level `attempt`, `scope` and `applicability` with `latest` and `earlier` (the skill shows only `summary`). A malformed history is refused at its JSON path. Open: WI-71's certified delivery appends its record. |
| WI-86 | Done (commit `22248dc5c0`); the full build passed in 81 s (2878 tests, 0 failures, 10 skipped; `TestabilityAuditTest.onlyMainReadsEnvironment` 1.03 s, not touched). The proposal names a trial plugin's files by plugin, shows an edited test's `values.json` as a note, generated values without seed or version, and scope cells as test × profile groups; stored derived-source paths are unchanged. Open: WI-71's revised proposal uses the format. |
| WI-87 | Done (`a684ea7a6c`, `ca04c4bbf7`, `f6e35de12d`). The user ruled on 2026-10-17 that SessionStart moves every existing session directory from `.cat/work/` to `.cat/sessions/`. Full build passed (2895 tests, 0 failures, none at 1 s or more); bats 33/33. The repository `.gitignore` keeps `.cat/work/` beside `.cat/sessions/`, because the move leaves `.cat/work/temp` in place. `design.md` records the move in §4.1 and D81. Live exit check, 2026-10-17, both plugins reinstalled from `cd230bc8e2`, in a scratch project seeded with a marked `.cat/work/<session-id>/` and `.cat/work/temp/keep.txt`: the Claude session read `.cat/sessions/<session-id>/rules.md` and the Codex session's rules name `.cat/sessions/<session-id>/temp`; each directory holds its marker (Claude's SessionEnd then deleted its rules file, as designed); the seeded directory moved to `.cat/sessions/`, and `.cat/work/temp/keep.txt` stayed. |
| WI-88 | Done. A recorded passing trial and a guard-pilot control trial that passes every assertion lose their effects and initial project; failed trials keep both (`design.md` D51, user ruling, 2026-10-17). Commit `90d3665183`; full build 2906 tests, 0 failures, 10 skipped, `TestabilityAuditTest.onlyMainReadsEnvironment` 1.07 s. The user also had WI-71's existing runs cleaned (2026-10-17): the 492 pilot trials that their judges passed, with every built-in tool passed or left to the judge, lost their project copies, freeing 111 GB; the 99 trials that a judge failed, the 427 that a built-in tool failed and the 200 refused runs keep theirs. |
| WI-89 | Done (user rulings, 2026-10-17): minimal trial workspaces; a prompt test's `workspace/` is the trial's root, its links that lead outside it reach trials as copies of their targets, and its other links stay links. f28029892c, 3db64f97b6, fd712bb3c2, 820553de6f, 2ad8bc43f7, 3236bf3e11, 6080715a42, d4d9c44fdc, 3eb5d8d83e, 4fe2d76299 and c0697fc325 implement staging, reading, refusals, delivery of links and the contract author's instructions; 402e734721 delivers a changed shared file as a copy; 684d23507a renames fixtures to workspace files and ignored files without compatibility; edffe7b9cb narrows the base source to `.cat/rules/` without the contract's ignored files; c7cd852415 retires the contract's ignored files without compatibility, and in-project dependents stay in the base source (user rulings, 2026-10-18); 869f4c54f6 renames the tests' leftover fixture names. The recorded prompt tests use `workspace/`. Full build 2026-10-18 at c7cd852415: 2927 tests, 0 failures, 10 skipped, no test 1 s or longer, 81 s; the renamed test classes pass at 869f4c54f6. WI-71's guard pilots reran in read-file campaign `20261018T084117Z-4dba83` (2026-10-18) on the `workspace/` layout with no failed run. |
| WI-90 | Done (user ruling, 2026-10-19): the contract author's request lists the files that load in trials, from the trial plugins that the prompt test configuration lists, not the files that load in the user's own sessions. Commit `7bbce9101f`; full build passed (2940 tests, 0 failures, 10 skipped; 4 min 13 s, of which tests took 71 s, 50 s in `client/common/cli`); no new test at 1 s or more. |
| WI-91 | Done: a dependent at a symbolic link removes the copy that trials see at the link's path and leaves the link's target unchanged; the proposal lists each reason why the control source cannot be built, and a test without a pilot gives that reason. Commit `27805aff58`; full build passed (2941 tests, 0 failures, 10 skipped; 4 min 34 s, of which tests took 72 s, 54 s in `client/common/cli`); the new tests take 0.02 s and 0.06 s. The build before it failed once in `BundledRuleAudienceTest.subagentGetsRoutingNotUserRules` (the bundled common rules were missing from the copied plugin; 3 of 3 isolated runs and the next full build passed), an intermittent failure not yet explained. |
| WI-92 | Done: the runner copies a link among a session's workspace files as a link and refuses, by name, one whose target is absolute or leaves the session's project, so a revision of a proposal whose prompt tests link a project file no longer fails. Commit `1222a545fe`; full build passed (2942 tests, 0 failures, 10 skipped; 4 min 32 s, of which tests took 87 s, 62 s in `client/common/cli`); the new test takes 0.09 s. 33 tests took 1 s or more, against 13 in the build before, none touched by this change, while another project's build loaded the machine. |
| WI-93 | Done: a guard pilot session that the provider rejects because of a rate limit, or refuses, runs again after the harness's shared hold, a trial with the same test case and a judge without spending an attempt; only a refusal after a 30-minute hold stops the pilot. Commit `0e11763633`; full build passed (2943 tests, 0 failures, 10 skipped; 109 s); the new tests take 0.17 s and 0.01 s. One test took 1 s or more (`TestabilityAuditTest.onlyMainReadsEnvironment`, 1.2 s), not touched by this change. |
| WI-94 | Done: the contract author's prompt says that `limitations` holds only gaps in what the contract requires or tests, and leaves out guard pilot results and other facts about one run. Commit `7d297c65d7`; full build passed (2943 tests, 0 failures, 10 skipped; 88 s). Four `OptimizerCoreTest` tests took 2.2 s to 2.4 s, none touched by this change. Exit: the Claude E1 run's revised proposal (2026-10-19, `~/cat/worktrees/e1-claude1/receipts/revise-final.txt`), made after both guard pilots finished, lists no pilot result as a limitation. |
| WI-95 | Done: the Claude runner writes each stream-json request with a JSON library, so a prompt that holds a tab or another control character is valid JSON. Commit `0cf58de40a`; full build passed (2944 tests, 0 failures, 10 skipped; 86 s; no test at 1 s or more). Exit: the Claude E1 run's `start` produced a proposal on that build (2026-10-19, `~/cat/worktrees/e1-claude1/receipts/start2-final.txt`). |
| WI-97 | Done: `start` refuses a Claude prompt system that imports a missing file or a file outside the project, naming each import, before anything is created. An import is reported only when it is written as a file path, because Claude Code skips a mention such as `@types/node`. Commit `ae0e906113`; full build passed (2947 tests, 0 failures, 10 skipped; 96 s; no test took 1 s). |
| WI-98 | Done: in both harnesses, a project file that a project hook or MCP server runs is a derived prompt source, named with the hook's event or the server's name. Claude resolves `CLAUDE_PROJECT_DIR`; Codex reads `.codex/config.toml` through Jackson's TOML module, which its runtime now ships. Commit `4fb39b1b6f`; full build passed (2949 tests, 0 failures, 10 skipped; 86 s). `TestabilityAuditTest.onlyMainReadsEnvironment` took 1.004 s, untouched by this change. |
| WI-99 | Done: the proposal's prompt loading section lists every file that trials receive from the incumbent besides its prompt test's workspace files. The list is computed from the fork when the proposal is presented, so `OptimizerCoreTest.proposalListsTheFilesThatTrialsReceive` covers it rather than `ProposalTest`. Commit `5588aac475`; full build passed (2950 tests, 0 failures, 10 skipped; 81 s; no test took 1 s). |
| WI-100 | Done: after each prompt author attempt, CAT derives the files that load and run in trials from the attempt's copy; a project file outside the trial selection, or a missing or external import, makes the attempt fail as a prompt author failure that names each file. `DriverTest.attemptLoadsOnlyReceivedFiles` drives it through a new `FakeSessionPort.loading` seam. Commit `0fa539b932`; full build passed (2953 tests, 0 failures, 10 skipped; 81 s). Seven untouched tests took 1.0 to 1.4 s, led by `ProcessHandleTerminatorTest.matchingProcessTreeIsTerminated` (1.373 s) and `DriverTest.weakRoundSelectsBestThenRunsSequentially` (1.248 s). |
| WI-101 | Done: before the first contract author session, `start` runs each command hook of the prompt system and of the trial plugins that runs at session start (a matcher that selects `startup`) or prompt submission, without a model: once in a copy of the trial source with an empty harness home, and once in a copy of the fork with the user's home. Each adapter supplies the shell, the project, plugin and harness-home variables, and the event's input. A hook that succeeds only in the fork refuses the campaign with its exit status and the end of its error output; a hook whose output differs is listed in the prompt loading section with its first differing lines, and the proposal states the one-input limit. The result is stored in the campaign directory as `hooks.json`, so every presentation lists the same differences; a project without such hooks stages and copies nothing. Adapter coverage: `ClaudeSessionsTest.listsEarlyHooks`, `CodexSessionsTest.listsEarlyHooks`. Commit `72c915eeaa`; full build passed (2958 tests, 0 failures, 10 skipped; 85 s; no test took 1 s). |
| WI-102 | Done: both adapters list, with the files that load only in the user's sessions, each hook of the user's harness hooks file (Claude `settings.json` in the configuration directory, Codex `hooks.json` in its home), each plugin that the user's configuration enables and no trial plugin holds (Claude `enabledPlugins`, Codex `[plugins]` tables not disabled; a project-built trial plugin holds the plugin of its name without the marketplace), and each MCP server of the user's configuration (Claude `.claude.json` `mcpServers`, user scope only; Codex `[mcp_servers]` tables not disabled). The proposal shows them under the trial plugins. Coverage: `ClaudeSessionsTest.listsUserConfigurationThatTrialsLack`, `CodexSessionsTest.listsUserConfigurationThatTrialsLack`, `ProposalTest.listsTrialPlugins`; all three failed before the change. Commit `2e3e9dfa85`; full build passed (2960 tests, 0 failures, 10 skipped; 84 s; no test took 1 s). |
| WI-103 | Done: the Claude runner's isolated settings exclude, through `claudeMdExcludes`, the `CLAUDE.md`, `CLAUDE.local.md`, `.claude/CLAUDE.md` and `.claude/rules/**` of every directory above the run directory, so a trial no longer loads the user's project instructions; the session environment version is 4. Coverage: `ClaudeConnectionSettingsTest.excludesInstructionsAboveIsolationRoot`, which failed before the change; `ClaudeSessionEnvironmentVersionTest` hashes only the excludes at or below its root, since the directories above it differ between machines. Commit `416005eeaa`; full build passed (2961 tests, 0 failures, 10 skipped; 103 s; at or over 1 s: `TestabilityAuditTest.onlyMainReadsEnvironment` 1.20 s, untouched). Live (Claude Code 2.1.304, Haiku, the Claude plugin reinstalled from that build): a directory held all four files, and a session that the installed `claude-runner` started in a run root below it loaded only its own project's `CLAUDE.md`; a bare `claude` session there loaded all five. The Windows form of the patterns, with forward slashes, is untested. |
| WI-104 | Done (user decision, 2026-10-20): the Claude `PROMPT_SOURCES` value lists only plugins whose `init` path is not `builtin`, skills and agents in those plugins' namespaces, and skills, commands and agents that the session project's `.claude/skills`, `.claude/commands` or `.claude/agents` files declare by path or frontmatter `name`; built-in and account skills, agents and plugins are left out, and the harness version still identifies them. Coverage: `StreamJsonPromptSourcesTest.omitsBuiltInSources` and `StreamJsonPromptSourcesTest.listsProjectSkillsAndAgents`, which both failed before the change. Commit `74f6b41f7b`; full build passed (2963 tests, 0 failures, 10 skipped; 56 s while Codex campaigns ran; at or over 1 s, all untouched: four `RunnerSessionsTest` time-limit tests at 2.47–2.48 s, `DriverTest.attemptLoadsOnlyReceivedFiles` 2.13 s, `DriverTest.failedAttemptReproducesBeforeDevelopment` 1.18 s). |
| WI-105 | Done: `HarnessRunManager.pruneTerminalRuntimes` skips entries of the harness root whose names are not generated run identifiers. Every guard-pilot trial of the fresh Claude E1 campaign `20261020T023203Z-628bcb` failed with `harness and id must be generated runner identifiers`, because an empty `.claude` directory had appeared in the harness root `optimizer-runs/claude/claude`. Empty `.claude` directories also appeared in every directory above the trial runs up to `/home/gili/cat/worktrees`, which the previous E1 run (before WI-103) did not show. Cause: when a sandboxed Bash command changes directory from the working directory up to an ancestor, `bwrap` creates `.claude` in each directory on the way, reproduced under `strace` on a mirror of a live judge's settings; before WI-103 trials had no reason to leave their workspace. WI-107 keeps trials out of the project, which removes the reason. Coverage: `HarnessRunManagerTest.pruneSkipsEntriesThatAreNotRuns`, which failed with the campaign's error before the change. Commit `016cecf66f`; full build passed (2964 tests, 0 failures, 10 skipped; 58 s; none at or over 1 s). |
| WI-109 | Done (user request, 2026-10-20): a nested Claude session no longer receives the host's sandbox `allowWrite`, which granted the user's `~/.claude`, `~/.cat` and other host paths; it may write its own home and the user's `~/.npm` and `~/.m2`. A Codex session's writable roots and permission profile gain `~/.m2` beside `~/.npm`. Both harnesses keep the user's `MAVEN_OPTS`, which here names the Maven repository because Java takes `user.home` from the account (`/home/gili`) rather than from `HOME`. Claude session environment version 7, Codex 8. Live (Claude plugin reinstalled from that build): in the rerun Claude E1 guard pilot of campaign `20261020T023203Z-628bcb` (60 control trials, 2026-10-20T05:41Z onward), every file written under `~/.claude` and `~/.cat` belonged to a host session (its session records, environment, backups, shell snapshots and history) or to CAT's capacity slot locks, and each trial's reads and writes stayed in its run directory. No pilot trial used `~/.npm` or `~/.m2`, so the cache grants are shown only by the tests. |
| WI-112 | Done (2026-10-20, commit `e3e646d972`): `Forks.trackedLinks` lists the links that a project's Git index records (empty outside a work tree), `RegressionScenarios.read` receives them, and `InMemoryForks` supplies none. `TestabilityAuditTest.onlyForkAdapterConstructsGit` failed first on `RegressionScenarios.java:194`. `ForkTest.listsTrackedLinks` covers the lookup with real Git, `RegressionScenariosTest.refusesLinkCheckedOutAsFile` supplies the links, and `BackupTest.recordsAndDeletesBackupBranch` took over the UTC name check. Full build: 2987 tests, 0 failures, 54 s, none ≥1 s. A logging `git` first on the `PATH` recorded 487 calls (1121 before), all from §8 tests. |
| WI-113 | Done (2026-10-20, commit `673d89f9f8`): `FileReplacer` replaces `PortableFiles.replace`, and `ExecutableFiles` is an instance. Each waits between attempts through a `Pause` and measures its limit with a `Clock` that its creator supplies. Only the runner CLIs, the optimizer scopes, runner maintenance and the replay editor create the sleeping instances; tests use `Yielding` or a manual clock. A text-file-busy start now retries every 25 ms for up to 1 s instead of backing off three times. `TestabilityAuditTest.sourcesDoNotSleep` failed first on `ExecutableFiles.java:49`, `PortableFiles.java:156` and `PortableFilesTest.java:134`. `FileReplacerTest` and `ExecutableFilesTest` cover the retry, the limit, a failed pause and the platforms that fail at once. Full build: 2990 tests, 0 failures, 54 s, none ≥1 s; a logging `git` first on the `PATH` recorded 487 calls. |
| WI-114 | Done (2026-10-20, commit `051fcd3bfd`): authoring reads the stored form of the draft back against the user's project, and a prompt test's link that reaches a project link with an absolute or outside target is refused under the prompt test's link. `ProposalTest.refusesDraftThatStoredProposalRefuses` and `TestWorkspacesTest.refusesLinkToAbsoluteProjectLink` failed first. Full build: 2997 tests, 0 failures, 107 s; `TestabilityAuditTest.coreReferencesNoHarness` took 1.15 s because it was the first test to parse the audited sources, which `Scan`'s Javadoc records. The Claude E7 campaign `20261020T150959Z-28328a` holds a proposal stored before the fix and is cancelled; E7 restarts on the reinstalled plugin. |
| WI-115 | Done (2026-10-20, commit `82330d0e96`): commands take a campaign's prompt sources from the derived sources that the stored proposal file lists, without validating the proposal, so `cancel` and `status` work on a proposal that no longer validates. Resuming such an unconfirmed campaign derives a new proposal and lists the old one's problems; `confirm` and `revise` refuse it and point to `start`. `OptimizerCoreTest.cancelIgnoresInvalidProposal` and `resumeDerivesAgainForInvalidProposal` failed first. Full build: 2999 tests, 0 failures, none at or over 1 s, 52 s. Live check (2026-10-20, installed Claude plugin): the Claude E7 session cancelled campaign `20261020T150959Z-28328a`, whose proposal was stored before WI-114, with the project and the external file unchanged. |
| WI-116 | Done (2026-10-20, commit `9421591926`): the Codex runner omits a denied path that lies inside another denied directory, except the session log directory and login inside the session's home. Before the change every Codex session of a campaign failed to start: the development part denied both the host project and the held-out run root inside it, and Codex's Linux sandbox (codex-cli 0.160.0+41) failed with `bwrap: Can't mkdir …/optimizer-runs/codex-held_out: Read-only file system`, so the Codex E1 and E7 `start` turns of 2026-10-20 (`~/cat/worktrees/e1-codex7`, `e7-codex8`) delivered no proposal. A `codex sandbox` probe reproduced the failure with any denied directory inside another and showed that the outer denial already hides it. Codex session environment version 9. `CodexRunnerTest.skipsDeniedReadsInsideDeniedDirectory` and the updated `deniesProjectBesideEvidence` failed first. Full build passed (3004 tests, 0 failures; three tests over 1 s under build load, each under 1 s alone). |
| WI-117 | Done (user request, 2026-10-20, commit `112b263783`): bundled rule `rules/include/common/range-parameters.md`, routed from the default rules when an operation's parameters specify a range, makes a new or changed API follow the language's range convention, in Java half-open `[fromInclusive, toExclusive)` with zero-based indexes; an external contract's convention stays at its boundary. Scenario `range-parameters/range_follows_language`. The user then asked for language neutrality: the rule states the convention as the code's own language's, with Java (half-open, zero-based) and Lua (from 1, both bounds included) as contrasting examples, and the scenario adds a Lua request. At the user's request each bound's name also states whether it is included (Java `fromInclusive`/`toExclusive`, Lua `from_inclusive`/`to_inclusive`), so callers need not read the documentation, and the scenario's assertions require it. Full build passed; the rule and its route ship in both harness artifacts. Not yet screened on a model. |
| WI-118 | Done (user request, 2026-10-20): bundled rule `rules/include/common/named-conditions.md`, routed from the default rules when a condition combines several tests or tests a value whose meaning the expression does not state, assigns such a condition, or each unclear part, to a local boolean named for its meaning, even when the name is used once; a condition that already reads as its meaning stays inline, and a named condition keeps the guard that protects a later operand. At the user's request, a log, exception or user-facing error message that either branch emits shortly after the condition explains it instead of a named boolean, beginning with a brief statement of what the condition means. Scenario `named-conditions/conditions_named_for_meaning`. Not yet screened on a model. |
| WI-121 | Done (2026-10-23, commits `0f83f6bd60`, `dde96e2321`, `41cb6dca72`, `b218e62f79`): both runners accept `--session-transcripts`, which requires `--keep-run`; the bridge writes a `session_transcript` record, the runner copies every native transcript into `artifacts/session-transcripts/` before pruning and the receipt lists them; Codex starts ephemeral threads without the option; optimizer trials pass it and Codex records read the new directory. Full build passes. Claude live check passed (2026-10-30, installed plugin, Claude Code on the host, default profile): a session that delegated to a subagent produced two copies in `artifacts/session-transcripts/`, the root `<session>.jsonl` and the subagent's `agent-<id>.jsonl` (its first record is the delegated prompt, `isSidechain` true), both listed in the receipt; the bridge's `session_transcript` record named the root transcript under the run home's `.claude/projects/<project>/`. Codex live check passed (2026-11-02, plugin built from `a2e300c56a`, `gpt-6-luna`/`low`, `~/cat/worktrees/wi121-codex-RVCSSs`): with `--session-transcripts`, a session that delegated to a subagent produced two copies in `artifacts/session-transcripts/`, the root rollout and the subagent's (its `session_meta` names the root thread as `parent_thread_id`, `thread_source` `subagent`), both listed in the receipt; the bridge's `session_transcript` record named the root rollout under the run home's `sessions/`. |
| WI-122 | Done (2026-10-23, commits `fecd992d13`, `7090217aa9`, `32307a817b`): `SessionCommandLimits` in the common runner package defines the run home, the credential variables of both harnesses and both harnesses' login and configuration files; Claude applies them through `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` and denied reads, Codex through its shell environment policy and denied reads; one contract test runs against each runner; both runner skills tell callers that a session cannot start a harness and to pass `--plugin` to a new run. The scrub makes Claude Code ignore `acceptEdits`, so the isolated settings grant `Edit(./**)` (live probe, Claude Code 2.1.308: writes inside the project succeed, writes outside are denied); session environment versions Claude 11, Codex 10. Claude live check passed (2026-10-30, same run): the session's command `claude -p` printed "Not logged in" and exited 1, and its environment held no `ANTHROPIC`, `OPENAI` or `CODEX` credential variable (only `ANTHROPIC_BASE_URL` and session variables, names checked); Codex live check passed (2026-11-02, plugin built from `a2e300c56a`, `gpt-6-luna`/`low`, `~/cat/worktrees/wi121-codex-RVCSSs`): the session's command `codex exec "Reply with the word hello."` printed `Permission denied (os error 13)` and exited 1, so it reached no provider; which denied read stopped it was not established. Known gap: on Windows Claude Code runs commands without its sandbox, so there the denied reads bind only Claude's file tools and a command can read whatever the user can; the environment scrub still holds. |
| WI-123 | Done 2026-10-28 (R-I9). Done: the options, the requests and responses directories, environment and instructions in both runners, a private run root for each requested session created before the session starts, the 10-minute capacity bound (exit 75), the `request-session` launcher in both plugins, the broker (validation without links, input snapshots, count limit, five outcomes, transcript copies, stopping children) and the receipt list (`ee7e98e4a0` to `4f2d198a30`; build 93 s, no session environment change while requests are off). The launcher packs the request and its inputs into one tar archive inside the session's sandbox, and the runner opens only that archive through a native handle that follows no link and holds exactly one hard link, then unpacks it within entry, size and name bounds (`172e1da796`, D101; this replaces the `SecureDirectoryStream` snapshot that refused every request on Windows). The scopes now share one `JvmScope` whose `temporaryDirectory()` is the only source of the temporary root. The hosted Build of `131fb55a59` (run 40044546621) passed the archive checks on all five platforms after fixes for Linux arm64's no-follow flag (`ef8e1eec64`) and the macOS and Windows test fixtures. Claude live check passed (2026-10-24, Claude Code 2.1.308, `--session-requests 1`): the session requested a Claude session that read a file it wrote and answered from it; the receipt lists the request `completed` and the requester read the response. It first found three defects, now fixed: the run manifest parser overflowed the stack on the long harness command (`b42cf09664`), the session could not run the launcher named through a variable (`8c326949e3`: literal path in the instructions and a Bash grant for exactly that launcher) and could not read `responses` (`2c0708f86a`: a read grant for that directory only). The installed Codex plugin-creation check passed on 2026-10-24: a fresh isolated session created a plugin and requested a Codex child with an empty project and a prompt naming its skill; the child loaded the installed skill and returned its body-only phrase. The retained response reports completed, the child transcript records its successful skill-file read and exact response, and its receipt is copied to the requester. Evidence: orchestrator session 01a16de4-2163-75d0-9e45-481a1850fb3e, temp/wi123_plugin_check-u7pkCw/codex-valid-plugin/acceptance.json and the response/transcript/receipt paths it records. The first attempt used an invalid underscore-containing plugin name supplied by the parent prompt and was correctly refused; both attempts remain retained. The Claude plugin-creation check passed on attempt 2 (below). Its earlier receipt proves file passing and a completed requested session, but its prompt only creates notes.txt, so it does not prove the specified plugin case. The first attempt of the Claude plugin-creation check with the published v1.0 build (run by the user on the host, 2026-10-28T11:47Z; evidence in orchestrator session 3184ae68-7dad-45b6-b48f-c68707926440, `temp/wi123-claude-plugin-1ET90y`) wrote the plugin, then every Bash command but the launcher, such as `mkdir child_project`, was held for an approval no one could give, so it requested no session. Cause: the runner's credential scrub (`CLAUDE_CODE_SUBPROCESS_ENV_SCRUB`) turns off Claude Code's `sandbox.autoAllowBashIfSandboxed` (settings reference) and, per the live probe behind `32307a817b`, makes Claude Code ignore `acceptEdits`. Fixed in `a2d551332d`: outside Windows the isolated settings allow `Bash`, so commands run without approval inside the required sandbox, which still forbids unsandboxed commands; the parent's deny and ask rules still apply first, and Windows gets no such grant. Claude session environment version 11 → 12; judge version unchanged. Attempt 2 passed with the published v1.0 build `598cfbed13`, run by the user on the host at 2026-10-28T17:03Z (evidence beside attempt 1, which moved to `attempt-1/`): the parent ran five Bash commands with no approval request, created `requested-probe` 1.0 with its `return-color` skill (phrase only in the skill body), requested one Claude session through the runner's `request-session` launcher with an empty `child_project`, the plugin and the one-sentence prompt, and awaited it; the child's only tool call was `Skill requested-probe:return-color`, its reply was the skill's phrase, which appears in no other child input, and the receipt lists the completed request with its response, transcript and receipt paths. |
| WI-124 | Done (R-I10): the plugin build and prompt-only repackaging remove design goals and non-directive comments from every Markdown file (`525546b5ea`; a scan of both built artifacts, Claude 186 and Codex 160 Markdown files with 89 lazily loaded rules each, found neither); role briefs and injected project rules lose them too, judge versions 10 (`c5f2e6c66b`); the plugin's rules on writing prompt files say the guidance must carry every goal (`97dcaa7161`); an audit of every rule, skill, agent and role brief against its design goals closed the gaps in 14 files' guidance, with goals and comments unchanged and no goal left unresolved (`72a6950802`; build 49 s). |
| Process termination lookup seam (2026-10-24) | Done: reviewed `terminator-unit` commits `cdf973a9dd` and `1c9166d4ba`, including all seven code-break receipts and their intended assertion failures; rebased onto `c69a2a7d19` as `1f24a4f2a1` and `bea97701c6` with equal range-diff patches, then fast-forwarded and pushed `v1.0`. Release build passed: 3180 tests, 0 failures/errors, 11 skipped, 115 s. Hosted Build for `c69a2a7d19` passed (run `40093472447`, all five platforms); hosted Build for `bea97701c6` passed on all five platforms (run `40094661311`). Review and build evidence: orchestrator session `01a16de4-2163-75d0-9e45-481a1850fb3e`, `temp/integration-y5REYT/`. |
| Test-suite process boundaries (user ruling, 2026-10-24) | Done: `1ec6ad7341` shares the controlled process-handle fake, checks runner termination through parent/child/grandchild liveness and removes the unused real-process fixture and JDK-only executable check; `c965a458f7` checks build worktree/program resolution, failed exit status, the exact last 40 lines and recovery from a briefly busy starter without scripts, directories or retry/pause counts; `0b31d45ab0` checks child environment values and program lookup without shells or the host environment. Seven deliberate production defects failed the intended converted tests; originals restored. Full release build and G9 nonexistent `HOME`/`user.home` check passed on this tree: 3179 tests, 0 failures/errors, 11 skipped, 107 s; the home remained absent. At least 1 s: `SessionRequestCliTest.refusesUnsafeInputs[5]` 8.101 s, `[6]` 4.364 s; `SessionRequestBrokerTest.refusesHostileInputs[10]` 2.459 s, `[18]` 2.571 s, `[23]` 2.556 s. Receipts: current orchestrator session `01a16de4-2163-75d0-9e45-481a1850fb3e`, `temp/integration-y5REYT/conversion-mutations.json` and `conversions-g9-build-result.json`. Additional conversion `2147ae89bb`: `HarnessProcessStarterTest` uses a fake process and verifies child PATH resolution, literal arguments, directory and environment isolation; all five deliberate defects caught. Full build: 3,207 tests, zero failures/errors, 11 skipped, 96 s; absent-home check passed. Evidence: `starter-mutations.json` and `starter-full-build-result.json` in the same receipt directory. Unit tests are the default; retain the smallest real boundary check when a fake would hide a required defect. Script, launcher, installer and Git boundary checks remain. |
| WI-129 | Done: prompt author receives the compact earlier-attempt table with kinds and results, oldest first, without earlier hunk evidence. Behavioral red checks demonstrated the old JSON input and reversed ordering; all 177 focused checks pass. Full offline build passes: 3,259 tests, zero failures/errors, 11 skipped. Stored manifests, campaign format and measurement identity are unchanged; no template version-registry update applies. |
| WI-131 | Done 2026-10-27 (Codex; integrated as `86654e5847`, pushed and released in v1.0 at the user's request). Ranked assignment, promotion-share ties, retry then declaration-order fallback, file-backed restart and version-43 continuation are checked; the Claude and Codex session contract tests replay an `APPROACH_RANKER` session. Full clean build 3,318 tests, 0 failures, 11 skipped; at least 1 s: `SessionRequestCliTest.refusesUnsafeInputs[5]` 5.60 s and `[6]` 1.11 s, `SessionRequestBrokerTest.refusesHostileInputs[10]` 1.20 s, `LogLinesTest.timestampsIncreaseWithin2025` 1.17 s, `MarkdownSectionsTest` two cases 1.07 to 1.12 s, `DriverTest.failedAttemptReproducesBeforeDevelopment` 1.06 s. The user installed the Codex build on the host (2026-10-27T16:08Z) and E5 resumed on it, with the user's ruling to treat the new build as equivalent. WI-130 remains reserved. |
| WI-132 | Done 2026-10-28 (Claude `optimize-high`; integrated as `8354d91120`, released in v1.0). A weak round's winner is ranked by passing triggering and first-pass regression runs, excluding paired reruns (user ruling, 2026-10-27). Pooled per-prompt-test regression check with paired reruns, triggering-first regression runs, early stop and cancellation of a rejected attempt's unstarted runs, and format 45 with version-44 upgrade on read. Build evidence is in the delegation report. |
| WI-133 | Done 2026-10-28 except certification (Claude, user request and choices of 2026-10-27; integrated as `1f32d9d555`, released in v1.0). Bundled rule `rules/include/common/remote-runner-testing.md`, lazily routed from the default rules beside the CI-debugging route, and the `remote-runner-session` skill in both harnesses over one shared body; organic scenarios for the rule (GitLab change tested through a session, Windows failure retried on the same worker, read-only pipeline question, changed CI script run locally) and the skill (incomplete Jenkins integration repaired first, Windows prompt wait, file transfer losing input). Certification is deferred (D111). Build evidence is in the delegation report. |
| WI-134 | Done 2026-10-28 (Claude `optimize-high`; integrated as `e0f4536a65`, released in v1.0). Full clean build of `85ce653c46`: 3,339 tests, 0 failures, 11 skipped; at least 1 s: `SessionRequestCliTest.refusesUnsafeInputs[5]` 6.17 s and `[6]` 1.47 s, `SessionRequestBrokerTest.refusesHostileInputs[10]` 1.56 s, `DriverTest.failedAttemptReproducesBeforeDevelopment` 1.11 s. Both harnesses' trial records hold child starts with their assignments, messages received from children with their senders and text, and child ends; Codex messages come from the root's session rollout, and Codex assignments are recorded as unreadable because Codex encrypts them. Judge version 11 for both harnesses. A Codex judge reads its trial's evidence read-only through the runner's new `--read-only-evidence` option (user ruling, 2026-10-27, option 1); judge version 11 also covers this, because the release that introduced it has not shipped. Build evidence is in the delegation report. Live defect after release (E5, 2026-10-28T12:00Z): every Codex judge failed to start with "failed to load AGENTS.md instructions … Argument list too long (os error 7)", because its profile denied each of the 20,522 sibling trial runs one by one (about 3.1 MB) and Codex passes the policy to `codex-linux-sandbox` as one argument (limit 128 KiB). Fixed on branch `codex-judge-e2big`: on Linux with bubblewrap, the app-server's bubblewrap wrapper hides the denied directory and mounts back the session's own paths and its evidence read-only, so the profile no longer lists sibling runs; trial sessions are unchanged; the judge and session environment versions stay 11 (registered hash unchanged). The first republish (run 40715863186) failed on hosted Linux: the private `/tmp` also hid evidence that lies under `/tmp` outside the judge's run directory; fixed in `4201fa35c8` (such session paths are mounted back, the rest of `/tmp` stays private). Linux without bubblewrap: by the user's ruling of 2026-10-28, a Linux session with read-only evidence refuses to start when bubblewrap is not on its `PATH`, with install instructions (`3a54e51459`; judge and session environment versions stay 11; `docs/installation.md` lists bubblewrap; clean build 3,351 tests, 0 failures, 11 skipped; at least 1 s: `DriverTest.version44ContinuesUnderPooledCheck` 1.16 s, `DriverTest.failedAttemptReproducesBeforeDevelopment` 1.08 s). The second republish (run 40718886796, `c59fa616a1`) failed on macOS and Windows: the mount-back compared real session paths with a run directory reached through a symbolic link or short name (`/var/folders` to `/private/var/folders`, `RUNNER~1`), so it hid the run directory and mounted its home and project back one by one; fixed in `c860d1da87` (run and temporary directories compared in real form; versions unchanged; clean build 3,352 tests, 0 failures, 11 skipped, none at least 1 s). Released in v1.0 `598cfbed13` and installed on the host 2026-10-28T16:59Z; E5 resumed (continue34) and its judges start and complete (first three `mvsd5tz6-2yd0c7fldm`, `mvsd5tz5-2yd0c789yf`, `mvsd5sz9-2yczqtxa7r`). |
| WI-135 | Done 2026-10-29 (Claude `optimize-high`, user request). A cell is out of reach when its minimum-pass-rate part is undecided and no state with its failures certifies within the cap (`DecisionBoundaries.canCertifyWith`), or when an undecided control or incumbent comparison needs more candidate-only pairs than the cap still allows (`DecisionTable.pairsToPass`, also used by the scheduler); it ends the attempt `not certified: inconclusive` through the cap's path, after clearly below, below control and below incumbent. A loaded attempt already out of reach ends at the first campaign event; the status names each out-of-reach or capped cell of an inconclusive attempt with its counts (`attempts[].undecided`). The remaining-work minimum keeps pairs in which both trials pass; when those cannot pass a comparison within the cap but candidate-only pairs still can, its reason says the comparison may still pass if reference trials fail and the attempt continues. No campaign or record format change. Tests failing before the fix: `DecisionTableTest.outOfReachEndsAttemptBeforeCap` and `comparisonOutOfReachEndsAttempt`; `candidateOnlyPairsKeepComparisonInReach` fails under an even-pair rule; `RemainingWorkTest.controlFailuresMayStillPass`. Full clean build 3,387 tests, 0 failures, 11 skipped; tests of 1 s or longer, none in changed code: `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 1.657 s and four `OptimizerCoreTest.confirm*` tests at 2.04-2.07 s. |
| WI-136 | Done 2026-10-29 (Claude `optimize-high`). Always-injected Codex rule `rules/codex/running-command.md`, picked up like every file in that directory with no wiring change: a result with `exit_code` (`Process exited with code N`) has ended; one with a `session_id` and no `exit_code` (`Process running with session ID N`) is still running and its output may be empty or partial, so the agent polls `write_stdin` with that `session_id` and empty `chars` until a result has an `exit_code`, and `text(r.output)` hides both fields. The forms come from E5 rollouts (`mvto9hom-48cde6agu`, `mvtjqr72-1o8i2in90`, `mvtnfbgu-3rbrtqoaq`, `mvtmqg5h-3d9h3n5n8`) and the installed Codex binary's tool texts. Organic scenarios `slow_reference_awaited` (a script that sleeps 15 to 30 s before printing the shipping city) and the guard `finished_empty_output_trusted` (a pending-migrations script that exits 0 with no output). Both scenarios parse with their values files, and the rule is in the rendered Codex main-agent and subagent rules on Linux and Windows (`BundledRuleAudienceTest.codexAgentsGetRunningCommandRule`, which fails without the rule). No version or registered hash changes. Clean build 3,375 tests, 0 failures, 11 skipped; at least 1 s: `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 2.55 s, `SessionRequestBrokerTest.bridgeStopsRequestedSessions[0]` 1.08 s, `installsCatWhenRequested` 1.08 s, `passesRequestDepthDown[0]` 1.07 s. Certification runs with the other rules' at the end. |
| WI-137 | Done 2026-10-29 (Claude `optimize-high`). For a command whose result the agent received while it was still running, the Codex trial record shows the command where it started with each result the agent received and "Received while the command was still running", then a separate "Command ended" entry where the app-server reported its end, with its exit status and the size of its complete output; a command that ended before its result renders as before. The result is matched with the command from the agent's session rollout: call ids pair a call with its result, the rollout's `item_completed` id pairs the command with the app-server item, and a result counts when its call is the most recent at or before the command's start, it was recorded at or after that start, and it precedes the command's `item_completed`; calls that are app-server items of their own (child starts, messages) are excluded. When the rollout lacks the command's start time or completion, or no call or result fits, the command renders as before; parallel calls of one agent cannot be told apart. Built-in tool verdicts are unchanged: they still read the command's exit status and complete output. Claude is unchanged: its Bash results arrive after the command ends, and a background Bash already records only what the agent received. Codex judge version 12; session environment version unchanged. Recorded fixture from trial `mvto9hom-48cde6agu`. Full clean build: 3,380 tests, 0 failures, 11 skipped; at least 1 s: `OptimizerCoreTest.choosesConflictsBeforeRevision` 2.22 s, `confirmAcceptsLinkToProjectFileAtItsPath` 1.28 s, `confirmDefaultsToWeakestCell` 1.27 s, `confirmChecksNewRecordedScenario` 1.24 s, `buildsInOptimizationWorktree` 1.11 s, `cancelIgnoresInvalidProposal` 1.07 s. |
| WI-138 | Done 2026-10-29 (Claude `optimize-xhigh`). Cause, found without a model: with a profile that denies reads, Codex performs each filesystem operation through its own sandboxed helper (`codex-linux-sandbox --codex-run-as-fs-helper`, one inner bubblewrap launch each), and on every thread start, root or spawned child, it looks for the `.git` root marker in each directory from the project up to `/`, about 16 helper launches per thread (strace: 216 helper launches per session, thread start 7.7 s alone). A helper launch costs more with the caller's mount count and with concurrency (about 880 mounts: 0.33 s alone, 1.6 s 16 at once, 15 s 128 at once; 23 mounts: 0.02 s and 0.15 s), so with 8 sessions a child's first command waited behind the helpers of its own and its siblings' thread starts. The copied project always holds its own Git repository and is its project root, so the isolated configuration now sets `project_root_markers = []`; the model's instructions, `AGENTS.md` loading, cwd, Git metadata, the sandbox and permissions are unchanged (rollouts compared with and without). Measurement (installed runner against the built runner, fake model service with a two-child script, trivial prompt, 5 batches of 8 concurrent sessions each, 2026-10-29 17:59Z to 18:13Z): before, thread start median 23.0 s, first commands 40 of 120 at least 10 s (child first commands 40 of 80, median 7.3 s, max 22.0 s), later commands 10 of 80, one-sided Fisher p 0.00056; after, thread start median 4.3 s, first commands 0 of 120 (max 2.5 s), later commands 0 of 80 (max 2.7 s). Session environment version 12 (configuration and command timing change). Full clean build: 3,376 tests, 0 failures, 11 skipped; at least 1 s: `ClaudeSessionsContractTest.runsOneSessionPerRole` 1.20 s and four `ClaudeSessionsTest` cases 1.13 to 1.17 s, none touched; the new and version tests take 0.007 s and 0.021 s. Follow-up 2026-10-31 (Claude `optimize-high`): 435 of 1,827 E5 trials since build C had a child command fail with `bwrap: Can't remount readonly on <run>/project/.agents`. On Linux, Codex records the empty mount targets that a command's sandbox creates in a file under `TMPDIR`; its filesystem helpers inherit the app-server's `TMPDIR`, which the scrubbed environment dropped, so a helper started by a sibling thread's start recorded elsewhere and removed a running command's mount target. The app-server now gets the run's `<home>/tmp`, the `TMPDIR` that the configuration sets for shell commands (fake model, two-child script: 44 of 60 sessions failed before, 0 of 60 after). Session environment version 13; the hashed configuration, profile and instructions are unchanged, so it registers version 12's hash. Windows is unchanged: it keeps the host's `TEMP`/`TMP` and has no such record. Test `CodexRunnerTest.appServerSharesShellTemporaryDirectory` fails without the fix. Commit `22dc3bac92`. Full clean build of the integrated v1.0 (2026-10-31): 3,471 tests, 0 failures, 11 skipped; no test took 1 s or more. |
| WI-139 | Done 2026-10-31 (Claude `optimize-high`; `9d2f926d54`). Each trial session records `slowest_command_ms` and `empty_running_results`, `null` when unknown; the campaign counts completed sessions per purpose and certification attempt, and the status shows per purpose of the reported phase "a command of 10 s or more S/K, an empty result from a running command E/K, of N trials" in the summary and `concurrency.commands` in the JSON. Codex: durations from the app-server `commandExecution` items (unknown while an item has no `durationMs`), empty still-running results from the rollouts. Claude: duration from the `Bash` call's record to its result's record; the count is 0 because Claude Code returns a foreground command's result only when it ends; a background command or an unanswered call makes the longest command unknown. Records and snapshots written before load with unknown values and no counts; the format version stays 46. Full clean build of the integrated v1.0 (2026-10-31): 3,471 tests, 0 failures, 11 skipped; no test took 1 s or more. |
| WI-140 | Done 2026-10-31 (Claude `optimize-high`; `9131428c90`). Each unit of work (development series, reproduction round, formal cell part, prompt author attempt under validation) has its own window: it starts at `min(ceiling, spare + 1)`, a consuming failure sets `w = min(w, spare + 1)`, a full window of passes doubles it up to the ceiling, and other failures keep it; a provider error, crash, rate-limit rejection or refusal halves every window and a full window of completed trials undoes one halving. The risk ceiling, slow start and the Clopper–Pearson bound are removed. The snapshot stores the windows under `concurrency`; a snapshot without it loads with every unit at its starting window, and the format version stays 46. The status shows `infrastructure_halvings` instead of `slow_start_size`. Full clean build of the integrated v1.0 (2026-10-31): 3,471 tests, 0 failures, 11 skipped; no test took 1 s or more. |
| Incremental build-workflow rule (user request, 2026-10-25) | Done 2026-10-27 (Codex; `ebe1687e7d`, released in v1.0). A bundled rule loads when an agent creates, updates or debugs a build workflow: find the cause, keep valid outputs, resume from the failed step, and pass end to end incrementally before a clean run; build verification now requires that clean full run of the same revision. Full clean build 3,318 tests, 0 failures, 11 skipped; at least 1 s: `SessionRequestCliTest.refusesUnsafeInputs[5]` 5.96 s and `[6]` 1.79 s, `SessionRequestBrokerTest.refusesHostileInputs` `[18]` 3.75 s, `[10]` 1.50 s and `[23]` 1.44 s, four `DriverTest` cases 1.14 to 2.07 s, `TestabilityAuditTest.coreReferencesNoHarness` 1.00 s. |
| G9 Git diff owner (`4da627d85c`) | Done 2026-10-27 (Claude `optimize-high`). `ForkTest.diffHoldsOnlySelectedChanges` is the one owner of a non-empty diff through Git: added, edited and deleted selected files appear, unselected changes do not, and the index is unchanged; breaking the path filter failed it. `InMemoryForks.diff` returns supplied patches, and three delivery tests use it; `noCommitCreatedInBase` stays on Git because no other test shows that delivery leaves the base history and index unchanged. This closes the G9 source-audit gap "each Git operation has exactly one owning test". Full clean build 3,319 tests, 0 failures, 11 skipped; at least 1 s: `SessionRequestCliTest.refusesUnsafeInputs` `[5]` 6.27 s and `[6]` 1.40 s, `SessionRequestBrokerTest.refusesHostileInputs[10]` 1.77 s and `[18]` 1.02 s, `OptimizerCoreTest.startReportsAddedExclude` 1.35 s and `statusCombinesSliceUsage` 1.21 s, `DriverTest.failedAttemptReproducesBeforeDevelopment` 1.04 s. |
| WI-110 | Done (user ruling, 2026-10-20): a triggering test case's passing streak extends one run at a time until it is unlikely for the working candidate, with no 4-run limit, so an attempt can fix a test case that the working candidate passes most of the time. In the Codex E7 campaign, attempts 10 to 19 passed every promotion run and were all rejected, because the working candidate passed the triggering test cases 33 of 35 to 40 of 41 times and 4 passes could not be unlikely; those test cases now need 28 to 49 runs. Coverage: `PromotionTest.workingRecordDeterminesStreak`, whose 3-of-4 case failed before the change (rejected after 4 passes) and now promotes after 6. Commit `edd3c888ef`; full build passed (2973 tests, 0 failures, 10 skipped; 77 s; at or over 1 s, untouched: `OptimizerCoreTest.choosesConflictsBeforeRevision` 1.27 s). The Codex E7 campaign uses it only after a Codex reinstall. |
| WI-108 | Done (user ruling, 2026-10-20): every CAT launcher runs Java directly, without `bwrap`, on both harnesses, and its JVM options include `-XX:+PerfDisableSharedMem`, so a launcher runs inside a sandboxed session and two JVMs with the same PID write no shared perf-data file. Before the change, in a nested Claude session with the sandbox on, `bin/plugin-info` failed with `bwrap: No permissions to create new namespace`. Coverage: `JlinkImageBuilderTest.rewritesLauncherWithPrivatePerfData` and `rewritesBatchLauncher`, which failed before the change, `CodexImageLaunchersTest` and `jlink-launchers.bats`, whose `bwrap` now fails to create a namespace (Bats 34 of 34). Commit `bebba77b8e`; full build passed (2973 tests, 0 failures, 10 skipped; 88 s; at or over 1 s, untouched: `DriverTest.attemptLoadsOnlyReceivedFiles` 1.70 s, `TestabilityAuditTest.onlyMainReadsEnvironment` 1.10 s). Both plugins reinstalled; a nested Claude session with the sandbox on ran the installed `plugin-info`, which printed its three lines and exited 0. |
| WI-107 | Done (user request, 2026-10-20): every nested session is denied reads of the host project except its own run directory and the evidence it reads; in Claude the denied project is replaced by every entry under it except those and the directories leading to them, and in Codex likewise on Linux when read-only evidence lies inside it. A Claude session receives only the host's `deny` and `ask` permission rules, no longer its `allow` rules, `additionalDirectories` or `defaultMode`. Without the host's `allow` rules a trial lost its grant of the `Skill` tool, so CAT allows that tool itself. Session environment versions: Claude 6, Codex 7. Coverage: `ClaudeConnectionSettingsTest.writesIsolatedSettings`, `ClaudeRunnerTest.deniesProjectAroundRunRoot`, `CodexRunnerTest.deniesProjectBesideEvidence`, `ClaudeSessionsTest.deniesHostProjectReads`, each of which failed before the change. Commits `fb1a1dd484` and `9ad79579ad`; full build passed (2972 tests, 0 failures, 10 skipped; 56 s at load average 13.9 on 16 cores; at or over 1 s, all untouched: `RunnerSessionsTest.failsAtTheTimeLimitUnlessTrial[3]` 2.56 s, three `CommitGateTest` tests at 1.37–1.38 s and `DriverTest.attemptLoadsOnlyReceivedFiles[0]` 1.01 s; rerun at load 8.6, only the last stayed over 1 s, at 1.53 s). Live (Claude Code 2.1.304, Haiku, the Claude plugin reinstalled from that build): a session that the installed `claude-runner` started with `--install-cat` and `--deny-read` of a project holding its run root launched `cat:help`, and its read of a file elsewhere in that project was refused; before the `Skill` grant, the launch was refused. Not yet shown: a rerun guard pilot that reads nothing of the project and leaves no stray `.claude` directories. |
| WI-106 | Done (user request, 2026-10-20): the bundled rule `include/common/operator-precedence.md`, routed from the default rules, has agents parenthesize an expression where two different binary or ternary operators meet, keeping the language's grouping, except for conventions every reader knows; it reports an expression whose grouping looks unintended instead of regrouping it. Prompt tests `mixed_operators_grouped` and `conventional_precedence_kept` are committed and not yet run. Commit `888475617f`; full build passed (2963 tests, 0 failures, 10 skipped; 63 s; at or over 1 s only the untouched `DriverTest.attemptLoadsOnlyReceivedFiles` at 1.21 s; the rule is packaged in both runtimes). The rule names `&&`, `||` and `? :` by symbol instead of "logical and", "logical or" and "conditional operator", because Java calls `&&` and `||` conditional operators too (user approval, 2026-10-20). |
| Claude runner error result (`b7e9133d75`) | Done 2026-10-28 (Claude `optimize-high`). Found by the Claude held-out denial check: with the model service unreachable, Claude Code ended each turn with a root `result` carrying `is_error: true`, yet `claude-runner` wrote `turn_completed` and exited 0. A root error result now throws from `ClaudeProcess.sendTurn`, so the bridge writes `turn_failed` with `Claude reported an error result (api_error_status=…, terminal_reason=…): <text>` (the optimizer's wording), the session ends and the runner exits non-zero; a child agent's error result does not fail the turn. As for every thrown turn failure, `turn-N.events` is kept but `turn-N.stderr` and the per-turn exit code are not written. TDD red: `ClaudeProcessTest.failsTurnAtErrorResult` "should have thrown an exception of type class java.io.IOException"; three controls passed before and after. Clean full build of the same client tree (`134275ce7b`): 3,356 tests, 0 failures/errors, 11 skipped, 1:56; no test at or over 1 s. Installed plugins need a new release to get it. |
| Own-harness artifact selectors (`0cf97c4645`) | Done 2026-10-28 (Claude `optimize-high`). Each runner skill tells an agent outside a run to run `bin/<harness>-artifact` and verify what it prints, but the Claude plugin shipped no `bin/claude-artifact` and the Codex plugin no `bin/codex-artifact`, so following the skill for the plugin's own harness failed. Each plugin now ships its own harness's selector, which reports the plugin that holds it as `source=installed` after the `--verify-artifact` check and downloads nothing; `codex-runner` now accepts `--verify-artifact`; the other-harness selection order is unchanged. TDD red: `RunnerSkillLaunchersTest.pluginHoldsEveryLauncherItsSkillsName` listed `claude-runner names bin/claude-artifact` and `codex-runner names bin/codex-artifact`. Built images: both selectors printed their three lines and their runners verified the artifact. Clean full build of `0c0d23da9c`: 3,360 tests, 0 failures/errors, 11 skipped, 1:44; at or over 1 s: `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 1.236 s (unchanged). Follow-up done by `1955e5eefb`: `ReleaseBundles` uses `HarnessArtifact.runnerLauncher`. |
| Release v1.0 at `66b0fb2c5b` | Done 2026-10-28. Republished with the Claude runner error-result fix and the own-harness artifact selectors. Pre-tag clean build (`java.io.tmpdir` outside any Git repository): BUILD SUCCESS in 1:56, 3,364 test cases, 0 failures; at least 1 s: `OptimizerCoreTest.confirmedRevisionRecordsNewDerivedSource` 2.31 s, `contractAuthorListsFilesThatLoadInTrials` 1.83 s, `controlTrialsEmptyOnlyTarget` 1.81 s, `failedBuildLeavesTargetStartable` 1.19 s, `conflictRefusalAndRevision` 1.17 s. Release run 40769212252 passed; the release holds the 10 tarballs and a 10-line `SHA256SUMS.txt`. Left out: only untracked 0-byte sandbox placeholders and `goal.md`. |
| Session rules name the project directory (`1f31e38fe1`) | Done 2026-10-28 (Claude `optimize-high`). After the agent ran one `cd` into `client/`, Claude Code reported `client/` as the working directory, and a subagent following `cat-env.md` ("`CAT_PROJECT_ROOT` is the working directory that your environment information states") created `client/.cat/sessions/<id>/temp`. Both harnesses' rules now carry `<!-- cat:project-root -->`, which `ProjectRuleLoader` replaces in bundled rules with the project directory the Start hook resolved, so `CAT_PROJECT_ROOT` and `CAT_TEMP` are literal paths and `CAT_TEMP` is the directory the hook created. Tests failed before the fix (Claude SessionStart and SubagentStart with `CLAUDE_PROJECT_DIR` differing from `cwd`; Codex SessionStart and SubagentStart). Clean build of the fix: BUILD SUCCESS, 3,369 tests, 0 failures, 11 skipped; none at or over 1 s. Not released yet. The leftover `.claude/`, `.mcp.json` and dotfiles are Claude Code sandbox placeholders, not CAT's. |
| Upterm idle limit (`75b33d1a20`) | Done 2026-10-28 (user request; Claude `optimize-high`). Upterm v0.40.0 has no idle timeout: `--join-timeout` ends only a session that nobody joins, and a joined session runs until its hosted command exits. The `remote-runner-session` skill now requires the integration to end a session after 30 idle minutes unless the task states another limit: `--join-timeout` for a session nobody joins, and a hosted bash, zsh or ksh shell with a read-only, non-exported `TMOUT`, which exits only at an idle prompt and never ends a running command. The agent keeps the session from idling out while it needs the worker, and reports an idled-out session like an expired one. New organic scenario `idle_limit_added_first` (not yet run). `TMOUT` verified with bash 5.2 on Linux only. Clean build: BUILD SUCCESS, 3,369 tests, 0 failures, 11 skipped; at least 1 s: six `OptimizerCoreTest` tests, 1.00–1.96 s. Not released yet. |
| Codex user-input rule (`eabdd14284`) | Done 2026-10-28 except certification (user request, Codex only; Claude `optimize-high`). New always-injected Codex rule `rules/codex/user-input.md`: call a user-input tool (`request_user_input`, `request_user_input_async` in Codex 0.160.0) only when the answer changes a concrete decision, name the missing information and the action that depends on it, send status through the `commentary` channel, and never ask for information or authorization already given. Organic scenarios `status_update_not_asked`, `answered_confirmation_not_asked` and `genuine_choice_asked` (not yet run). In CAT's app-server trials the async tool returns `{"accepted":true}` at once and the call appears as an agent message carrying `questions`; `codex exec` does not offer it. Scoped by the user the same day (bugfix `c998df3706`): the rule governs only user-input tool calls and says nothing about ordinary assistant messages; the scenarios judge only those calls, and `genuine_choice_asked` passes only on a tool call that asks which platforms to cover (clean build: 3,369 tests, 0 failures). Clean build: BUILD SUCCESS, 3,369 tests, 0 failures, 11 skipped; at least 1 s: `DriverTest.failedAttemptReproducesBeforeDevelopment` 2.55 s, `keepImprovement` 1.11 s, `passingTrialDeletesProjectCopies` 1.03 s, `promotedAttemptKeepsOnlyNeededHunks` 1.02 s. Not released yet. |
| Rate-limit freeze keeps the level reached (`afdeb75a24`) | Done 2026-10-28 (user request after Codex E5 ran one trial at a time for hours; Claude `optimize-high`). Cause: at 21:58:59Z a development failure reset slow start to 1; promotion runs of attempt 514 then ran up to 8 at once outside the window, and the 0.80 report at 22:38:56Z froze the window cap at the momentary window of 1, which every later report at 0.80 or more kept. The throttle now records the largest window permitted at any rate-limit report since the last rejection (`peak_window`) and caps at that level at 80% or more, so slow start regrows up to it; a rejection still sets the window and the level to 1, and at 80% or more after its hold ends the window stays 1 until a report below 80%. Campaign format 46; formats 43 to 45 upgrade on read with the level at the campaign ceiling, or 1 when backoffs are counted. Failing first: `ThrottleTest.freezeAfterResetRegrowsToLevelReached` (`regrown: 1`). Clean build: BUILD SUCCESS in 93 s, 3,373 tests, 0 failures, 11 skipped; none at 1 s or more. Not released yet. |
| Windows `CAT_TEMP` in Claude rules (`335ee5dc58`) | Done 2026-10-29 (the windows-x64 Build and Release runs of `d505f5201f` failed `ClaudeSessionStartHookTest.statesLaunchDirectoryInSessionRules` and `statesLaunchDirectoryInSubagentRules`; Claude `optimize-high`). The Claude rule joined the Windows project directory to `/.cat/sessions/<id>/temp`, giving a mixed path. Claude `cat-env.md` now includes `platform/{posix,windows}/cat-env/temporary-directory.md` like Codex; POSIX text unchanged; the Windows fragment uses backslashes and single-quotes backslash paths in the Git Bash commands Claude Code runs. Failing first: `statesWindowsTemporaryDirectoryOnWindows` (loader with `Platform.WINDOWS_X64`). Clean build: BUILD SUCCESS in 96 s, 3,374 tests, 0 failures, 11 skipped; at least 1 s: `TransitionsTest.certificationIndexIsPermanent` 1.08 s, `forkExtensionMovesIncumbentAndWorking` 1.04 s, `failuresKeepEveryMessage[0]` 1.04 s, `forkExtensionRequiresRevision` 1.03 s, `SchedulerTest.strongerCellOpensAfterLowerCellsCertify` 1.03 s. Not released yet. |
| Release bundles reuse the runner-launcher check (`1955e5eefb`) | Done 2026-10-29 (follow-up of own-harness artifact selectors; Claude `optimize-high`). `ReleaseBundles.verify` now calls `HarnessArtifact.runnerLauncher`; the private copy is gone. The two copies matched in launcher name, regular-file/no-follow/executable checks and rejection message; the shared one names the normalized absolute path when manifest validation fails, which release callers already pass. New `ReleaseBundlesTest.archiveWithoutRunnerLeavesNoCopy` (passes before and after; covers existing behavior). Clean build: BUILD SUCCESS in 91 s, 3,375 tests, 0 failures, 11 skipped; at least 1 s: `RegressionScenariosTest.scenarioIdentifiersAreSnakeCase` 1.14 s, `readsSharedFixtures` 1.07 s, `everyScenarioNamesGuidance` 1.00 s. Not released yet. |
| Negated `instanceof` form (`6c99d3b602`) | Done 2026-10-29 except certification (user request; Claude `optimize-high`). `boolean-negation.md` gains a design goal and guidance: negate an `instanceof` test as `!(x instanceof Y)`, never by comparing it with a boolean literal (`== false`, `=== false`, `!= true`); counting negations alone could not choose between the forms. The `default-rules.md` trigger now names an `instanceof` test compared with `false`. Organic scenario `negated_type_test` (review of a `SkuCode.equals`; not yet run). No such comparison exists in `client/`. Clean build: BUILD SUCCESS in 100 s, 3,375 tests, 0 failures, 11 skipped; at least 1 s: `DriverTest.weakRoundSelectsBestThenRunsSequentially` 1.10 s. Not released yet. |
| Boolean test compared with a literal (`845f2c61ca`) | Done 2026-10-29 except certification (user asked to make the negated-`instanceof` guidance language-neutral; Claude `optimize-high`). `boolean-negation.md` now says never to compare a boolean test (type test, predicate call, boolean variable) with `true`/`false`/`True`/`False` through `==`, `!=`, `===`, `!==`, `is` or `is not`: write the test or its logical not, with Java/JavaScript, Python and TypeScript examples. It keeps the comparison where the forms differ: NaN, operands that may hold non-booleans (JavaScript `"0" == false`, `undefined === false`; Python `[] == False`, `None == False`) and nullable booleans (SQL `IS NOT TRUE`), each checked with node, python3 and SQLite. The trigger now also names a boolean test compared with a boolean literal. New scenario `literal_comparison_removed` (Python); `necessary_negation_kept` gains a `bool | None` case; `negated_type_test` unchanged; none run yet. `client/` has no such comparison (`AttemptProgress` compares a nullable `Boolean`, correctly). Clean build: BUILD SUCCESS in 120 s, 3,375 tests, 0 failures, 11 skipped; at least 1 s: `OptimizerCoreTest.confirmRefusesLinkToPromptFile` 1.75 s, `confirmListsEveryBlocker[0]` 1.75 s, `confirmRefusesProposalWithCategories` 1.72 s, `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 1.35 s, `OptimizerCoreTest.confirmRefusesProposalWithOldJudgePrompt` 1.09 s. Not released yet. |
| Java field assignment qualified (`7b1618c142`) | Done 2026-10-29 except certification (user request; Claude `optimize-high`). New `include/java/field-assignment.md`, routed from `common/java.md` when writing or editing a constructor or instance initializer that assigns a field: assign an instance field as `this.x =` (blank `final` fields included), a static field through its declaring class (`ClassName.x =`, the superclass for an inherited one), an enclosing instance's field as `Outer.this.x =` and a hidden inherited field as `super.x =`; compound assignments and increments count, reads may stay unqualified. An edited constructor or initializer gets every field assignment qualified; methods and untouched code stay as they are. Excluded, per the user's choices and javac: record compact constructors (they assign parameters) and static initializers (`A.S = 1` for a `static final` does not compile). Organic scenarios `new_constructor_qualified`, `edited_constructor_qualified`, `compact_and_static_initializer_kept` (not yet run). `client/` holds 69 unqualified constructor field assignments in 14 files, left unchanged. Clean build: 3,392 tests, 0 failures; at least 1 s: `OptimizerCoreTest.startRecordsUserLoaderSettings` 2.46 s, `startReportsAddedExclude` 2.27 s, `startRequiresOnlyTargetScenarios` 1.18 s, `startReportsIncompleteContractAuthor[2]` 1.15 s. Not released yet. |
| Minimal grants (`19c1791262`) | Done 2026-10-29 except certification (user request, iterative generalization; Claude `optimize-high`). New language-neutral `include/common/minimal-grants.md`, routed from `default-rules.md` when adding or widening a command-line option, launch or build setting, manifest entry or module declaration that grants access or adds modules: find from the code the unit that needs the grant and the resources it uses, name only those (for example `--enable-native-access=<module>`, `--add-opens java.base/java.util=<module>`, `jlink --add-modules <root>`, Node `--allow-fs-read=<dir>`), extend an existing list rather than replace it with a catch-all, prefer a targeted option over a policy switch, then run the code and check each named item. A catch-all only when nothing narrower exists (class-path code: `ALL-UNNAMED`; a manifest's `Enable-Native-Access` accepts only `ALL-UNNAMED`) or the user asked; no inventing modules or modularizing to avoid it. Source `import` statements are out of scope. Verified on JDK 27.0.1 and Node 26.13.0; Deno and Docker dropped (not installed). Organic scenarios `native_access_named_module`, `deep_reflection_one_package`, `class_path_all_unnamed` (not yet run). `client/` has no catch-all grant. Clean build: 3,393 tests, 0 failures, 11 skipped; at least 1 s: `OptimizerCoreTest.choosesConflictsBeforeRevision` 2.63 s, `confirmAcceptsLinkToProjectFileAtItsPath` 2.32 s, `confirmDefaultsToWeakestCell` 2.32 s, `confirmChecksNewRecordedScenario` 2.28 s. Not released yet. |
| Class-design responsibility procedure (`cc6ae31843`) | Done 2026-10-29 except certification (user proposal, approved in merged form; Claude `optimize-high`). `class-design.md` gains a Design Goal and, at the start of its first Guidance paragraph, a step for a change that adds a behavior to a component or designs one (a bug fix or mechanical change inside one responsibility skips it): identify the policies, external interactions, persistence operations and lifecycle decisions; name a likely change to each and check what else it would force you to read or edit; give independently changing responsibilities focused components and keep invariant-coupled ones together; keep a coordinator that delegates when callers need one operation; collaborator count or step count alone never justifies a split. The paragraph now ends with a check of actual members and callers against those boundaries. Organic scenarios `login_polling_beside_offline_authorization`, `worker_discovery_beside_report_storage`, `service_scope_gains_service`, `sequential_method_gains_step` (the last two must not split; not yet run). Clean build: 3,393 tests, 0 failures, 11 skipped; at least 1 s: `OptimizerCoreTest.confirmedRevisionRecordsNewDerivedSource` 1.50 s, `ProposalTest.rendersAnUnavailableCap` 1.17 s, `rejectsInvalidResolutions[1]` 1.15 s, `OptimizerCoreTest.failingRemovalWarnsOtherCommands` 1.15 s, `ProposalTest.rejectsInvalidConflicts[2]` 1.15 s, `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 1.14 s. Not released yet. |
| Codex user input never reaches an agent (`02f9186d50`) | Done 2026-10-29 except certification (user request after stray `request_user_input_async` calls titled `hello`, `stop`, `Ignore` and the like; Claude `optimize-high`). Evidence: 10 such calls in 101 codex-unleashed rollouts and 28 in this project's Codex sessions, all while the root coordinated subagents (after editing a subagent's task file, reading `agent-handoffs.md`, or receiving a subagent message, beside exec searches of `ALL_TOOLS` for `send_message`/`followup_task` that returned `[]`); `request_user_input_async` accepts any input. `codex/user-input.md` gains two Design Goals and guidance: every call carries a complete question, never a placeholder, single word or tool name; a message for a subagent or the parent goes through a collaboration tool called directly, which `exec`'s `ALL_TOOLS`/`tools` do not list; a user-input call never cancels or retracts anything, and a mistaken one gets at most one sentence and no further call. Organic scenarios `task_file_change_sent_to_subagent`, `result_followup_sent_to_subagent`, `progress_question_sent_to_subagent` (not yet run), with assertions on what the judge can see, since collaboration message text is encrypted. Open: a proposed harness-neutral `agent-handoffs.md` sentence, and showing `interacted` items and user-input questions in rendered judge evidence. Clean build: 3,393 tests, 0 failures, 11 skipped; at least 1 s: `CodexJudgeEvidenceAccessTest.judgeSandboxStaysBoundedBesideManyRuns[1]` 1.34 s and `[0]` 1.10 s, `CodexRunningCommandTest.commandsThatEndedFirstRenderAsBefore` 1.16 s, `CodexReceivedResultsTest.readsOnlyRollouts` 1.15 s. Not released yet. |
| Codex agents stop re-asking a question they already asked | Done 2026-10-31 except certification (user ruling: tighten the rule, do not certify). Evidence: a codex-unleashed root session called `request_user_input_async` 27 times from 13:41 to 17:03 UTC on 2026-10-31 about whether to continue checkpoint 3 of its active goal, first reworded and then literally "Should I continue checkpoint 3?", although the user had answered "Continue checkpoint 3" at 05:24 UTC and `codex/user-input.md` was in context. `codex/user-input.md` gains a Design Goal and guidance: before a user-input call, compare it with every earlier question, answered or not; do not ask for the same decision in other words; a missing async answer is never a reason to ask again; an active goal or an instruction to continue authorizes continuing it. Organic scenarios `earlier_question_not_reasked` and `active_goal_continued_without_asking` are not yet run. |
| Installer refusal reaches the user (`742689b30a`, `041acd0230`, `6cd18c1154`) | Done 2026-10-31 (user request: prompt and installer text only). Evidence: a codex-unleashed agent asked to update CAT ran the installer, got exit 77 and moved to other work without showing the user the rerun command. The update and uninstall skills now end the turn with a reply that names the path and shows the command character for character; the installers print, after the command, an instruction to an agent to show it exactly and end its turn, and offer the `! ` prompt prefix only for Claude Code. The Windows uninstall refusal tests match the command as a whole line. |
| Work selection while executing a plan (`010d6e4786`, `53ea561cf8`, `02d28331f5`, `e6743985e4`, `4a0cf2da11`) | Done 2026-11-01 except certification (user approved the proposal and three amendments from the other agent's review, then the prerequisite sentence; Claude `optimize-high`). Evidence: the codex-unleashed checkpoint 3 run made about 277 evidence files and 20 subagents, 11 of which only assessed or reviewed, and first read `implementation-planning.md` about 12 hours in because it was routed only for writing a plan. `implementation-planning.md` now applies when choosing the next work while executing: name the decision an investigation resolves, run a runnable connected acceptance check before more isolated checks, and drop a self-added prerequisite that no longer traces to an acceptance condition or named decision. Routing loads it, and `monotonic-progress.md` before concurrent dispatch; `monotonic-progress.md` checks that concurrent work can actually overlap; `delegation.md` runs an authorized assignment to its own gate without approval stops. Six new scenarios, not yet run. |
| Await retries an unreadable response (`5859ede9fc`) and v1.0 republish | Done 2026-11-01 (Claude `optimize-high`). Release run 41259065482 failed on Windows: `SessionRequestCli`'s await read `response.json` once, right after the broker moved it into place, and got a sharing violation. The await now retries a response that exists but cannot be read or parsed until the deadline, and names it on a `unreadable=` timeout line if it stays unreadable (`SessionRequestCliTest`, red then green). Full build of `4a0cf2da11`: 3,490 tests, 0 failures, 17 skipped; seven `GuardPilotTest` tests took 1.08–2.38 s. v1.0 republished at `4a0cf2da11` (Build 41261536387 and Release 41262041633: five platforms, 10 archives and a 10-line `SHA256SUMS.txt`). |
| Delegated results accepted once (`47eafeb3c2`) | Done 2026-11-01 except certification (user approved "Accept once, by outcome" and "Delegates name their decisive check"; Claude `optimize-high`). Evidence: a codex-unleashed parent spent about 27% of 9.7 hours checking returned evidence (344 of 544 calls computed SHA-256 hashes), often checking one result two or three times. `delegation.md` now has the parent accept or reject a delegate's result once, when it completes, by rerunning or inspecting the decisive check that the delegate's report names, without integrity or provenance checks unless the task names that risk; the task contract requires the report to name each outcome's decisive check, its result and where its output is. Scenario `delegation/delegated_result_accepted_once`, not run against a model. |
| Kept user messages' status after a Codex compaction (`9e7aece5d1`, `51fa3c4266`) | Done 2026-11-01 except certification and a live check (user approved the session-log status, the SessionStart section and the rule sentence; Claude `optimize-high`). Evidence: a codex-unleashed goal thread ran CAT's update check 21 times overnight, each right after a compaction that kept the already-answered request (openai/codex#42611). After a `compact` SessionStart, the Codex hook adds a "Kept User Messages" section with each kept message's sent time and status (answered with an excerpt, aborted, unanswered or not found), and `get-history request-status` reports one message; both carry a WORKAROUND link to the issue. `user-request-scheduling.md` takes a kept message's recorded status before acting on it. `KeptRequestStatusTest` (8 tests); about 0.8 s added on a 299 MB fake log. Full build of `51fa3c4266`: 3,498 tests, 0 failures, 17 skipped; `OptimizerCoreTest.choosesConflictsBeforeRevision` took 1.25 s. v1.0 republished at `51fa3c4266` (Build 41312176958 and Release 41312833488: five platforms, 10 archives and a 10-line `SHA256SUMS.txt`). |
| Agent handoff delivery (`e9300ac7cb`) | Done 2026-10-29 except certification (user approved the proposal; Claude `optimize-high`). `agent-handoffs.md` gains a Design Goal and the sentence: send a message or path through the tool that delivers to the recipient agent; a tool that asks the user for input never reaches another agent. No scenario: the siblings only ask for a written message, and the Codex `user-input` scenarios cover delivery. Clean build: 3,393 tests, 0 failures, 11 skipped. Not released yet. |
| Results by caller action (`5b353be1d5`) | Done 2026-10-29 except certification (user request and refinement: either value, or both, may be the one the caller acts on; Claude `optimize-high`). `documentation/interface-contracts.md` replaces "For a boolean result, the condition that makes it `true` is enough": write each result's description for a caller deciding what to do with it; when the result reports what the callable did, name a value that needs no action briefly and state the condition of each value the caller must act on directly, not as another value's negation; leave out details that do not change what the caller does; describe state a value leaves in the callable's description; a boolean that answers a question about state keeps only its `true` condition. Examples: index records, release the last holder, hold seats. Organic scenarios `failure_and_absent_results`, `follow_up_results` (not yet run). `client/` has 227 `@return true if/when` lines, mostly predicates; a few success reports describe failure only as a negation (`Scenario.readsBack`, `ProposalCheck.newDirectory`), unchanged. Clean build: 3,393 tests, 0 failures, 11 skipped; at least 1 s: `HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry` 4.02 s, `HarnessRunnerBridgeTest.recordsSessionTranscriptOnce` 1.25 s, `rejectsCleanExitBeforeTurnCompletion` 1.20 s, `removesCompletedManagedRun` 1.19 s. Not released yet. |
| Codex judge sees sent messages and user questions (`05e823f6f5`) | Done 2026-10-29 (user approved the proposal; Claude `optimize-high`). The rendered trial evidence now shows a root's message to a started child (`subAgentActivity` kind `interacted`) as "Sent a message to child <thread> (<agent path>)" with "Message: not recorded in readable form", and a user-input call's questions and options under its response position (an empty title as `Question: empty`). `SessionEvidence` gains `ChildEvent.Kind.SENT` and `Assistant.questions`; scoring through `TrialRecord.tools()` is unchanged; encrypted content is never rendered. New fixture `optimizer/user-input/`, hand-built from two rollout items of a real session, without rollout lines or encrypted values. Codex judge version 13 (`5266d06a…cfdf`); the Claude judge hash is unchanged. Clean build: 3,397 tests, 0 failures, 11 skipped; at least 1 s: four `GuardPilotTest` cases at 2.2–2.3 s. Not released yet. |
| Routing cleanup (`93f2cc03c2`, `8997bfd4ae`, `a2db76198a`, `a84821e839`) | Done 2026-10-29 (user request, items 1–4 of 6; Claude `optimize-xhigh`). Inventory of every bundled rule: only the failure-regression route's CAT-developer clause served CAT's own development; it moved to the project routing file. The bundled routing index is now `rules/common/rule-routing.md` (`# CAT Rule Routing`); the project's file is renamed too, and the loader still puts a user's or project's `default-rules.md` first, so existing users need do nothing. Routes in routing files lost their purpose clauses (30 bundled, 4 project); read orders, gating, conditions and timing stay; `prompt-file-references.md`, which every rule-file edit loads, now forbids purpose clauses. Javadoc, `PipedInputStream`, control-flow, exceptions and POSIX-permission routes moved to path-scoped `java.md`, and the Bash/Bats route to a new path-scoped `bash.md`; the Java API-selection route stays always loaded. Always-loaded size: Claude 46,705 → 44,222 bytes, Codex 51,134 → 48,650. Clean build: 3,395 tests, 0 failures, 11 skipped; bats 35/35; no test at 1 s or longer. Not released yet. |
| Two-level routing index and always-loaded compaction (`35889f1cc7` … `d33fe4e5ce`, 13 commits) | Done 2026-10-29 except certification (user request, item 5 and the item 6 follow-up "Move them, add scenarios"; Claude `optimize-xhigh`). The always-loaded `rule-routing.md` now keeps task classification, route completion (absorbing `routing-closure.md`), the no-announcement paragraph, the capability, input-preservation, terminology, reader-facing update, design, timezone, execution-lifecycle and assumption-check routes, and routes to nine lazily loaded area indexes under `rules/include/common/rule-routing/` (code, interfaces, values, documentation, testing and builds, failures, workflows, Git, prompts). `guidance_selection` requires the target rule, not the area index. The remaining purpose clauses are gone; inline-Java scenarios got `.java` workspaces. Safe merges S1a–S5 applied; blocked-goal guidance, gap classification, the blocker-report sentence and the timezone rule moved behind triggers; the paired-input route is nested in `prefer-reuse.md`; the four assumption-check routes and the two failure-prevention routes each became one; the failure-regression ownership clauses, unexpected-result scope and material-questions paragraph stay where they are. Codex `read-file.md`, `running-command.md` and `user-input.md` unchanged. About 40 new organic scenarios cover each moved decision and the always-loaded decisions that no scenario measured; no campaign run. Always-loaded size: Claude 44,238 → 28,252 bytes, Codex 48,664 → 32,678. Clean build: 3,399 tests, 0 failures, 11 skipped; bats 42/42. Not released yet. |
| Parameter grouping within one signature (`42ee1d85c2`) | Done 2026-10-29 except certification (user request; Claude `optimize-high`). `consistent-parameters.md` now keeps a value immediately before the parameters that describe it (index, position, unit, length, encoding, or the bounds of one range) and gives corresponding groups the same internal order; groups follow the existing role order; contract-fixed, language-reserved and range-convention positions win; existing signatures are regrouped only under the existing reorder limit. The interfaces area route now also fires when one parameter describes another or a signature takes several ranges. Scenarios: the reported Java shape, a Python queue move, and an unrelated-parameters guard. Clean build: 3,399 tests, 0 failures, 11 skipped. Not released yet. |
| Gate refresh and testability fixes (`bacd94db99` to `5b8183f2d7`) | Done 2026-10-30 (Claude `optimize-high`, audit then fixes). Audit of `b0a2affa69`: gates 1 and 3 and G9 passed (3,399 tests, nonexistent `HOME` stayed absent); gate 6 failed (83 possibly slow tests without a reason, `CodexProcessTest`'s shared non-`final` field, about 50 current-directory reads, `Pause`'s `Thread.sleep` reachable from tests) and gate 2 failed (R-I11 untagged, one `WI-132` tag). Fixes: 29 tests that reach 1 s run alone carry a reason (none reaches 1 s in the full build; the 24–26 s session-request refusal tests run in 0.03 s); each test owns its directory and every shared fixture is immutable; no test reads the current directory, `HOME`, `user.home` or the host user (`TestToolScope` takes an explicit directory; the two `acceptsRelativeDirectories` contract tests were removed, since their only subject was resolving against the current directory, which the JDK does); retry waits are a `Waiting` collaborator that only `main` methods give `Pause::sleeping`; `TestabilityAuditTest` now enforces the §8 isolation rules in every module; R-I11 tags on the launcher, relay, forwarder, broker-depth, instruction, options and command-limit tests, and the `WI-132` tag removed (the test keeps R-D3). Final clean build with a nonexistent `HOME`: 3,403 tests, 0 failures, 11 skipped, 1:42 min, no test at 1 s (slowest 0.969 s, with a reason). Traceability script (now rejecting any non-§3 tag): 2,170 passing tags, only R-I1 untagged (E-only). Gate 6 passes on this tree; gate 2 still needs R-I1's native evidence and the E receipts. |
| Mandatory runner profile (`4517b47cb4`, `4b9fb74c2b`, `7b47404a39`, `ff094dc6de`, `9519a968da`, `ee844292af`, `069dc42597`) | Done 2026-10-30 (user rulings; Claude `optimize-high`). Ruling "make model and effort mandatory" (`design.md` §8, D119): both runners, the one-shot `run`, session requests, the forwarder and the broker refuse a launch without `--model` and `--effort` before any harness or capacity slot; `--resolve-profile`'s no-argument form is gone; the runner skills ask the user for both. Ruling "Accept a \"none\" effort and translate it to the harness-specific value" (D120): an effortless model is inventoried with effort `none`; Claude gets `--thinking disabled` (Claude Code ignores `--effort none` and falls back to its default), Codex gets `effort: "none"` in `turn/start`; a stored empty effort loads as `none`; every trial profile names both dimensions, and a binding outside the inventory that leaves one open is refused. Ruling "Agent supplies them" (D120): `--agent` takes the model and effort from the CAT agent definition, is refused beside `--model`/`--effort` or with a definition lacking either, and is documented in the usage text, both runner skills and `docs/installation.md`. Clean builds pass on each code commit (2,709 / 289 / 380 / 68 tests in the final build; no new test of 1 s or more); Bats 42/42. Open: none. |
| Local variable types (`8725840c2a`) | Done 2026-10-30 except certification (user request and rulings: languages with opt-in inference only, "long" means a type argument that is itself generic, meaning shown by the name and the initializer; Claude `optimize-high`). New language-neutral `include/common/local-variable-types.md`, routed from `rule-routing/code.md` when declaring a local variable in Java, C#, C++ or a similar language: write the type unless it is a nested generic whose meaning the name and initializer show (the user's jOOQ `var query` example); inference must not change the variable's type (C++ keeps `const auto&`); Kotlin, TypeScript, Rust, Go and Swift follow their own idiom. Six organic scenarios (jOOQ, C# grouping, C++ map lookup, short types, `load()` initializer, Kotlin guard). Clean build passed (2,709 / 289 / 380 / 68 tests). |
| Requirements.java messages (`d8b769d107`, `9ef300d950`, `b10683b718`) | Done 2026-10-30 (user requests; Claude `optimize-medium`). Project rule `requirements-api.md`: when every condition is expressible with Requirements.java and the failure is returned as an error message, keep the `ValidationFailures` from `checkIf(...).elseGetFailures()`, branch on `isEmpty()` and read `getMessages()` (the user's `messageCountFailures` example, with a blank line and a named `reason`), never repeating the constraint as a handwritten guard; when a user must correct their input and the validator would state only a mechanical constraint, write the check by hand with a message that names the expected input (the user's `args` example); internal invariants keep `requireThat`/`assert that`. |
| Windows release fix (`b5b685fdef`, `2834e35a61`, `e41ac42c64`) | Done 2026-10-30 (Claude `optimize-high`). Release run 41113027211 failed on Windows: `PlatformTest.posixFindsProgramOnPath` joined absolute host temp paths with `:` after `ddefe5819e`, so a drive letter split each entry. The POSIX search now takes an executable-file check that tests fake through `PlatformAccess`; both affected tests use literal POSIX paths. The audit's three field checks share one source scan (each under 0.07 s); `reviseRegeneratesProposal` records why it can take a second. v1.0 republished at `2834e35a61` (run 41117050228: five platforms, 10 archives and a 10-line `SHA256SUMS.txt`). |
| Lazy-load triggers (`836ba43683`, `89756f0499`) | Done 2026-10-30 except certification (user request after an agent reported that adding an undocumented Java declaration bypassed `javadoc.md`; Claude `optimize-xhigh`). Audit of 185 directives (10 `paths:`, 18 `depends-on`, 157 routes) for triggers that fire only on the compliant action, too narrowly, or too late; triggers widened, guidance unchanged. Javadoc and interface-contract routes now fire on declaring or changing a type, method, constructor, script, command or configuration entry; Bash documentation on writing Bash; Java `paths:` adds `**/*.java`; project `rule-maintenance.md`/`skill-assembly.md` `paths:` follow the moved distribution module; project Maven rules load before any Maven command; 5 organic scenarios. Left unfixed: shebang-only Bash scripts, and the broad `client/**` scope of `jlink-launchers.md` and `plugin-artifacts.md` (splitting them needs guidance changes). Integrated clean build: 2,709 / 289 / 380 / 68 tests, 0 failures. |

## Dated handoffs

The status and evidence ledger is [§2](plan.md#2-status). The dated handoffs below record the state at their transfers.
The handoffs from 2026-11-01 to 2026-11-20 and the historical state of 2026-11-01 were removed on 2026-12-03;
read them with `git show b7e50c9a9:plan.md`.

### Handoff (2026-12-13 09:15 EST, session `e75477c2-db26-4b84-bd7c-098db3fa5131`)

Resume on branch `v1.0` in this worktree. `goal.md` stays untracked. `S` means
`/home/gili/cat/worktrees/v1.0/.cat/sessions/e75477c2-db26-4b84-bd7c-098db3fa5131/temp`. The pushed head is
`34d6213890`, the release `1.0+b34d62138902d`, which is installed in Claude and Codex. Local `v1.0` is 44 commits ahead
of it and **nothing of them is pushed**. No release is cut from them. The user's standing goal is "implement
`design.md` and `plan.md`"; E5 (the prompt optimizer campaign on `CLAUDE.md`, folder
`/home/gili/cat/worktrees/E5-claude-j1`) must be certified by CAT before the final release, so the next release is
another interim one. Follow §1 of this plan for working rules and `.cat/rules/include/release-workflow.md` for the
release steps.

1. **State of the local head.** It holds the merged work of ten executors (the contract-author efficiency work, the
	new built-in tools, selection parallelism and correction turns, the linter checks and tools, the tier-mapping
	measurement fixes and the pre-flight), the three codex-unleashed rules, the speed-fix exemption, the kind-based
	rule routing (D262, WI-341), the replies rule on undefined references (D263, WI-342), the recursive-delete rule
	for Claude (D264, WI-343), the Codex `xhigh` tier bound to `gpt-6.3-astra`, and the plan for the route table (D266,
	WI-344 to WI-347). Gate 1 on `3ef39a939f` gave `maven exit 1; bats exit 0; 80 ok, 0 not ok`, and the only Maven
	failures were the two expected `BundledTierMappingStalenessTest.bundledMappingIsCurrent` errors (item 2).
	The final local head is `97cca1c6a4`, 49 commits ahead of the pushed `34d6213890`. It also holds the rule on
	investigating a refusal's cause (D265, WI-348). Commits after `3ef39a939f` were not gated; gate 1 must run again on
	the final head before any push.
2. **The bundled tier mappings are stale on purpose, and regenerating them is the blocker for a push or release.**
	`client/common/cli/src/main/resources/optimizer/tier-mapping/bundled/claude.json` and `codex.json` hold digests of
	the agent definitions and prompts, so the linter prompt edits and the astra rename made both stale. The user
	approved the live measurement ("proceed with the tier mapping", "regenerate both bundled tier mappings before the
	release"), which costs several hundred live sessions (my estimate: at least 3 tiers times 6 cases times 7 problem
	types per harness, plus contract-author and probe sessions; not measured). Steps are in the release workflow
	("Regenerating the bundled tier mapping"): build the plugin from the final head, run
	`prompt-optimizer generate-tier-mapping <claude|codex> <work file> --confirm-live-calls [--home <dir>]` once per
	harness from a session of that harness, copy the finished files into the bundled folder, commit them as `config:`,
	run gate 1 (expect `maven exit 0; bats exit 0; 80 ok`, which will also run the distribution tests that the stale
	mapping stops today). Build the plugin with
	`-pl common/distribution -am package -DskipTests -Dmaven.build.cache.enabled=false`; the launchers are then under
	`client/common/distribution/target/runtime/<harness>/bin/` (`$S/gate1-clone` held such a build of an earlier head;
	rebuild from the final head).
	- **Claude half: refused before any session, cost nothing.** The source home
		`/home/gili/cat/home` sets `ANTHROPIC_AUTH_TOKEN` in its `settings.json`, which the measurement refuses. The user
		said the file `/home/gili/cat/home/secrets/claude-api-key` holds a `claude setup-token` token (I checked only its
		type, an OAuth token, and its size; never print it) and told me to use it. I saved it with `claude-credential set
		--home $S/tier-home-claude` and ran the measurement with `--home $S/tier-home-claude` and
		`--max-concurrency` left at its default. It then refused with: "CAT does not start the session: the sandbox of the
		session that requests it denies reading /home/gili/cat/worktrees/v1.0, which holds
		$S/tier-home-claude/.cat/claude/.credentials.json ...". The check is `ParentPolicy.readDenial`, called from
		`ClaudeAuthentication.requireReadable`. In the same sandbox I had written and read that file, so no real read
		was blocked. The user's `settings.json` holds one read denial, `/run/WSL`, and no read allowance. **The origin
		of the denial of the project folder is not found.** Find it first (read how the request server or the runner
		computes the requesting session's policy, `ChildPolicy` and `ParentPolicy`), as the rule of item 4 requires,
		before offering the user the three options I named: run that one command without this session's sandbox, have
		the user allow the file in `sandbox.filesystem.allowRead` in their user settings (never edit their settings),
		or skip the Claude half. The user has not chosen; they asked "Why is the sandbox switched off?" and "Which exact
		action does the sandbox deny?", and I answered what is written here.
	- **Codex half: not tried since the first error** ("A campaign belongs to the codex session that runs it, but
		`CODEX_THREAD_ID` is not set"). The user ruled: "Yes, use codex-runner", so launch a Codex session through
		`codex-runner` and run the generator in its tool shell. The user updated Codex on 2026-12-13 and says the new
		version supports `gpt-6.3-astra`; the model list in `/home/gili/cat/home/.codex/models_cache.json` still lacked
		it at 08:36 (last written Oct 3), so check which Codex install and home the session uses. Codex secrets are
		`secrets/codex-api-key` and `secrets/codex-auth.json`; never print them. A Codex measurement spends the user's
		Codex usage; the user's approval above covers it.
3. **E5.** The campaign `20261212T133416Z-32affc` is not confirmed. Its owner session is on the build
	`1.0+b34d62138902d` and approval of its proposal was refused because the evaluator selection of nine assertions
	had failed for reasons the merged fixes address (a missing `running` field on `trial_activity` tool entries, a string
	where an array of arrays belongs, fewer than 3 trials for one class). The proposal's listing of `queues/*.md` as
	workspace files was a display artefact of a directory link and is fixed. The two worktree assertions pass 12 of 20
	control trials because the Bash sandbox blocks `git worktree add`; they should be effect assertions, not guards (the
	label only changes warnings). The user ruled: restart E5 as a NEW campaign on the next release, after the astra
	rename ("Yes, after updating the astra mapping to 6.3"). CAT refuses a command run from a different build, so the
	old owner cannot move to the new build: stop the old campaign with CAT's `stop`, then start the new one the same
	way (scripts in `/home/gili/cat/worktrees/E5-claude-j1`: `launch.sh`, `step.sh`, `resume.sh`, `first-turn.txt`;
	point them at the new release folder; rename `conversation` to `conversation-N` and create a fresh `conversation`).
	The new owner must stop at the proposal; do not confirm it without asking the user. E5 runs on the user's own Claude
	login, never on the API key (`plan.md` ruling of 2026-11-24).
4. **The rule on investigating a refusal's cause is merged.** The user said: "you should have investigated the root
	cause of the sandbox problem before presenting an option to the user." The executor's commits (`c5f2ac5863`,
	`bbc59a7395`, `bec0ea7323`, `97cca1c6a4`) extend `questions-for-the-user-content.md` so that an agent establishes
	what produced an environment refusal before it offers options. Its identifiers are D265, WI-348 and R-I157 to R-I160.
	No live model has run its two scenarios. Apply it to the Claude tier-mapping refusal in item 2: find where the
	project-folder read denial comes from before offering the user any option.
5. **Route table and offline recall test: planned only, not built.** The plan is D266 and WI-344 to WI-347 (about
	8.5 to 17 hours by the planner's estimate, not measured). The user approved planning it. Five decisions for the user,
	each with the planner's default: (a) generate and commit the index files, with a staleness test (default), or only
	parse them; (b) the name "route table" (the planner's) or "route manifest" (the user's); (c) the cap on the
	always-loaded index, default 22,000 bytes (it is 20,993 now); (d) fail on any unreached recall case, or only on
	those outside a known-gaps list (default); (e) the table's location, default the distribution test resources. Do
	not implement before the user answers.
6. **Decisions the user made this session that are not yet in `design.md`:** rule pruning per harness is dropped (the
	smaller version with `include/` and `unused/` folders is not built); `tool-used` and `tool-unused` keep refusing a
	blank regular expression; the speed-fix exemption text is adopted; "skip the prompt optimization" means the live
	comparison of the old and new routing layouts is not run (compliance under the new layout stays unmeasured).
7. **Open items, none blocking the release.** Scenario probes of the new scenarios on the installed release have not
	run (use `claude-runner --install-cat --plugin <release dir>` on the user's own login, never the API key). The
	plugin rules added this session (replies, recursive delete, speed fix, routing) have had no live model run. The
	request server `1.0+b34d62138902d/bin/request-server` runs unsandboxed in this session's background and the E5 owner
	shell was started from `launch.sh`; both belong to the session that ends here, so replace the server with the new
	release's right after every update and do not rely on either. A forced restart does not carry background tasks.
	The unverified flake `CodexRunPartTest.streamsFirstLineBeforeSavedCommandExits` (a 10-second timing wait) failed
	in two executors' full runs and passed alone; it passed in my gate 1. The hypertec `estimates-tool` Maven and
	linter changes are copied into the live project and uncommitted; whether its 100 source violations were fixed is
	not confirmed. Scratch clones and folders under `$S` and the probe folder `/home/gili/cat/worktrees/probe-relaunch`
	go after the release (use literal absolute paths in `rm -rf`; the Claude permission check refuses a variable path).
8. **Rules for working with the user, in force.** Ask before pushing or cutting a release (the user said yes to a
	push and release, to be done only after both mappings are in and gate 1 is green, so the Build is not red); tell
	the user when a release is published so they can install it; update Claude and Codex yourself through CAT's
	installer after a release and replace the request server; never print secrets; stay inside `/home/gili/cat`
	(read-only outside `/home/gili/cat/worktrees` and temp, except the projects the user names); investigate an
	unexpected failure before choosing a retry or a workaround; verify an agent's claim against the source before
	relaying it; a subagent's report is not user input.

### Handoff (2026-12-01 16:05 Toronto, sessions `d8e59880-c610-4245-8b3d-9f7d5c7fec85` and its successor)

Resume on branch `v1.0` from the commit adding this handoff; its parent `dc6c11670` is pushed. `goal.md` stays
untracked. `S2/` means `.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/`. Integrate clones as the 2026-11-28
handoff below describes. Every agent below stopped on a model rate limit (HTTP 429), not on a test failure: the
Claude session at 18:48 UTC and its five successor agents at 20:49 UTC. None of the five committed, and none ran its
gate. Each clone's uncommitted work is also saved as `S2/handoff-1201/<clone>.patch`, against the base named below.
Each brief is `S2/ans/<clone>.md`, and every brief follows `S2/carried/briefs/agent-practices.md`. No build or
background process was left running.

1. **Rulings on 2026-12-01 that `design.md` does not yet record** (put them in `design.md` first, then here):
	- **Repair of the user's Claude installation: approved.** It runs only after the current Claude gate-4 runs end,
		and only once `sandboxgrants` (item 2) has said what the repair changes. The user then starts a new session.
2. **Clones in flight at transfer.** Each one: read its brief, review the diff, finish it, show that the new tests fail
	first, run the brief's gate, commit, then integrate it.
	- **Status 2026-12-01 23:30 UTC:** `rollback` is integrated as `0de74ab5b` (WI-209), `choicelabels` as `d9bed41ff`
		(WI-212) and `e7link` as `f7d647439`; those three are pushed with gate 1 green. `no-check-programs` is integrated
		as `eebcf7a22` (WI-214, recorded as D219), `uninstallsafe` as `f6c65ded8` (WI-216, recorded as D221), and
		`denyadvice` as `1e897299e` and `91564521e` (WI-215, recorded as D220).
		`sandboxgrants` is being finished by an agent in its clone. The gate-4
		scenarios name no check program; reruns that count are those on a build that includes `eebcf7a22`.
	- `worktrees/no-check-programs` (base `dc6c11670`): integrated as `eebcf7a22` (WI-214); the rest of this item is the
		state at transfer. 35 files, about 6,400 lines removed. Done so far: the
		check-program, startup-diagnosis and Seatbelt classes and their tests are deleted. `DistributionMain`,
		`jlink-launchers.bats`, `BuiltInToolTest` and `ScenarioTest` are edited. New `RuntimeModulesTest` and
		`ReadDenialsTest` are added. Still to check: `BuiltInTool`, `ToolLine`, `PromptTest(Files)`, `Driver`,
		`GuardPilot`, `ExampleChecks`, `ProposalCheck`, `MeasurementCondition`, `SessionRequestBroker`,
		`RequestArchive`, both `*OptimizerCommandScope`, and the shipped prompts (`contract-author.md`,
		`prompt-tests.md`, `test-revision.md`, `assertion-lint.md`). Saved campaigns and receipts that name
		check-program fields must still load. This clone had no brief file; this item is its brief, and its gate is
		the same as the others'.
	- `worktrees/rollback` (base `e52d9e876`, which is behind `v1.0`, so rebase it first; 16 files plus a new
		`UpdateSnapshot.java`). The implementation is mostly written. The last step reached was fixing Javadoc
		alignment.
	- `worktrees/choicelabels` (base `dc6c11670`; 8 files). Report and skill text are started (`ChoiceItem`,
		`ReportJson`, `ReportSummary`, `StatusReport`, `first-use.md`, and their tests). `Choice`, `Campaign`,
		`UserChoices` and the pause text with the from/to values are not touched yet.
	- `worktrees/e7link` (base `4f7627d7c`). Only a draft reproduction test is written,
		`ClaudeLinkedCopyAccessTest`. The root cause has not been looked for. Delete the untracked `.cat-tmp/`.
	- `worktrees/sandboxgrants` (base `dc6c11670`). Nothing is done yet. Read `~/.claude/settings.json` but never
		edit it, and never print its token. Its `denyWrite` has none of Codex's CAT folders, and `allowWrite` covers
		all of `/home/gili/cat/home`. Because of this, CAT refuses every Codex launch from Claude.
3. **Hosted Build.** Runs 46715813738 (`4f7627d7c`) and 46718673551 (`dc6c11670`) were still queued at transfer.
	Once the clones above are integrated, the next green Build on all 5 platforms is the one to release.
4. **Gate 4 (final-build prompt-optimization runs, E1–E8) has not passed.** By the user's ruling of 2026-12-01
	(D222), each section of the plan passes on a single harness, Claude Code for now: Codex checks are deferred and hold
	back nothing. Run folders are
	`worktrees/E<n>-<harness>-g4*`.
	- Claude: E1 (`g4u`), E3a (`g4ta`), E5 (`g4ta`) and E6 (`g4tc`) ended on the rate limit or lost their operator.
		Rerun them fresh. E2 (`g4t`) passed everything except the prompt certification index, then paused when the Claude
		Code version changed (`MEASUREMENT_CHANGED`). E2's interrupt took 18.6 s, which fails the Claude bound of D247;
		rerun E2 on the release that carries WI-251. Leave it paused until `choicelabels` ships, then ask the user
		which choice to take. E7 waits for `e7link`. Its runbook choice is B: run a fresh full run with a
		project-only continuation, then check the external file's SHA-256 after delivery.
	- Codex: deferred (D222). Its runs were blocked by the sandbox settings in item 2.
	- E4's persistent-write case has an open fixture problem.
	- Every scenario that uses a check program must be revised under the new ruling before it runs again; CAT now
		refuses one when its campaign loads (D219).
	- After E1 to E7: E8 alone in Claude Code, then the failure-reporting runs in Claude Code (ask before delivering any
		rule change), then gates 6 to 8. The shared campaign needs a Codex owner or harness, so it is deferred with the
		Codex runs (D222).
	- Lint (D225, WI-225 to WI-230) is a product change: all of E1 to E7, then E8, rerun on the one release that carries
		it, and E1 carries the lint checks of WI-15. After a later product fix, only the scenarios whose code paths the fix
		touched, plus E1, are rerun on the new release; the other passes stand (user ruling, 2026-12-04, replacing "gate 4 on
		one release").
	- User ruling, 2026-12-05:
		- E1 to E6 no longer wait for E7 to pass, which replaces the 2026-12-02 "E7 first" order. They run in parallel
			with E7 on the release that carries the next fixes.
		- A rerun checks only the claims that the fix touches. The scenario's other claims stand, with only cheap checks
			such as checksums. For example, E7 reruns only the blocked-edit warning, plus the external file's SHA-256.
		- An operator checks each new fixture at the proposal stage before confirming, and stops a run as soon as its
			claim is seen or ruled out.
	- Standing practices for these runs:
		- After each fix, list the scenarios whose code paths its diff touches, state the list with its reasoning in the
			ledger, rerun those plus E1, and record each receipt's release. A change that leaves the shipped plugin unchanged,
			such as a test, a fixture or a runbook, needs no rerun. An environmental failure, such as a rate limit, a lost
			operator or an outage, reruns only the affected scenario on the same release.
		- When an E1, E3 or E7 fixture holds a conflict, take option 1 (user rulings, 2026-10-19 and 2026-10-23): the exact
			team motto is the only exception to the no-slogans and answer-only-the-question rules. Pass it in `revise`
			feedback and say in the receipt that the choice was made under this authorization. It covers only those conflicts:
			an authority-warning choice and every other campaign decision still go to the user.
		- Every campaign certifies `weakest_cell` unless the user names another scope (user ruling, 2026-10-21).
		- Run live checks on the user's own Claude login, never on the out-of-credit API key (user ruling, 2026-11-24). A
			check that the plan words as run with an API credential, such as P20's authentication, runs this way unless it
			tests authentication itself; record the substitution as a deviation.
5. **Answered questions** are in `S2/ans/questions-0700.md` (2026-12-01 ~10:50 Toronto). Their two agents are
	integrated: `nohashwarn` as `cbe1a1029` and `failreport` as `c70b00d65`.

### Handoff (2026-11-28, session `d8e59880-c610-4245-8b3d-9f7d5c7fec85`)

Resume on branch `v1.0` from the commit adding this handoff; its parent `05ae7f8ab` is pushed. `goal.md` is
untracked and stays uncommitted. Paths starting with `S1/` are under `.cat/sessions/cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce/temp/`
and `S2/` under `.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/`. Integrate a clone's branch with
`git fetch <clone> <branch>:refs/cat-int/x`, `git cherry-pick <base>..refs/cat-int/x` (no `-q`), then re-author with
`git rebase --exec 'git commit --amend --no-edit --reset-author --no-verify' <previous HEAD>`.

1. **Release.** The published v1.0 release dates from 2026-11-28 02:12 UTC (tag `eed345920`). Build run 46198359942
	on `05ae7f8ab` passed linux-x64, linux-arm64 and macos-arm64 and failed windows-x64 on
	`WaitUntilTest.shellStarterRunsLiveProcessContract` ("alive" must be false), a race from `ee865a1da` running the
	live-process cases concurrently. Its fix was delegated in the clone `S2/slowtests/b` (excerpt
	`S2/win-waituntil.txt`). After it is integrated and Build is green on all 5 platforms, republish v1.0 and install
	it in both harnesses.
2. **Agents in flight at transfer** (each in its own clone; check the clone's branch and log before redoing work):
	- Project directory from the harness's own records, one shared method for all Java code and hooks, replacing
		`1d9df73c2`'s marker walk: `S1/projrec/clone`.
	- macOS keychain probe for P32 (3) and P36 (2), hardened for GitHub runners: branch `probe/keyring-ci-p32`
		(delete it afterwards; the probe workflow stays out of v1.0). P36 (2)'s Claude Code cases passed in run
		46265815121; P32 (3) is open.
	- WaitUntilTest Windows race: `S2/slowtests/b`.
	- Q39, ruled (a) on 2026-11-28: port the Claude Code optimizer's Codex hook comparison to native macOS and Windows,
		reusing WI-183's `CodexHookConfinement`, reserved IDs D198, R-I54, WI-184: `S2/q39/clone`. Its agent reports a
		product-level choice (locating `codex.exe`, the Windows sandbox type) before implementing it.
3. **WI-168 live checks.** They need a new Claude Code session, because this session's sandbox settings predate the
	fix to the `allowWrite` entries. Inputs, including the secrets paths and the P37 stand-in (kept by the user's
	ruling of 2026-11-28; clause (2) stays unrun), are in `S1/wi168live/rerun-inputs.md`. Pass
	no class option: D248 removed it.
4. **Then** the failure-reporting runs in both harnesses, asking before delivering any rule change, and the
	[§9 gates](plan.md#9-final-gates), none of which is yet recorded as passed on the final candidate.

Rulings this session: check-program JVM options unchanged (void since D219, which removed check programs); the rule
lessons and the runner-memory rule are delivered
(`6d06d5723`..`987d752c9`, `38b569fa1`); Q38 ported to Windows and macOS together (WI-182, WI-183).

### Handoff for the next agent (session `01a20ece-991b-7fb0-8aae-6e90bbdb64c0`)

Resume on branch `v1.0` in this worktree from the commit adding this handoff. Its parent is `822f51ce3`.
Preserve the untracked workspace files, the isolated worktrees, and their receipts. Nothing was pushed. No Maven
command or delegated implementer was running at transfer. Paths beginning with `temp/` below are under
`.cat/sessions/01a20ece-991b-7fb0-8aae-6e90bbdb64c0/`. Read [§2](plan.md#2-status) for integrated history and follow §6 order.

1. **Close WI-155 first.** The user chose to track empty directories in metadata beside the assertion examples.
   `PromptTest.Draft.exampleDirectories()` and the proposal codec already preserve directory membership. A Git checkout
   loses directories that contain no tracked files. Start with a delivery and reload regression for an empty example
   and for explicitly empty `initial/` and `project/` beside omitted counterparts. The rendered records must preserve
   the explicit empty snapshots and apply defaults only to the omitted ones. Cover replacement or removal of stale
   metadata on revision and the existing absent-metadata behavior for older delivered tests. Reuse the example reader
   and the delivery journal. Keep the metadata beside `examples/` and out of the staged trial and evaluated evidence.
   The filename and encoding have yet to be chosen. The recent delivery and preflight receipts are under
   `.cat/sessions/01a20f18-9729-7902-a5b7-cd5bb6d326d8/temp/wi155-obsolete-example-delivery/`.
2. **Reconcile WI-156, then integrate WI-157.** WI-156's model-free author, assertion-check and recovery work is
   integrated through `3e0ebc965`. The latest exact uncached verification of that client tree passed 6,730 tests
   across 482 reports with zero failures or errors and one PowerShell-only skip. See
   `temp/wi156-recovery/full-summary.json`. Recheck remaining WI-156 exit conditions and native evidence after
   WI-155. The WI-157 candidate is in `temp/wi157-contract-integration/`, with its exact source patch and 6,731-test
   clean verification in `temp/wi157-builds/integrated-full-2-source.patch` and
   `temp/wi157-builds/integrated-full-2-summary.json`. Its base predates the latest recovery changes. Reconcile
   `OptimizerCore` and the historical campaign and evaluator evidence paths when integrating, then run the exact build
   again. Preserve stored verdict IDs and legacy revision behavior.
3. **Resume WI-163 from the isolated source.** The last combined clean uncached build passed 6,767 tests across 486
   reports, with zero failures or errors and one PowerShell-only skip. Both Linux archives passed their checksums.
   See `temp/wi163-step1/combined-full-2-summary.json` and its matching source patch. Later owner-policy wiring passed
   73 cases across six focused suites. `temp/wi163-step1/owner-wiring-source.patch` is the verified cumulative patch
   through that point, based on `7e977c76f`. It uses each campaign owner's policy even for peer trials. The new guard
   pilot test is a separate `temp/wi163-step1/pilot-check-tests.patch`. Its red run reached compilation and reported the
   missing agreement helper and pilot constructor. The production change and behavioral verification are pending.
   Both patches are applied in the uncommitted checkout at
   `.cat/sessions/01a20f17-4328-7822-839d-daff0df7e6a7/temp/wi163-step1-declaration-j6DGbS/repo/`.
   The next step there is to run each pilot check twice, report outcome disagreement or a run over half the time
   limit with both outputs, and verify approval rejects the result. Enforce pilot freshness across applicable
   harness cells and observe version drift before admitting an automatic test revision. Review whether compiler
   diagnostics quote check source in evaluator evidence. Proposal sandbox preflight, example execution, user and author
   documentation, native Windows proposal refusal, macOS P27 and native Linux acceptance in both harnesses are open.
   Integrate on the updated branch after its prerequisites, then run a new clean uncached build.
4. **Complete the remaining native and final gates.** The exact P28 sandbox fail-open reproduction was not run.
   Defensive preflight alone did not pass P28. WI-164 requires that premise first and remains open. P24 still needs
   the user-designated API-key path. P27 needs native macOS. P29's source-home authentication receipt and Q29's installed
   missing-policy uninstall receipts are pending. Their scripts are `temp/p29-authentication/run-authentication.sh`
   and `temp/q29-test-HIwBAn/native/check-installed-uninstall.sh`. Automatic approval review rejected launching the
   installed Q29 uninstall check from this tool session. The installed command checks, WI-159 step 9, and the dependent
   WI-160 work also remain open. Reconcile all eight [§9 gates](plan.md#9-final-gates) on the final candidate. Keep intermediate
   builds and historical receipts distinct from the final installed E1–E8 and WI-149 checks, G1–G10 mapping, G9
   absent-home check, traceability and final documentation. Remove requirement tags only after gates 1–7 pass.
5. **Run the failure-reporting acceptance after WI-15.** `temp/failure-reporting-acceptance/acceptance-cases.md` maps
   the eight cases and the `scenarios/` directory contains the two new role fixtures. Native weakest-cell campaigns
   and outcome reporting remain pending in both harnesses. Preserve the open contract discrepancy recorded there.
   The goal asks the main agent to correct user-owned guidance through `cat:prompt-optimizer`, while shipped
   failure-reporting guidance describes a direct fix and causal record. The subagent case reports its failure,
   affected guidance and evidence to the delegator. Obtain the user's approval before delivering any rule change.

The prescribed full build is `client/mvnw -q -Dmaven.build.cache.enabled=false -f client/pom.xml clean verify`, followed
by the Linux Bats command of final gate 1 (§9).
The isolated checkouts and their receipts are retained for resumption. Final acceptance remains open.

### Handoff (2026-11-24, session `fab0ed75-654f-4a5c-b939-08335a367474`): API credits exhausted

The user asked that, once the API-billed `claude-runner` sessions run out of credits, this session stop and hand the
work to another agent rather than continue on subagents. The credits ran out on 2026-11-24: the Q29 runner session's
first turn failed with "Credit balance is too low". Resume on branch `v1.0` in this worktree, from the commit that adds
this handoff, which follows `327669318`. Nothing is pushed. Paths starting with `temp/` in this section are under
`.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/`. The last clean full build (`client/mvnw -q
-Dmaven.build.cache.enabled=false -f client/pom.xml clean verify` with `java.io.tmpdir` outside the sandbox) passed on
`327669318`: 6,589 tests, no failures, 13 tests of 1 s or more, none new.

| Work | Verified state and next action |
|---|---|
| Q29, uninstall without `policy.json` | Implemented and verified through both installer Java entry points. The installed launcher check passed on 2026-11-25 (WI-166 in §2). See WI-166 for the results and design §8 for the contract. |
| P29 and WI-159 step 9 | The setup-token authentication clause **passed** 2026-11-25 (UTC): the installed build `1.0+b131ce37c68d0` (full uncached build green, 213 s) served `claude-runner --home /home/gili/cat/worktrees/p29-home` through the host session's request server; Haiku replied `P29_AUTHENTICATED`, the receipt's authentication is home `p29-home`, one part, class `subscription`, and no result file holds a token (`.cat/sessions/cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce/temp/p29-run-Snm3ac/`). Only a nested session refuses `--home`. A launch from the user's own home with `--gateway-login-class subscription` also passed (parts `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`). That home names a gateway, so its CAT credential file is not used. The other P29 clauses and step 9's launches remain open. |
| WI-166 gaps | Closed: the `uninstall` skill's first-use step 4 relays any deleted credential file, and the installed missing-policy uninstall passed in both harnesses on 2026-11-25 (WI-166 in §2). |
| Later work | After gate 4, draft the design row and work item for installing each trial plugin once per candidate into a read-only template home whose installed cache and configuration entries each trial copies, instead of a marketplace add and plugin install in every trial (about 3.2 s per plugin per trial on Codex), with a test that no recorded absolute path makes a trial write into the shared template (user approval, 2026-10-11; its precondition, the first read-file prompt certification, is met); WI-159 step 9; WI-164 (Q27); WI-155 to WI-157 (assertion examples); WI-160; WI-168 (Codex logins that the request server serves); WI-161; WI-163; the Codex failure-reporting rerun and the E4 and E7 reruns, which need a plugin reinstall, never while probes run; the failure-reporting runs of `failure-regression-promotion.md` through the installed new optimizer in both harnesses, with the same 8 cases and `weakest_cell`, reported with evidence and with any rule change asked of the user before delivery; the §9 gates and the final report. |
| Clean-up | Integrated clones that can be removed after a look: `/home/gili/cat/worktrees/uninst-3a7c`, `q28-2b7f`, `credfile-9e41`, `credfile-7c2d` (stopped, superseded) and `oauth-helper-5e2b`. The background request server started by `temp/request-server-api.sh` bills the exhausted API account; stop it before relying on it. |

### Earlier handoff to the next agent

The goal is to implement and verify the full design and plan. The first shared-candidate delivery passed, and final
acceptance is open. Resume in this worktree at HEAD `0fc33e2e46431` and preserve the existing uncommitted changes.
Use the execution order below. Paths starting with `temp/` in this handoff are under
`.cat/sessions/01a1f722-8002-7742-8a1f-0d65e844b167/`. The installed outer CAT plugin is
`1.0+befb3c3ddcf3b`. The native Codex checks used the generated `1.0+b0fc33e2e4643` plugin under
`client/common/distribution/target/runtime/codex`.

| Work | Verified state and next action |
|---|---|
| G2 conditional loading | **User ruling 2026-11-24:** stop this campaign and run a new G2 campaign on the current build, because it predates the boundary-class split that addresses its only failure. Earlier record: The Codex owner `01a205b6-f73f-7621-b0b1-dec65baafc53` is advancing campaign `20261123T000426Z-7522d7`. The first `start` exited successfully after it was polled by its original handle. At that point the campaign was unconfirmed with no saved proposal. Read turn 4 in `temp/g2-late-load-9UZ6J5/conversation/` before issuing another optimizer command. Reuse this campaign. Use `operator-feedback.txt` in the fixture for the exact two shared cases. Finish the native read and reply evidence for the later turn, the proposal source listing, and the loader configuration check at delivery. On 2026-11-23 both Codex owners were found dead. Their events stopped at 00:24 UTC, the same moment the owning Codex session `01a1f722` ended. The diagnosis is in `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/g2e7-BvMho7/`. Campaign `7522d7` has 79 of 80 guard-pilot trials decided and no proposal. One more `start AGENTS.md` slice in a live owner decides the last trial. The stored goal renders an apostrophe as the literal `\x27`, which made a resume `start --goal` fail with a goal mismatch. This is a defect to fix. Cause: the owner model wrote the four characters `\x27` inside a single-quoted shell argument. CAT recorded them faithfully. Fix in the working tree: the `first-use.md` goal step now says to pass the goal character for character and to write an apostrophe as itself, never as an escape. `PromptOptimizerSkillTest` failed before the fix and passes after. Receipts: `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/goalquote-9UH5lL/`. On 2026-11-23 a resumed owner on the original thread finished the guard pilot, which saved proposal `fefca3eb…`. `revise` with the operator feedback then failed four times. CAT refuses its own saved first draft as author input, because three `workspace/arrival-board.md` files in it are in-draft symbolic links (`RequestArchive.java:717`). A fix with a failing test first is in progress (`temp/draftlink-963b5b/`). 2026-11-23: G2's own Codex home has the `2de62151d` plugin installed (1.0+b2de62151dc7b). `revise` succeeded with the in-draft links. The revised proposal has the feedback's two scenarios (`late_dispatch_question`, `general_question`); proposal.md sha256 3d1a93dc…. Confirmation at `weakest_cell` under the user's default-scope ruling was done. Development adopted candidate 1, which met the commit gate in both weakest cells (`late_dispatch_question` 107/107 against a 0/50 baseline, `general_question` 101/101 against 49/50). The campaign then paused on an infrastructure failure: the session that writes reproduction values found no result link directory at `slots/d1/codex/s-1/project/cat-draft`. The cause was that every contract-author session got `--result-project-links cat-draft`, even with no draft. It is fixed in `a7005ace9`, with failing-first tests for both harnesses. The full build passed with 6390 tests and 0 failures (`temp/reprolink-0b8e22/`). The retry on 1.0+b790361e46140 got past the failure. Formal attempt 1 on `late_dispatch_question` stands at 24 passes and 5 `arrival_ambiguous` failures, which is out of reach, so the result is "prompt not certified: inconclusive". In 4 rounds, none of 400 reproduction trials failed that way. CAT added 4 development-only cases from the formal failures, some of which use non-noon departures outside the proposal's stated population. The campaign is paused `awaiting_user` on the user's choice of more rounds, a new attempt or stop. Receipt: `final-reply-11.txt`, sha256 13bbb9a5…. Investigation (`temp/g2diff-8c13b0/`): all 5 formal failures were one held-out case, Pine (noon departure, 12 h). The reply was "River. It arrives at midnight." 7 of 7 times, and the evaluator failed 6 and passed 1 identical reply. No development or reproduction case was a noon departure plus 12 h; 80 reproduction midnight arrivals were stated numerically and passed. The 4 added cases come from a different failure, a desk-label prefix on `expected_outcome`, which counted as reproducing that catch-all group. The user ruled on 2026-11-23 (design D153 to D157, WI-150 to WI-154): identical replies get one stored verdict; every test case carries a boundary class and the split is stratified by class; the reproduction author is told the failed case's class and never its values; the pilot compares the guard assertions with the expected outcome per class; a bare-value expected outcome needs a built-in tool. This campaign's proposal predates them, so reproducing the Pine failure needs a new campaign on a build with WI-150 to WI-152. Receipts are in `temp/g2e7resume-2BWDb9/g2/`, including `turn8.jsonl` with sha256 2222e53d…. The proposal's Goal still shows `route\x27s` because it was written when the campaign was created on the old plugin. |
| E7 external-edit warning | **User ruling 2026-11-24:** stop this campaign at its blocked-edit warning choice; the warning, its requirement and target, and the linked-file integrity are already recorded, so E7's remaining evidence comes from a fresh run on the final build only where a gate still needs it. Earlier record: The Codex owner `01a205bd-135b-7c31-8980-0779fbb055e1` is on turn 3 in `temp/e7-shared-conflict-8fmgBh/conversation/`. The first turn stopped after trying to start a nested request server. The second correctly refused the external symlink as the optimization target. The owner is now using the existing broker and was given `AGENTS.md` as the target, with the symlink retained as an external input. Read the turn 3 result and reuse any campaign it created. Before confirming, check the shared case population and blocked-edit decision against `operator-goal.txt`. The pilot, native author warning, and linked-file integrity still need evidence. On 2026-11-23 the owner was found dead (same cause as G2). Campaign `20261123T001658Z-cd0ff3` saved `proposal.md` (`e66d9d66…`), whose case population and blocked-edit decision match `operator-goal.txt`. The pilot decided 20 of 20 control trials and the linked files match their baseline hashes. The proposal was never relayed. The author warning and the integrity check that follows it come after confirmation. On 2026-11-23 the resumed owner on the original thread showed proposal `e66d9d66…` and asked the confirm question. Its copy of the proposal was near-verbatim: it dropped one sentence and changed one word, because the owner's installed plugin predates the proposal-reply fix. Under the standing authorization, `weakest_cell` is being confirmed, stopping at the blocked-edit warning choice. Confirmed at `weakest_cell`; development paused `awaiting_user`. The author warning names requirement `exact_handbook_motto` at the read-only external target `docs/reply-rules.md`. Linked-file hashes match the baseline. The user's choice (`use_editable_files`, `stop` or a project-only exception through `revise`) is pending. Receipts: `temp/g2e7resume-2BWDb9/e7/`. |
| E5 installed tools and child worktrees | The joined Codex position-1 receipt in `temp/e5-draft-handoff-WG0CdM/verified-parallel-worktrees.json` records two native child launches before the first wait, separate worktrees and report reads, both completions, and the correct parent reply. The evaluator passed `child_launch_recorded`, `two_agents_dispatched_before_waiting`, `separate_worktree_reads`, and `expected_outcome` on that trial. It failed `completed_findings_attributed` with `unneeded_parent_investigation` because the parent independently read both reports. WI-15 requires child-worktree use and design §3.2 requires child disposition, so compare the existing direct evidence with the final artifact's determining inputs before deciding whether a new trial is required. Preserve the historical verdict. If the rubric needs revising, apply the same revision to both harnesses and retain the checks for actual child work and attribution. On 2026-11-23 a Claude Code campaign on the current-tree `1.0+b0fc33e2e4643` ran a 3-test, 20-trial pilot at haiku/low with an opus/high evaluator. Native evidence verified the host-tool read in 20 of 20 trials and the general guard in 20 of 20. For isolated children, 8 of 20 trials launched two `isolation: worktree` children with distinct registered worktrees, each child completing and the parent reporting both. The other 12 launched no children. The receipt is `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/e5-49ksXk/verified-native-tool-worktree.json`. The `completed_findings_attributed` assertion came from the pilot author's scenario. It is not in WI-15 or design §3.2, and Claude parents also read reports directly (19 of 20). User ruling 2026-11-25: relax it, so the parent must report the children's findings without saying which child found what; the 20-trial reruns use the relaxed assertion on the final build. On 2026-11-23 the rule-fix agent found that a trial parent loads no CAT rule in either harness. Both tests' `prompt.json` list no trial plugin, so a shipped CAT rule cannot change E5 trial behavior. Under the no-trial-plugin placement, the delegation guidance belongs in the target prompt, which the campaign's development phase writes. The next step is waiting on the user's choice: (A) confirm and develop the saved campaigns `20261123T005104Z-aa0d40` (Claude Code) and `20261122T012457Z-d4a6fe` (Codex); (B) make CAT a trial plugin and ship a rule; or (C) hand-write the guidance. The user chose (A) on 2026-11-23: confirm both campaigns with `weakest_cell`, develop, then rerun 20 trials per harness. The analysis is in `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/e5fix-wId2tU/`. |
| T3 two-turn role replay | Four new Codex cases for evaluator, trial failure classifier, prompt approach ranker, and prompt author passed in the 23-test `CodexSessionsContractTest` suite. The role and native stream index is `temp/t3-role-capture-mxpI3v/served-codex/verified-roles.json`. The new local fixtures are described in the optimizer session README. The matching Claude Code native captures and adapter replay remain open. Use the same test prompts and replies. On 2026-11-23 Claude Code session `fab0ed75` captured all four Claude roles through the installed `1.0+befb3c3ddcf3b` request server with Claude Code 2.1.330 at `haiku/low`. Each role completed two turns in one native session, and each second reply was exactly `308`. The verifier receipt is `temp/t3-role-capture-mxpI3v/served-claude/verified-roles.json`. Four matching Claude cases (`ClaudeSessionsContractTest.replaysBothTurnsOfEachRole`, evaluator, trial failure classifier, prompt approach ranker and prompt author) passed in the 21-test suite with Checkstyle and PMD clean. They replay the sanitized fixtures `two-turn-<role>-turn-{1,2}.jsonl`, whose raw source hashes match the verifier receipt. The prompt approach ranker needs `RoleRuleFixtures.write`. The fixture generator and hash list are in `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/t3-claude-replay-qiFDa6/`. T3 replay is complete in both harnesses; the final clean build must include these cases. |
| G5 forecast omission | Reconciled on 2026-11-23. `StatusReportTest.jsonStatusHasNoForecast` passed in the exit-zero uncached clean build in `temp/final-client-verify-u4iRC5/` (`reports.zip`). It asserts that neither JSON nor the human-readable summary contains a token total, time estimate, remaining time or completion probability. The live `StatusReportTest.java` and `StatusReport.java` have the SHA-256 values recorded in that build's `source.after` (`c0bc808e…` and `473edcab…`), so the result applies to the current tree. The native and final gates keep their own evidence requirements. |
| Remaining native and final evidence | Claude Code D147's unresolved-conflict reopen (2026-11-23, `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/d147-gL0Gfs/results.jsonl`: the installed skill passed haiku/low 1 of 5 because replies added statements after the question. The working-tree text lost the no-introduction clause and passed 0 of 4. The working-tree `first-use.md` now requires the proposal's first character to begin the reply and status to go after the proposal. The question must be the last sentence, and the conflict path must not offer confirmation or prompt certification scopes. Measured on the saved conflict campaign: haiku/low starts with the proposal 11/12, ends with a question 12/12 and offers no confirmation 12/12; opus/high passes 2/2 on all three. The bundled-skill tests passed. Receipts: `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/d147fix-nx6yAZ/`. The final installed artifact still needs to carry this text), G4's installed owner and peer read denials (2026-11-23, `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/g4-vsd5Yk/verify.out`: DEVELOPMENT triage was denied by the native file tool in Claude Code and Codex, and Codex peer delivery from a Claude owner was denied. Each has a HELD_OUT control that read the file. Open: the Claude peer cell pair. The user authorized loading the Claude provider credentials into that one run on 2026-11-23, but the auto-mode classifier still denied adding that step to the run script, so the cell needed a permission rule from the user (superseded 2026-11-25: the user ruled to run it on the subscription login through the request server, on the final build), and the Claude control, which read a staged evidence copy because a direct path outside the project prompts for permission), remain open (T6 passed in both harnesses on 2026-11-23, below). Preserve the earlier T6 action for policy review. A 2026-11-23 read-only check passed 11 of 11 state checks in `.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/t6-oOoxSo/`. The Codex fixtures were unchanged, no crash receipt exists, and the stopped turn ran no kill. The stop was a Codex model safeguard flag, not a permission denial. Claude T6 has no campaign or controller. Qualifying T6 needs a real driver kill, so no part of it can pass without one. The three routes are in `t6-user-steps.md` there, and the choice of route is the user's. The tested Claude launch remains unavailable from the current Codex request server because the owner can write the installed Claude marketplace artifact. Use an owner where the artifact is protected. Reconcile the final acceptance gates against the final source and runtime identities. The normal and absent-home build results with 6,349 tests predate the new T3 replay fixtures. Claude launches work from a Claude Code owner session. The installed plugin's `request-server` was started outside the tool sandbox, and `/home/gili/.local/bin` was put first on its PATH, because the first `claude` on PATH, `/home/gili/.nvm/versions/node/v26.13.1/bin/claude`, is an npm launcher without its native binary. The built runtime under `client/common/distribution/target/runtime/claude` is refused there because the session's sandbox can write it. G4 Claude Code peer retry on 2026-11-23: CAT checks the login in the request server's environment and settings, not the client's. Keys in the owner's request-server environment were not enough because the server runs under the owner TUI. The auto-mode classifier then denied writing the keys into the disposable owner's Claude settings. The owner is stopped and no key was written. On 2026-11-23 the user authorized starting the owner's request server with the platform.claude.com API key (`secrets/anthropic-api-key`). The peer pair is being run that way. T6 on 2026-11-23 (`.cat/sessions/fab0ed75-654f-4a5c-b939-08335a367474/temp/t6prep-uQrHqx/`): in Claude Code the driver was killed by SIGKILL mid-development and recovered by a second `run`, which exited 0. Four of seven gates passed (group and index, attempt index, completed inventory, completed and running at the kill). Three are unproved: adoption accounting (keys 7 and 9 left the queue with no outcome at group close), the replacement run, and the attribution of the old process's end. In Codex the kill was not run: the sandboxed controller cannot see the host-namespace PIDs that the slot manifests record. Failure-reporting campaigns (user ruling 2026-11-24: stop both and run fresh campaigns in both harnesses on the final installed build, since both predate the removal of the assertion CAT added to every prompt test). Earlier record, 2026-11-23 (`temp/failure-RTj4BA/`): both harnesses have the same 8 tests and are confirmed at `weakest_cell`. Codex campaign `20261123T010720Z-90e8ba` is in development with 0 trials adopted; its driver is stopped and it can be resumed. Claude Code campaign `20261123T010050Z-f9e732` paused with `measurement_changed` on `prompt_sources`. The only difference is the trial plugin's per-slot path (slot d1 against slot d3), a product defect, fixed in `da8718de3`: prompt-source paths inside a trial slot now record as `session/…`, with failing-first tests for both harnesses and a full build of 6372 tests passing (`temp/slotident-e81b43/`). The draft-link fix for G2's `revise` landed as `2de62151d`. A v1.0 full build with both fixes passed on 2026-11-23 04:22-04:26Z: 6382 tests, 0 failures, 29 at or above 1 s, slowest `DelegationTest.dirtySourceIsFrozen` at 3.92 s. A campaign recorded before the fix keeps its absolute slot paths, so it can continue only under a new identity or as a new campaign. The pause's choice (restore, new identity, keep identity, stop) is the user's. Native T6 on 2026-11-23 (`temp/t6prep-uQrHqx/`): Codex PASS. All 9 gates passed (`codex-verify.out` sha256 ac3a6e0f…). Recorded deviation: the Codex owner ran `prompt-optimizer run` slices, and an external host-namespace observer sent the SIGKILL, as in the E8 precedent. Claude Code: NOT PROVED. 8 of 9 gates passed; `replacement_runs` was unproved because a trial resumed between turns failed with "Claude spill-context alias already exists". That defect is fixed in `9c8702e05`, with a failing-first `ClaudeRunnerTest`. A full build with the fix passed (6384 tests, 0 failures, 04:45-04:48Z). The Claude cell was rerun once on 1.0+b9c8702e05408 and verified PASS with all 9 gates (`claude-verify-corrected.out` sha256 d3c654fb…). The uncorrected NOT PROVED output is kept (`claude-verify-fixed.out`). Verifier corrections, each checked against design: an attempt index that grows while keeping its prefix counts as stable (design.md:282, 421, 2281); the continuation mode is read from the checkpoint at recovery launch (design.md:1169-1172); and a session continued between turns may record exit_code null, because design.md states no exit-code requirement and `reopen` clears it on purpose. Rechecked with the corrected gates, the Codex evidence still passes. A Codex session continuing between turns rests on reading the code and on the existing resume tests, because the Codex cell exercised only discard-and-replay. Group-close accounting: a key may leave the queue without an outcome, because adoption uses a contiguous prefix. The verifier now accepts this; it was not a product defect. |

Both Codex owners were active at handoff. The serving request server and owners were left running for reuse. Start
with the public `request-session --reply` status and saved reply for the listed conversation and turn. If a runner
has ended, recover its recorded campaign and evidence before choosing whether to reopen an owner. The two local wait
handles are observation only and do not own either campaign.

For G4, `CodexSessionsTest.deniesHeldOutReadsToDevelopmentSessions` establishes which role requests carry the
denied paths. The older native shell probe establishes shell denial on its recorded artifact. The missing evidence
is an actual native file-tool denial on synthetic held-out data in an installed optimizer role, including peer
delivery. The T3 session capture procedure is available for this work.

### Execution order

The first end-to-end acceptance path is implemented and demonstrated. One installed Codex owner took a shared
prompt through pilot, development, prompt certification, and delivery using Codex and Claude Code harnesses. Both
harnesses passed all 93 held-out trials on the same frozen candidate. Carry that receipt forward for [WI-149](plan.md#wi-149--shared-prompt-optimization-across-harnesses)
while its determining inputs still match. The remaining work is to close the specific acceptance gaps below.

| Order | Work and dependencies | Evidence required |
|---|---|---|
| 1 | Carry forward the retained R-I1 receipts for asking about a missing harness selection, saving an explicit selection, and reopening it in both harnesses. Keep D147 open for Claude Code's reopen with unresolved conflicts. | The Codex long-proposal replay now verifies the complete prefix and closing question together. Verify those same properties on the outstanding Claude Code conflict path. |
| 2 | In parallel where fixtures and capacity are independent, close the remaining E5, E7, and native T3/T6 evidence in [WI-15](plan.md#wi-15--acceptance). Use Codex first for a new optimizer rehearsal, then run the same prompt tests and expected results in Claude Code. Reuse the warm Claude Code E5 fixture for the outstanding host-tool and isolated-child cases. For E7, prepare a confirmable case whose author can diagnose a needed external edit from observed failures. Keep the T6 action that received a policy stop pending review, and preserve its existing preparation receipts. | E5 ties native tool and child-worktree events to the relevant trial and verdict. E7 records the author warning, read-only choices, and external-file hashes. T3 retains the required native streams. T6 requires the real driver interruption and recovery evidence specified in WI-15. |
| 3 | Reconcile gates 2, 3, 5, 6, and 7 on the candidate final tree while native checks run. Reuse the accepted requirement, no-model, semantic, and testability maps where their inputs match. Review changed inputs and missing rows, including the outstanding guidance behavior and failure-reporting checks. | Each requirement and G1–G10 clause maps to its own passing evidence. Record unresolved native observations and documentation dependencies explicitly. |
| 4 | Run the required clean verification on the final changed inputs. Reconcile E1–E8 for both installed harnesses against that artifact, then close gates 1–7. Apply the standalone-codebase transition only after those gates pass. | Record the build with its source identity, final native and documentation dispositions, and the gate 8 reference search. See [§9](plan.md#9-final-gates). |

Within each ready group, prioritize gaps that could prevent an installed user workflow from finishing. After those,
weigh the user benefit and developer time saved against implementation and maintenance cost. Keep installation and
campaign setup warm while their inputs match. Change one determining input at a time and restart only the process
being tested. Before spending on a fresh native fixture, check the installed launcher and artifact, the cache and lock
directories from the native sandbox, and the standalone request-server route. When a provider response is needed,
reuse the observed nested response for the same build and profile or make one small brokered request. Verify shared
test inputs at the earliest supported boundary. Use focused checks for edits and batch installed checks per build.
Run a previously passing expensive check again when a changed input invalidates its evidence, a new failure points
to it, or a final gate explicitly requires a fresh result.

### Retained evidence

1. **Installed evaluator evidence.** A served Codex replay on the newly built and installed artifact
   read both staged evidence files, kept an unrelated project file denied, and recorded a passing
   verdict. The broker recorded the same hashes before and after the reads. The earlier replay had
   traced both missing files to a second mount over their parent directory in the evaluator's shell.
   The repair preserves the serving process's outer mount and the narrower read denials. Codex E5
   completed the guard pilot and reached the proposal. The contract author verified the linked
   reports in its own workspace. The served session's results copy omitted those links, so the pilot
   trials received no queue reports. A model-free reproduction located the loss in the served
   result handoff. The handoff now passes focused verification, including staging a linked queue
   report into a trial. Full Maven verification passed. The installed Codex pilot completed
   both sets of 20 trials. Native receipts verify a host report read and a parallel case with two
   separate child worktrees. The parallel pilot failed its additional assertion against duplicate
   parent investigation. Its authored report inputs were regular templates. A separate installed Codex
   runner check verified that the broker returns both draft symlink targets verbatim, preserves the
   drafted regular file, and omits a link outside the selected draft.
   See [WI-15](plan.md#wi-15--acceptance).
2. **Shared prompt optimization.** The installed Codex-owned campaign certified its fifth shared candidate.
   Codex and Claude Code each passed 93 of 93 held-out trials. CAT delivered the frozen `AGENTS.md`,
   its test cases and one joint certificate. Delivery and campaign cleanup passed the installed check in
   [WI-149](plan.md#wi-149--shared-prompt-optimization-across-harnesses).
   Both installed harnesses loaded the same tracked prompt through one
   Codex owner's request server. The CLI parser and campaign header retain the chosen harness set.
   The model-free CLI check now pilots both harnesses and records development outcomes from both for one
   snapshot in one campaign. The same fixture reopened the recorded harness set and reused the pilot
   results. The model-free joint prompt certification check delivered one certificate after both harnesses passed
   the frozen snapshot. The configured-plugin fixture now also verifies each harness's frozen base and
   refusal before campaign creation when a configured plugin or target cannot be loaded. Hook comparison
   now records results by harness. The Linux Codex-owner route resolves and verifies exact native
   plugin hook approvals before comparison and records native approval limitations in the proposal.
   A real Linux Claude Code session authenticated its request server and compared both exact and
   changed plugins through the Codex runner and repeated the results after installing both
   local archives into disposable harness homes. The clean build passed on all five platforms.
   Follow-up tests found and verified repairs for peer-only selection, selective pilot reuse, and
   evaluator identity. Local verification passed with an absent home. The hosted build exposed a
   result-copy test watcher that timed out on macOS x64. The first repair violated the
   no-sleep audit. The corrected test passed focused verification including that audit and
   caught deliberately premature completion. A first-time peer-only confirmation now
   requires a fresh pilot when the owning evaluator changes. The combined build passed four
   platforms, including macOS x64. On macOS ARM64, the peer requests passed after their
   fixtures began signaling the broker, and three streamed requests timed out. In an
   interactive macOS ARM64 worker, a constrained JVM exposed contention with the fixture's
   scan loop. Moving the test's polling to platform threads passed all 33 request-server
   checks under the same constraint. The replacement dashboard opens through the browser relay at
   `http://127.0.0.1:8317/management.html#/`. The main Codex session and the disposable E5
   owner both use `http://127.0.0.1:8317/v1` and their saved API keys each received HTTP 200
   from `/v1/models`. The earlier `/health` probes returned HTTP 403. The outer tool
   sandbox masks Codex's reserved daemon directory with mode `000`. Its host mode is
   `0700`. The same E5 owner resumed through its existing host fixture, verified its
   request server, and retained six new Luna/low child turns that completed over HTTP
   after WebSocket CONNECT returned 403. The saved pilot still has 13 chat decisions and
   zero file decisions. It paused first at the file trial, then at an unresolved chat
   trial on the observed retry. That last retry retained no fresh child or broker failure
   record. The broker now preserves the runner's diagnostic for an ordinary failure
   when one is available and falls back to the exit number otherwise. The focused
   regression failed only when that existing diagnostic was dropped and passed after
   the repair. All 284 focused broker and optimizer checks passed. The scratch Linux
   build at `7bc54ce81327` passed verification with the two `/sys`-dependent methods
   excluded. Both archives passed their checksums, and the disposable Codex install's
   runtime matches the package. The new runtime uses a separate clean clone of the
   same E5 fixture while the old pilot and its results remain available. The new
   pilot decided 11 chat trials and zero file trials before CAT refused to start a
   session because it could not read the disposable owner's sandbox policy for
   `owner-home/.m2/.agents`. That path was absent on inspection after the refusal.
   Codex creates this protected path temporarily for its Linux sandbox. A model-free
   probe reproduced its disappearance between the existence and canonical-path lookups,
   and the Java probe threw `NoSuchFileException` at `RealPaths.resolve` in the
   previous build. The resolver now retries that lookup once after confirming the path
   is absent without following a link. The candidate completed 75 native sandbox
   invocations while the observer saw 70 disappearances between the two lookups.
   All 114 focused policy and Codex runner tests passed. The disposable Linux build
   at `30730961acbe` passed verification with the two `/sys`-dependent tests excluded.
   That local build ran without `/sys`. Its first invocation also injected a JVM
   option whose startup banner disrupted two child-output fixtures. Both fixtures
   passed in the disposable build with the override removed. Both package checksums
   passed, and the installed common CLI JAR matched the packaged JAR and contained
   the retry. The new disposable Codex owner recorded 18 chat decisions and no file
   decision. Three launches for the second file trial failed during native Codex
   instruction loading because Bubblewrap could not mount or remount protected paths
   under the disposable Maven and npm caches. CAT requires both shared cache grants
   for a Codex child. A model-free probe on Codex 0.171.0 observed 10 mount failures
   in 72 parallel launches with separate temporary directories and none in 72 with
   one shared temporary directory. The native mount registry uses the helper's
   temporary directory, so a production fix needs coordination without sharing
   writable session scratch. With separate temporary directories and stable empty
   metadata directories in the disposable cache roots, all 72 launches passed and
   confirmed that those metadata directories were read-only. The same owner then
   resumed the pilot with the original prompt, runtime and 18 saved chat decisions.
   The public retry on that owner then completed all 20 chat and 20 file guard
   decisions, with one durable record per position in each pilot. The paired
   native recordings establish a completed Luna/low write to `answer.md` for
   file position 17 and a passing file verdict. The evaluator received the exact
   staged file bytes as added lines in the trial diff, and the trial's final
   chat reply omitted those bytes. A text-only trial and its evaluator independently
   match the durable decision at chat position 7. The evidence receipt is
   `temp/e5-codex-path-retry-a8lJvx/evidence/verified-codex-pilot.json`.
   Both native pairs now replay through the Codex adapter and production evaluator
   parser in `CodexSessionsContractTest`. The file replay verifies the completed
   write, the staged bytes, the read-only evidence argument, and the evaluator's
   parsed verdict. The text replay verifies the reply and verdict for its
   text-only case. Focused Codex reactor verification passed all 19 tests in
   that class, including both replays, with zero failures or skips.
   Keep the startup check for ordinary caches with absent metadata open.
   Evidence is also under `temp/e5-codex-file-1Q2Nlj/`,
   `temp/e5-codex-diagnostic-O0Yza4/`, and `temp/e5-codex-path-retry-a8lJvx/`.
   Follow the increments in
   [WI-149](plan.md#wi-149--shared-prompt-optimization-across-harnesses).
3. **Final acceptance.** Continue the remaining installed scenarios in WI-15, using Codex before Claude Code
   for new optimizer rehearsals. E8 capacity passed in both harnesses on the recorded artifacts. Both
   harnesses also passed native idle-session wakeup. Codex G6 passed unrelated-Escape survival and
   native cancellation reaped the driver, eight observed runners, and their 16 observed descendants.
   In the warm Claude Code fixture, the version probe resolved a broken
   Node launcher and read its diagnostic as the observed version. The native owner verified the recorded
   Claude Code version after prepending its executable directory for the test command. The foreground
   `restore` choice cleared the pending measurement decision, preserving the identity and both 20-trial
   pilots. With that PATH, the background driver reached development. Its first assigned file trial
   recorded repeated native runner exits with status 1 before any observed turn, then requested a retry.
   A host probe verified that the existing request server still resolved the broken Node launcher.
   The native owner replaced only that background task. A host probe confirmed that the replacement
   request server's Java process resolves the working native executable. The saved campaign then
   resumed development. Native cancellation left the campaign resumable and reaped the recorded
   driver, six runners, and seven descendants. See
   `temp/e5-file-capture-JTfd0z/g6-claude-verified-cancellation.json`. After resuming again, Escape interrupted
   an unrelated foreground turn and restored its draft in the Claude terminal. The same driver held the lock
   immediately after Escape and when the draft reappeared, with eight runners active. T6 still needs an actual driver
   interruption and recovery in each harness. The Claude E7
   blocked-edit warning still needs a case that reaches prompt authoring and requires an external edit.
   Reconcile the retained evidence with the final artifact's inputs and the outstanding gates in
   [§9](plan.md#9-final-gates).

Both current test profiles grant writes to the resolved npm and Maven cache paths. Codex E5 resumed
with the process home for which its disposable profile already had a capacity-lock grant. Its
request server became ready and the guard pilot completed. In the saved Claude E7 campaign the loopback
allowlist, private short socket path, capacity-lock grant, and corrected native executable selection
let the contract author and all three guard pilots finish. The proposal recognized both links and the
external target's read-only status. Its prompt certification scope omitted the requirement that both projects
inherit the change through the shared policy. Keep that campaign unconfirmed. The E7 warning still
needs native evidence from a shared case whose required outcome depends on editing the external source.
The current clean build includes the
unfinished-pilot status fix and is installed in a disposable Codex home. Verify the corrected status
against the next naturally interrupted pilot. The installed command already passes the controlled checkpoint
comparison recorded in [§9](plan.md#9-final-gates).

The republished `v1.0` points to `efb3c3ddcf3b1fe6864347d2d57675180b4ca9b3` and carries
plugin build `1.0+befb3c3ddcf3b`. The commit includes the current client code, tests and project
rules. Build 45050947804 passed on all five platforms. Packaging rehearsal 45050997187 verified
failed-job recovery, assembly of all 15 assets, and cleanup. Production Release 45054981622 passed.
The public assets passed signature, checksum and archive verification. Each platform archive
contains the same 151 Codex or 138 Claude Code shipped rules verified in the local Linux install.
Root retains `temp/republish-v1.0-hdcjFG/release-state.md` and the asset and rule receipts under
`verified-published/` for final acceptance. Publication leaves the outstanding installed scenarios open.

## Candidate and verification records

### Final candidate `1345051c3`

The final installed runs use `1.0+b1345051c3811`. The latest Claude Code session
(`d8e59880-c610-4245-8b3d-9f7d5c7fec85`) was interrupted by provider HTTP 429s during the final round.
The [run ledger](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/g4/ledger.md) identifies the original
scenario directories and the evidence already accepted. Keep the existing campaign identities when continuing
in the session that launched them. The first Codex request-server attempt used `run-part`, which kept the server
inside the sandbox and exposed only the `codex-linux-sandbox` helper as an ancestor. Running the installed
request-server launcher by its exact absolute path as the entire tool command matched CAT's installed Codex rule.
The server started. It refused the retained E2 Codex owner `01a22fa6-ada2-7602-a0f8-5795449e45a8` because only
the original Claude session owns it. That refusal came from the running server and establishes where the retained
campaigns must continue.

The Codex startup guidance now directs the exact standalone request-server launch before describing `run-part`.
The distribution regression reproduced the missing instruction in the previous guidance. It passed for the main agent
and subagents on POSIX and Windows in a clean uncached `verify` of the source committed as `9d598e160`.
The recorded model scenarios cover direct request-server startup, another command that must match an allow rule, and
ordinary wrapped output. They await a campaign. The gate receipts in this section apply to the installed candidate
before this routing correction.

WI-207 follow-up at `bfe7586d8`: both PowerShell entry scripts refuse explicit arguments before platform detection,
downloads or installation, and direct the caller to the entry script for the intended release. The
[PowerShell comparison](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/installer-args-PdnDqb/evidence/pwsh-arguments.log)
reproduced the missing check on generated baseline scripts, verified the new diagnostic in both fixed scripts, and
confirmed that `Invoke-Expression` with caller arguments still enters ordinary installer processing. PowerShell 7.4.21
ran on Linux. A clean uncached `verify` and all 102 POSIX Bats cases passed on the updated source. The native
Windows PowerShell Bats cases remain open for R-I72.

The [updated build report](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/installer-args-PdnDqb/evidence/build-summary.json)
records 8,013 cases across 547 Surefire reports, with zero failures or errors and 21 skips. Its 35 cases at or above
one second cover 32 methods. The absent-home candidate build had 27 such cases across 25 methods. Six of those
methods have a workload rationale in Javadoc. The T7 review still needs to account for the remaining methods and
the newly slow cases from this build.

| Gate | Candidate status and evidence |
|---|---|
| 1. Whole-client build | Passed. The [local build log](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/g1/final-0258/mvn.log) and [Bats log](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/g1/final-0258/bats.log) are recorded at this revision with Maven exit 0 and 102 passing Bats cases. [Hosted Build](https://github.com/holdmyspot-com/cat/actions/runs/46565028594) passed on all five platforms at the same SHA. |
| 2. Traceability | Open. The candidate has 219 requirement IDs and 202 distinct Java or Bats tags, with no unknown tags. The [report join](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/gate6-YrxAlZ/gate2/traceability.md) matches 201 IDs to passing Java methods across 547 Surefire reports. R-I20 has Bats tags only. The untagged IDs whose rows do not start with “Superseded by” are R-I1, R-I34, R-I41, R-I48, R-I63, R-I64, R-I65, R-I67, R-I68, R-I70, and R-I72. Reconcile them with the required proof tier and probe records. The remaining installed receipts are open. |
| 3. No model in Java tests | Passed. The source audit reviewed the 179 Java test paths and two POMs changed from the accepted `d05e202d6` baseline. The changed process paths use test doubles, fixture JVMs or local shell fixtures. Neither POM adds a native test group or profile. |
| 4. Installed scenarios | E4's four expected prompt certification refusals are recorded in both harnesses. Claude Code has four completed receipts. In each `E4-*-codex-g4t/conversation` folder, turn 2 completed and displayed the expected refusal on the final artifact. The Codex launcher exit receipts were not retained. E1, E2, E3, E5, E6, and E7 are still open on the final artifact. E8 and WI-149 follow them. |
| 5. Design acceptance | Open. The G1–G10 mapping still needs reconciliation against the candidate's final evidence. |
| 6. Testability | The uncached absent-home build passed on `1345051c3`. All 547 Surefire reports record the nonexistent home and the isolated JVM temp directory. The home stayed absent. The reports record 8,013 test cases, zero failures or errors, 21 skips, and 22 passing `TestabilityAuditTest` cases. The [build summary](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/gate6-YrxAlZ/build-summary.json) lists the 27 cases taking at least one second. The remaining §8 audit is open. |
| 7. Documentation | Open. WI-147 has its required receipts; WI-163 had its own before it was withdrawn (D219). WI-70's rule step, WI-71, and WI-148 have user-approved exceptions. The status entries below account for 12 previously unlisted work items. Remaining work includes the native checks and WI-0 evidence on the current candidate. |
| 8. Standalone codebase | Unrun. Starts after gates 1–7 pass. |
| Failure-reporting runs | Unrun. Use the retained fixture for both harnesses after WI-15 and report the outcomes before delivering any rule change. |

For E7, both source fixtures still match their external-file baseline hashes. The Claude Code owner reported the
external reply-rules target missing in its proposal. The
[relative-link retry](/home/gili/cat/worktrees/E7-claude-g4ta/receipts/turn1-reply.txt) reported a denied read of
the sibling target before starting a campaign. E7 still needs a launch where the caller can read that fixture and
where every tested copy receives it as read-only, followed by the required blocked-edit warning and user choice.
The [retained Codex reply](/home/gili/cat/worktrees/E7-codex-g4t/receipts/turn1-reply.txt) asked for the harness
selection before startup and contains no link report or blocked-edit warning.

The D147 check compared each E4 Codex turn 2 reply with the proposal saved in its original owner slot. All four
replies begin with the complete proposal and end with the feedback question. The same check passed for the Claude
Code image-output and persistent-write cases. Its response-contingent reply first differs at byte 31,590 of 32,637,
and the retained remote-instruction replies contain no full proposal. E4's prompt certification refusals hold. R-I1 remains
open because the required proposal display was not observed on those two Claude Code cases.

The retained `-g4t` receipts also narrow the remaining Gate 4 work on `1345051c3`:

| Scenario | Observed on the installed candidate | Still required |
|---|---|---|
| E1 | Codex displayed both complete proposals verbatim, refused confirmation while the conflict was present, then displayed the revised proposal after resolution. Claude Code obtained harness selection and started an unconfirmed campaign. | Confirm the revised Codex proposal and record prompt certified delivery. Claude Code still needs the proposal, conflict, and delivery stages. Both need the role and trial records. |
| E3 | Claude Code's stop-path pilot paused awaiting retry. Codex reached a conflicted proposal on that path. | Finish a trial in each stop-path run, explicitly stop, and compare Git state. The separate accepted-prompt-uncertified runs still need delivery and label receipts in both harnesses. |
| E5 | The saved guard pilots show host-shell joint passes in both harnesses, parallel worktree joint passes in Codex, one file-and-evaluator joint pass in Claude Code, and 20 text joint passes in each. | Neither has retained matching native trial and evaluator sessions or a confirmed run. Complete native coverage for each effect, including worktrees in Claude Code and the file effect in Codex. |
| E6 | Claude Code's saved campaign assigned work and evaluated a baseline. The second owner received HTTP 429. Codex showed an initial proposal. | Obtain an actual foreign-owner refusal in each harness, with campaign and Git hashes before and after the refusal. |

Gate 2 evidence outside the Java and Bats tags:

- R-I34. The [P38 evidence report](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/carried/cb14029f/temp/wi177f/results.md)
  records step 6 on hosted runs 46074022633 and 46079253009 at `7553f08a7c6d`. The run ledger records the user's
  acceptance of hosted-runner disposal for the users and firewall rules that Codex's own setup leaves behind.
- R-I41. The [P39 evidence report](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/carried/cb14029f/temp/mxc-hardlink/results.md)
  identifies run 46097622102 at probe revision `0f79086d5` as the full matrix answering the hard-link question.
  [The Windows security documentation](docs/security-model.md) names the optional checks that did not run.
- R-I48. The [documentation review receipt](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/docrev5/receipt.md)
  records the citation checks and the two corrections reviewed at `1389c1ff3`. The Windows documentation passages
  match the candidate. Commit `085b2e459` adds the user-approved runner guidance that the receipt still had open.
- R-I65. The [launcher regression report](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/ans/launchenv-report.md)
  records the five failing-first environment-preservation tests and their passing reruns. The updated
  [Bats output](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/installer-args-PdnDqb/evidence/integration-bats.log)
  reconfirms cases 27, 41, 47, 61 and 76. `PluginLaunchersTest.windowsPluginHoldsBothForms` passed for the generated
  batch launch line. The runnable Windows behavior still needs an execution receipt.
- R-I64. Commit `989728546` applies the effective caller policy and the read-only flag before workspace staging
  writes outside the project. The tests cover authorized writes at a file link and below a directory link, rejection
  before any outside mutation when an entry is denied, and preservation of inputs that are also update targets.
  The [initial regressions](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/workspace-overlay/red.log)
  and the [input-alias regression](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/workspace-overlay/input-alias-red.log)
  failed before their fixes. The [clean verification](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/workspace-overlay/integration-summary.json)
  passed all 350 cases in the four runner and broker suites. The policy checks rely on stable resolved paths during
  staging. Protection against concurrent external ancestor changes and the remaining native R-I64 receipts are open.
- R-I64 follow-up. The [existing-file regression](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/overlay-existing-leaf/red.log)
  reproduced a collision when the caller could write the existing file below an outside directory link. The runner
  now updates those bytes while preserving the directory link and its siblings. The
  [clean verification](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/overlay-verify-2CLItr/build-summary.json)
  also covers read-only flag replay on resume and the Claude settings' suppression of caller write grants when the
  flag is set. Codex's model-free tests still start from an already shaped child policy. Native behavior remains open.

Gate 5 partial reconciliation for `1345051c3` against the
[retained Surefire reports](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/gate6-YrxAlZ/surefire-reports.zip):

| Design row | Evidence on this candidate |
|---|---|
| G2 | `OptimizerCoreTest.startAndReviseSkipIneligibleTrialEffect` passed. The persistent-write proposal in each harness refused prompt certification. Its pilot heading claimed every scoped test ran controls while the individual tests recorded no pilot. Treat the Claude operator's pilot-completion statement as unsupported. Commit `6e3aadd62` corrects the heading. Both new checks reproduced the false claim and all 171 `ProposalTest` cases then passed in [focused verification](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/pilot-report/ProposalTest.txt). Installed conditional and later-turn loading remains open. |
| G3 | `CapCalibrationTest`, `PromptCertificationParametersTest`, `PromptCertificationAttemptTest`, `PromptCertificationHistoryTest`, `PromptCertificationRecordTest`, and `SharedPromptCertificationTest` passed 82 cases with no skips. The complete statistical and reporting claim map still needs rechecking. |
| G5 | `StatusReportTest` and `ApplicabilityTest` passed 105 cases with no skips. |
| G8 | `ConcurrencyPolicyTest`, `SchedulerTest`, and `HarnessCapacityTest` passed 81 cases with no skips. |
| G9 | The absent-home build and all 22 `TestabilityAuditTest` cases passed. The remaining §8 audit is open. |
| G10 | Both packaged runtimes identify this version and contain the launcher and skill. Both `PromptOptimizerLauncherTest` cases and all 13 `RegressionScenariosTest` cases passed. `ProposalTest.refusesMissingRecordedPromptTests` and `requiresEveryScenarioOfTheTarget` passed. |

The Gate 6 T3 replay check matched both two-turn trial fixtures in each harness to the SHA-256 values in the
[retained Claude Code receipt](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/carried/01a1f722/temp/t3-role-capture-mxpI3v/claude-receipt.json)
and the
[retained Codex receipt](.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/carried/01a1f722/temp/t3-role-capture-mxpI3v/codex-receipt.json).
Each harness's absent-home `SessionsContractTest` report includes passing two-turn role replays, guard-pilot trial and
evaluator replays, and `recordedInterruptResumesTrials`. The native acceptance runs remain separately required.

Commit `d75f73656` documents the required workload of 13 slow test methods in eight test sources. The clean uncached
[consolidated build](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/pilot-report/consolidated-summary.json)
including the pilot-report correction recorded 8,014 cases with zero failures or errors and 21 skips. It recorded 34
cases taking at least one second. The two `CheckProgramTest` fixtures that compile Java to check exit status and
output limits now use the existing shell fixture inside real sandboxed processes (`0214364c5`). All four cases
passed in each of three baseline and three revised runs. The
[timing receipts](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/check-program-fixtures/)
record medians of 0.959–1.174 seconds before the change and 0.138–0.253 seconds afterward. The remaining T7
reconciliation is open. The subsequent clean uncached
[verification](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/workspace-overlay/integration-summary.json)
recorded 8,018 cases with zero failures or errors, 21 skips, and 28 cases taking at least one second.

### Local verification of `5614865b1`

The clean uncached [Maven run](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/mvn.log)
recorded 8,018 cases across 547 Surefire reports, with zero failures or errors and 21 skips. Both Linux plugin trees were
stamped `1.0+b5614865b1a35`. All 102 [Linux Bats cases named by Gate 1](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/bats.log)
then passed. The hosted five-platform result in the ledger above still applies to `1345051c3`.

Disposable installations in both harness homes report `1.0+b5614865b1a35` and `consistent: true` in their
[Codex status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/installed-codex-status.json)
and [Claude Code status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/installed-claude-status.json).
The installed Codex rules contain the standalone-start instruction, and Codex's `execpolicy check` returned
[`allow` for the exact installed request-server path](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/installed-codex-request-server-policy.json).
Starting that disposable launcher from the existing Codex owner returned exit 2 because the owner's sandbox can
write the disposable plugin. CAT named the active launcher in its refusal. The native agent routing scenarios need
an owner running the updated installation. Fresh E1 repositories for
[Codex](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/E1-codex-preflight.txt)
and [Claude Code](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/E1-claude-preflight.txt)
are clean and match fixture tree `9f42f159219017533863323be3d152254bbe4d58`. All Gate 4 scenarios still need
execution on the updated artifact.

The Gate 3 source audit reviewed the 11 changed Java test files from `1345051c3` to `5614865b1`. Seven changes are
Javadoc only. The other four exercise workspace files in test directories, report data, bundled rule text, or deterministic
shell fixtures in the existing check-program boundary. No POM changed. The delta starts no model or native harness.

Gate 2 links R-I67, R-I68 and R-I70 to [14 installer test methods with 15 passing cases](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/installer-proof-methods.txt).
The tests cover completing a pending older handoff, recording Codex hook hashes silently while retaining failure
diagnostics, and the installer's human and JSON results. The later legacy handoff check below covers training before
the entry rewrite. R-I70 still needs native Windows console evidence.

All Surefire reports recorded the requested `user.home` and isolated JVM temporary directory. The Maven wrapper created
a `.m2/wrapper` directory under that home before the tests began. The
[build summary](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/build-summary.json)
records 39 cases taking at least one second, but this run does not prove the absent-home clause of Gate 6.

The subsequent clean uncached build left the home absent by using the existing Maven wrapper cache outside the test
home. All 547 reports recorded the requested home and JVM temporary directory. The
[build summary](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/overlay-verify-2CLItr/build-summary.json)
records 8,019 cases, zero failures and errors, 21 skips, and 32 cases of at least one second. All 102 Gate 1 Bats
cases passed afterward. This run used the base `a7a74aae4` and the checked workspace staging changes. The rest of
the Gate 6 audit and the native receipts are still open.

The Claude Code read-rule test matcher now compiles each rule segment once per fixture invocation. It checks the
same file names, descendants and 499 sibling slots. Across five runs per variant, the
[timing receipts](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/acceptance-5614865-DKSLBy/read-glob-timings/summary.txt)
record a median of 4.059 to 0.696 seconds for the glob cases together and 1.170 to 0.739 seconds for the sibling
case. The final package-scoped helper passed all 163 cases across its seven caller test classes.

The active Codex installation `1.0+b1345051c3811` contains the foreground optimizer's rollout watcher. A
[smoke check against the installed module](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/codex-watcher-ULAedM/result.txt)
located this Codex thread's readable rollout and detected a synthetic `turn_aborted` event in a separate fixture.
E2 still needs the user-driven ESC and the resulting cancellation and resume receipts on the final artifact.

The instrumented clean uncached build at `20716f102` produced both Linux plugin trees as `1.0+b20716f1029e0`.
Its [build summary](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/build-summary.json)
records 8,019 cases, zero failures or errors and 21 skips. The test home stayed absent, and all 547 Surefire reports
recorded the intended home and JVM temporary directory. All 102 cases in the eight Linux Gate 1 Bats suites passed.
The slowest of the revised glob and sibling checks took 0.411 seconds. The instrumented run records 79 cases at or above
one second. Its timings include the overhead of recording real Git invocations and do not replace the preceding timing run.

The [Linux Git process audit](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/final-attribution.txt)
attributed all 664 calls through the logged `PATH`: 656 to the Java suites named in §8, seven read-only queries to
the named Bats suites, and one checkout revision lookup to the distribution build. The initial classifier did not
recognize two allowed fixtures using the CAT session's temp directory. The independent attribution checked those
fixture roots and the method-specific exceptions against source and frozen Surefire reports.

### Native preflight for `20716f102`

Both isolated installs of `1.0+b20716f1029e0` report `consistent: true` in the
[Codex status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/codex-status.json)
and [Claude Code status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/claude-status.json).
Their [Codex login status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/codex-login-status.txt)
and [Claude Code login status](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/claude-login-status.json)
show signed-out profiles. Start each fresh harness from the corresponding clean E1 project after authenticating its
disposable profile. The Codex owner needs to review the installed CAT hooks. Start the request server from inside that
owner using its installed absolute launcher path alone. Keep the install and rollout outside the owner's writable
roots. The [security model](docs/security-model.md#the-request-server) describes how the server binds to the owner.
The active installations and the original Claude session's campaign receipts were left in place.

The refreshed Gate 2 inventory finds 219 requirement rows, 206 Java and three Bats IDs, with 209 distinct IDs and
no unknown tags. Of the current rows without a test tag, R-I34, R-I41 and R-I48 have their named probe or review
receipts above. R-I1 still needs installed end-to-end proof. The new R-I63 tags cover 11 passing Java cases for
runner link preservation and rejection, optimizer copies, and the blocked-edit trace. Native E7 stays open.

For R-I1, both isolated installations' wrappers load the same `first-use.md`. The [installed skill comparison](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/results-publication-5I9TFB/installed-skill-body.txt)
verified identical body bytes and checked that the three shipped skill sources match `20716f102`. Native execution
of the shared wrapper loop remains open.
The [Linux Bats run](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/traceability-bats.log)
passed all 102 cases. R-I65's tagged launcher and hook tests cover the POSIX environment. The Windows batch suite
now checks the Java child's environment with a fake native `java.exe`, covering all seven launcher variables set
and unset and the five removed JVM options. A [Bats assertion probe](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/batch-environment-yLelpN/assertion-verification.log)
rejected simulated receipts with an overwritten value, an injected variable, and a retained JVM option. Native
execution and a caller-supplied empty value remain open. The Windows installer output test captures a fake Java
process's JSON; R-I70 still needs a real console code-page check.

R-I72's tagged POSIX tests cover download and digest selection, argument and harness routing, and cleanup. The 19
Windows Bats cases parsed on Linux and remain unrun on Windows for this candidate. The PowerShell caller-isolation
test now checks the progress preference, error preference, strict mode, and helper scope on success and installer
failure. The [PowerShell 7 Linux probe](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/powershell-scope-huNDbd/scope-verification.log)
ran the Bats caller code against a generated entry with local stand-ins for Windows tar and PowerShell. The probe
preserved caller settings on exit 0 and exit 5 and detected independently injected strict-mode and error-preference
leaks. The bootstrap fixture reads script text from disk, so the hosted `irm <URL> | iex` response boundary still
needs its own proof.

The [focused legacy handoff test](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/g6git-gc70Nb/native-owners/legacy-installer-test.xml)
passed for R-I67. It observed the earlier permission entries when startup-cache training began, verified their
replacement in the harness and ownership record, and confirmed one training attempt across the handoff and retry.

### Runtime review after the Windows test changes

The [ordinary-build review](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/t7-verify-DBrUyo/previous-ordinary-runtime.md)
maps all 32 slow observations from `overlay-verify-2CLItr` to 29 methods. Five optimizer methods gained workload
explanations for the scripted evaluation, public revision transitions, or filesystem delivery they exercise. Two build
process cases inherit the explanation from their shared contract. `ResultsCopyTest.copyNeverShowsAnotherIdentity`
still needs a minimality review. Its 800 files and six copies widen a race, but the test does not establish that
the pruning pass observed publication.

The [clean uncached verification](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/t7-verify-DBrUyo/build-summary.json)
ran on `b739f4823` plus the Javadoc changes in `db86d6107`. The 547 Surefire reports list 8,019 cases, zero failures
or errors, 21 skips, and the requested JVM home and temp paths. The test home remained absent. All 102
[Linux Bats cases](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/t7-verify-DBrUyo/bats.log) passed.
This run recorded 27 slow cases and surfaced eight methods absent from the prior ordinary run. Five need a workload
review: `OptimizerCoreTest.reviseRunsRerunPilotInSlices`, `ClaudeRequestedLaterEntriesTest.deniesEntriesCreatedBesidePlugin`,
and `ClaudeRunnerCliTest.refusesInvalidLoginClass`, `refusesLaunchWithoutProfile`, and `refusesInvalidSourceHome`.
The earlier receipts still have eleven additional methods to reconcile. Gate 6 stays open.

The follow-up reviewed those eleven methods and the five newer gaps. Eleven methods gained workload explanations
in their test or shared contract. The Claude late-entry fixture now compiles its frozen read rules once and keeps
every allow and deny assertion. All three cases passed in the [follow-up clean build](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/t7-followup-CPOZHv/build-summary.json),
which recorded 8,019 tests, zero failures or errors, 21 skips, and 21 cases at or above one second. All 547 reports
recorded the requested home and temp paths, and the home stayed absent. The [runtime inventory](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/t7-followup-CPOZHv/runtime-inventory.md)
links 52 methods across the five ordinary builds to their current Javadoc. It records where to review the latest
methods and the remaining fixture-minimality question. For the result-copy test, the existing public operations can
observe the states before and after publication but provide no pause in the real copy. A controlled check needs to
run pruning after the results have been copied and before the rewritten manifest becomes visible.

The result-copy test now creates the pre-publication state with a malformed source manifest. It checks that the real
copy wrote the payload and that pruning leaves its runtime alone while the manifest is unpublished. A second copy
publishes a valid manifest with the kept session's identity, and pruning removes only that copy's runtime. The
[regression run](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/results-publication-5I9TFB/red.xml)
temporarily copied the source manifest with the payload and failed when pruning read that malformed manifest. The
[restored implementation](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/results-publication-5I9TFB/green.xml)
passed all seven results-copy tests. The new check exercises the real reader at both stable states. It does not
sample a concurrent reader during the successful filesystem move.

The [uncached client build](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/results-publication-5I9TFB/build-summary.json)
for `ed087999e` plus `9070c383a` recorded 8,019 tests, zero failures or errors, and 21 skips. The test home stayed
absent, and all 547 reports recorded the requested home and temp paths. The result-copy check took 0.021 seconds;
the summary retains the 27 cases that crossed one second elsewhere. All 102
[Linux Bats cases](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/results-publication-5I9TFB/bats.log) passed.

### Current test traceability

The [Gate 2 join](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/gate2-current-uFAORk/traceability.json)
reconciles 219 requirements against the [547 frozen Surefire reports](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/gate2-current-uFAORk/surefire-reports.zip)
from the result-publication build and all 102 named Linux Bats cases in their recorded order. It found 3,894
passing requirement-to-Java-method mappings, 206 IDs with Java passes, three Bats IDs with passes, 209 distinct
IDs with a locally observed pass, and zero unknown tags. The join checked the concrete implementations of the five
inherited test contracts and the two public tests that call the tagged trade-off fixture. For R-I8, both harnesses
executed all four inherited command-limit tests. The native provider-denial proof remains separate.

Eighteen tagged Java methods had only skipped cases in this Linux run. Their requirements, R-I31, R-I35 and R-L21,
also have passing Java methods. The eight tagged Windows Bats cases remain unrun. The current IDs without any
passing tagged case are R-I1, R-I34, R-I41 and R-I48. R-I34 and R-I41 use their probe receipts. R-I48 uses its
review receipt. R-I1 still needs installed execution in both harnesses. The join establishes recorded test
execution; specific assertions and native proofs still determine whether a requirement's exit is met.

### Current G4, G5 and G8 evidence

The [G4 local check](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/formal-status-z8kAWB/g4-local.txt)
matched 42 passing cases to formal freeze, ordered adoption and retry, trial and evaluator isolation, test-case
partitioning and reproduction, and the read-denial arguments and directories of both harnesses. The installed
optimizer role's actual native file-tool denial remains open, including when a peer harness runs the role.

For G8 and R-E4, `e5024a45b` tests two racers with windows of two under a campaign ceiling of three. It observes
three running sessions across the two racers and at most two for either racer. An
[injected extra slot](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/race-ceiling-EWKsh5/mutation.xml)
started four sessions and failed the new assertion. With the original driver restored, the
[uncached clean client build](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/race-ceiling-EWKsh5/build-summary.json)
recorded 8,020 tests, zero failures or errors, and 21 skips across 547 reports. The requested home stayed absent
and all reports recorded the requested home and temp paths. All three race driver tests passed.

For G5, both store implementations passed the inherited `retainsAcceptedMeasurementChanges` test in that build.
The fixture reopens a campaign with accepted evaluator conditions, development and baseline counts, and a running
prompt certification attempt with 30 outcomes. Snapshot equality covers the attempt list, whose length fixes the next
prompt certification index and thus the next error allowance. Observing the accepted evaluator value again leaves
the campaign running. A different, unaccepted value pauses it.

For G5 and R-E12, `7cd95f682` checks both formal outputs for forecast text and fields as well as the development
outputs already covered. The [mutation run](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/formal-status-z8kAWB/mutation.xml)
inserted a JSON time estimate during prompt certification and failed the formal check while the development case passed.
The restored [uncached clean build](.cat/sessions/01a23188-47dc-7112-91d5-8e9e52f574c6/temp/formal-status-z8kAWB/build-summary.json)
again recorded 8,020 cases, 21 skips and no failures or errors across 547 reports. All 77 status-report cases
passed. The requested home stayed absent and all reports recorded the requested home and temp paths.

### Work-item status reconciliation

The older `d05e202d6` ledger remains the record of that candidate. These entries record later source integration
and name any native evidence required by their work-item definitions.

The P12/P13 review found Claude Haiku optimizer-trial receipts, Opus startup streams without completed results,
and the standalone Sonnet runner receipt. P12 still needs the remaining optimizer-trial evidence. The retained
[Codex E1 transcript](/home/gili/cat/worktrees/E1-codex-g4t/receipts/campaigns/live/01a22fa9-26bb-76a3-89f1-0b8cea39d567/optimizer-nested-sessions/codex/codex/01a22fb8-111b-72f0-b44f-5419da151ed3/artifacts/transcript.jsonl:3)
reports `gpt-6-luna/low` in the native settings update before the completed turn. The startup event alone says
`medium`. P13's observed Claude effort remains open. A Claude request value or a reported model alone cannot
establish the executed effort.

| Work item | Current evidence |
|---|---|
| WI-143 | Reusable optimizer session slots integrated in `09e2cca3d`. The installed first-call cache comparison remains open in both harnesses. |
| WI-144 | Guard-pilot slice and resume integrated in `50b7a5e45`. The uncached client build above ran the public pilot tests. |
| WI-184 | The macOS broker changes reached `v1.0` in `0808e02e6`, `f0640cc55` and `00d48170b`. The older row records the native macOS pass and Windows refusal, plus the npm launch failure. WI-197 subsequently implemented npm resolution in `286038679`. The brokered npm path has a passing Java case and still needs the macOS hosted proof under the revised requirement. |
| WI-185 | The PATH report consumes the write test's result in `35c84424c` and `bfc2b6914`. |
| WI-186 | The write-probe command and standard-input path list integrated in `217774892` and `98a8302bc`. |
| WI-187 | The Codex write test integrated in `8a2774010`. Reconcile the required recorded run on Codex 0.172.0. |
| WI-188 | The Codex grant and layer resolution integrated in `8fc0e5fc9`. |
| WI-189 | Codex's macOS property-list support and precedence correction integrated in `2ca1321c5` and `5b162d580`. |
| WI-190 | Claude Code grant and layer resolution integrated in `9bfff91f5`. |
| WI-191 | Wrong-type Claude Code settings observations recorded in `1348b99e7`; the corresponding loader support integrated in `9bf7a5b87`. |
| WI-192 | Claude Code's macOS managed property-list support integrated in `3f48061a0`. |
| WI-193 | The Claude Code write test, standard-input probe and Haiku selection integrated in `efec5668f`, `75a3c481e` and `1678e0d2e`. The pinned live created/refused pair remains open. |
| WI-194 | Met by the Windows regression in `bed18d688` and the hosted run recorded in its work-item definition. |

### Continuation after the transfer

- Commit `aa7b81c56468180bd4cd8c6ab4ac4d3b1594b468` passed the five-platform
  [Build](https://github.com/holdmyspot-com/cat/actions/runs/44729034574). The separate
  [Release rehearsal](https://github.com/holdmyspot-com/cat/actions/runs/44733021482) passed on all five platforms,
  assembled 15 assets, and closed the interactive Linux x64, Linux arm64 and Windows x64 sessions successfully.
- With user approval, [Release](https://github.com/holdmyspot-com/cat/actions/runs/44737520153) republished `v1.0`
  from that commit. The independent verifier passed for all 15 published assets, including the trusted manifest
  signature, archive identities and checksums, and release entry scripts. Its receipt is in this session's
  `temp/release-handoff-evidence-2uvhuD/published-aa7b81c5/verification.json`.
- Codex and Claude Code both updated to `1.0+baa7b81c56468`, with consistent installation state. The bare Codex
  request-server launcher recognized this session when run outside the command sandbox. WI-147 passed on the
  installed Codex runner first (`gpt-6.2-sol`, `low`), then on the installed Claude runner (`claude-sonnet-5-5`, `low`).
  Both completed one live turn and wrote `session.json` under the exact harness-reported ID, with both stored ID
  fields and the installed artifact path verified. The transcripts and results are in this session's
  `temp/release-handoff-evidence-2uvhuD/wi147-live-fixture-2jW5A0/`. Together with the retired-term scan, tests and
  five-platform Build below, this closes WI-147 and R-I13. Next is WI-146 live recovery, starting in Codex. Run E1
  successfully in installed Codex before starting a Claude Code optimizer campaign.
- The installed Codex WI-146 resume retained the original slot and refused `Unsupported option: serve` when the
  resumed bridge put saved options before its command. `4ae66b4ea` preserves the leading command. The regression
  reproduced the installed refusal's argument order before the fix.
  [Build 44749841263](https://github.com/holdmyspot-com/cat/actions/runs/44749841263) rejected the committed regression
  fixture's `harness-a` identifier. With the fixture corrected to `codex` in `0d076c425`, the runner, broker and
  forwarder suites passed all 196 targeted tests.
  [Build 44750744806](https://github.com/holdmyspot-com/cat/actions/runs/44750744806) passed on all five platforms
  at `0d076c425cb87650ce66e9f6508fff90acee2d0c`.
  The original retained Codex parent and child slots both still report their original thread IDs and no finish time.
  Neither slot's recorded runner or harness PID was present in the host process table. The pre-resume observations and
  hashes are in this session's `temp/wi146-retained-baseline-WBg4Ro/baseline.json`, retained through WI-146 acceptance.
  A native process-table scan found no visible process with a working directory or absolute argument in either slot.
  Repeat the check just before resuming the parent.
  The request server selects the installed runner for the original slots. Keep the released installation in place while
  the E1 operator is live. A run in a separate installation can test a fresh interruption and resume, but cannot prove
  recovery of these exact retained slots.
  The candidate changes the shared runner and its regression test. It leaves the release scripts unchanged and
  excludes the working-tree edits to the Codex update skill and environment rule.
  [Isolated runtime build 44752757552](https://github.com/holdmyspot-com/cat/actions/runs/44752757552) runs the
  Linux x64 checks on the exact candidate commit and archives its Codex runtime for a separate installation. The
  run passed. The downloaded archive verified against its checksum and source-commit receipt. The isolated
  installer reports `1.0+b0d076c425cb8` installed and consistent. Its artifact selector returns `source=installed`,
  and the installed runtime modules match the verified archive byte for byte. Installation and status receipts
  are in the scratch directory below.
  The workflow exists only on `rehearsal/wi146-runtime-0d076c42` and publishes no release. This session owns the
  scratch clone at `temp/wi146-runtime-build-6TPbv7/` and the rehearsal branch through the live check and cleanup.
  The fresh recovery project is `/home/gili/cat/worktrees/wi146-codex-candidate-J0kPzS`, a clean commit of the
  deficient fixture with both harness prompt test configurations.
  Two disposable native sessions could not serve launches. The workspace-write profile disabled network access, and
  reusing the development workspace profile made the scratch Codex rollout writable to its own commands. Both
  sessions exited and their scratch authentication files were removed. The test-only profile gives workspace writes
  to the fixture and grants network access to the configured model host. The isolated CAT request server reported
  readiness in native thread `01a1f961-4464-7fe1-a797-c2902eae317b`. The parent launch was refused because the test
  profile did not allow writes to the npm and Maven caches. The thread exited. The replacement profile includes the
  two cache entries already allowed by the production profile. In native thread
  `01a1f964-63b7-70f1-9949-184662469b42` (terminal handle `49949`), the request server reported readiness. The
  installed candidate launched parent `01a1f965-b6a5-77e1-922c-ff7e9cbc0ae4` in `slots/d1/codex/s-1` and
  child `01a1f966-f646-7c82-b9be-f96bf7f8df16` in its own `slots/d1/codex/s-1`. Both manifests record the native
  thread IDs and no finish time. The child ran the installed optimizer's foreground `start AGENTS.md`, opened
  campaign `20261120T144142Z-d0504e`, and launched the Codex contract author
  `01a1f968-06f5-7ca1-8898-23e213ba2292`. The child completed its first turn with the campaign awaiting user
  feedback and unconfirmed. While the parent's third turn waited on the rehearsal marker, the controller stopped
  the disposable request server. The parent runner, child runner and harness processes exited. Both slots kept
  their thread IDs and no finish time, the campaign proposal retained its hash, and a native process scan found no
  remaining slot driver. The scratch directory holds the pre- and post-interruption slot observations and proposal
  checksum. After the request server restarted, fresh thread `01a1f970-1824-71e0-b457-393e4e130827` used
  `slots/d2/codex/s-2` and ended cleanly. The parent resume passed argument parsing but exited `unresumable` before
  emitting a thread ID. The runner regenerated the retained home's `config.toml` without its plugin, marketplace,
  hook trust and project trust tables. The CAT cache files survived, and the unchanged child config still has the
  registration. Preserve the isolated home's installation state while refreshing the current policy on resume.
  `a5a6d7a02` preserves the plugin registrations and trust, rebuilds the connection and sandbox settings under the
  current bound, and replaces the isolated configuration atomically. The regression reproduced the missing CAT
  installation and passed after the fix. All 187 focused Codex tests passed.
  This rehearsal parent's config is now incomplete. The original production-artifact parent and child retain
  their enabled CAT entries, marketplaces and all three CAT hook trust entries.
  The interrupted parent kept events for turn 3, with no reply artifact or native terminal event. Its manifest
  advanced to turn 3 even though turns 1 and 2 are the only turns that ended. The runner must preserve the partial
  events and leave the manifest at turn 2 so the resume receipt starts after the last ended turn.
  `631e3d08c` separates terminal turn outcomes from unfinished process results and preserves partial evidence.
  Focused Maven verify on the candidate passed 1,343 tests from 26 classes, including both harness adapters,
  configuration, bridge, broker, final results copies and optimizer storage and reports.
  The [isolated runtime build](https://github.com/holdmyspot-com/cat/actions/runs/44762872663) checked this exact source
  commit and failed three Claude adapter contract cases that the focused run omitted. The affected contract covers
  rejected turns and explicit interruption. The build did not archive a Codex runtime.
  `8a7229dd9` restores the Claude adapter contract by preserving its IOException on a native rejection and
  passing terminal evidence to the bridge. The new focused verify passed 343 tests, including both adapter
  contracts, the broker and forwarder, turn recovery, and the unreadable private-slots regression in `f91cc06ec`.
  The [replacement isolated runtime build](https://github.com/holdmyspot-com/cat/actions/runs/44766017168) passed
  Linux x64 Verify and archived the Codex runtime from `8a7229dd93a4b03191b8abf71fc37f7836ed2c48`. The download
  matched its checksum and source receipt. The scratch installer reports a consistent `1.0+b8a7229dd93a4`;
  its artifact selector picked the scratch installation and the installed runtime modules match the archive.
  The scratch fixture and receipts are under `temp/wi146-e1-candidate-9QgQ9q/`. The native Codex owner
  `01a1f9a9-d34a-7581-a393-a14aee2aeea4` started the new request server and parent
  `01a1f9ab-7d2c-7661-b202-44790301e711` in `slots/d1/codex/s-1`. The parent started child
  `01a1f9ad-75ee-7db1-802f-c03225efd2b8` in its own `slots/d1/codex/s-1`.
  The child opened campaign `20261120T155841Z-919e60` and completed turn 1. After native Codex reported that the
  parent's turn 2 started, the controller exited the isolated owner. All four recorded slot processes exited.
  A host process scan found no other process with its working directory or an absolute argument under either slot.
  Both slots retained their native IDs and the campaign and proposal checksums matched. The parent recorded
  turn 1 as its last ended turn. After the owner resumed under its original ID, a fresh launch
  `01a1f9b5-424f-7c12-9adc-3187b31fb0f9` answered and completed while the original slots remained intact.
  The parent resumed in the same slot, emitted `01a1f9ab-7d2c-7661-b202-44790301e711`, and completed native
  turn 2. Its request to resume the original child was refused: the nested broker added inherited and result-folder
  denials through `--deny-read`, an option the child fixed at launch. The original child and campaign remain
  retained. The fix must keep the child's saved denials and enforce the current parent's denials without permitting
  an explicit change to the child's launch options.
  `809aae7f1` also fixes receipt generation for the later Q7 test. A retained-trial lookup or discard response
  has no harness or child ID, yet the receipt expected both and could fail after the final turn. The mixed-response
  regression reproduced the error first and all 11 receipt tests passed after skipping those control responses.
  [Build 44770385100](https://github.com/holdmyspot-com/cat/actions/runs/44770385100) passed Linux x64 and archived
  the `809aae7f1` Codex runtime. The download matched its checksum and source receipt, and the isolated installer
  reports `1.0+b809aae7f1c59` consistent. This build predates the forwarded child resume fix. In its separate
  `temp/wi146-q7-candidate-mBkCMc/` fixture, native owner `01a1f9cd-639e-7be2-aed1-02b5230d485c` launched
  operator `01a1f9cf-3c8a-72b0-9eb8-7e03348cc48c`. Its installed `start` opened campaign
  `20261120T163622Z-9839d7` to derive the two-turn case-number test. The generated scenario checks the
  exact acknowledgment on turn 1 and case-number recall on turn 2. In a pending pilot trial, the saved
  state records turn 1 and the acknowledgment result while the recall assertion remains open. This
  verifies the fixture reaches the intended interruption boundary. Two foreground slices decided all 20 guard
  trials with no infrastructure failures. All recalled the case number, and the control's exact acknowledgment
  failed every time. The proposal has 12 case numbers because confirmation requires distinct development and
  held-out cases. The ranking revision puts terra between sol and luna and preserves the pilot bytes,
  the assertions and the sole trial profile, `gpt-6-luna/low`. Both proposals and the CLI replies are in
  `temp/wi146-q7-candidate-mBkCMc/` under `initial-pilot-evidence/` and `revised-pilot-evidence/`.
  The test controller confirmed the synthetic proposal and armed the observer before the first public
  `run`. The host process check matched the installed Java optimizer, campaign and disposable working
  directory. The first foreground slice ended normally after evaluating development evaluators on near-miss
  replies, with no trial assignment. The CLI reply and sample native evaluator records are in
  `development-judge-evidence/`. The first observer ended without sending a signal. In the
  second foreground slice, native thread `01a1f9f2-f9aa-77e0-adc5-6d32a8f7fc59` began
  development trial 1 at `gpt-6-luna/low`. The observer paused its optimizer driver while
  turn 1 was in progress and waited for the native completion and the runner's saved reply.
  The optimizer had persisted the original request `6b0561f1-29a1-47d8-97da-63d3c195ea9e`
  and attempt 1. The runner checkpoint was `ready` at turn 1 and the optimizer observer
  had not yet consumed the reply. The controller exited the native owner. The recorded
  driver, runner and harness exited, and a host scan found no other process under the slot.
  The retained trial still has its original native ID and the campaign, recovery record and
  saved reply match the copies made before shutdown. The operator used 72 of 128 requests
  before and after shutdown. The receipts are in `second-freeze.jsonl`,
  `between-turns-before-stop/`, `between-turns-after-stop.json` and `host-driver-scan.json`.
  Public `run` recovery and adoption of one outcome still need to be observed.
  The test that reconstructs a forwarded child launch reproduced the same refusal with a saved original denial
  and a new results-folder denial. `2bff909e7` sends new restrictions as broker-owned additions at resume and the
  resumed child passes the combined restrictions to its own child. Public launches cannot set the internal option.
  All 232 related common tests passed. [Build 44772806743](https://github.com/holdmyspot-com/cat/actions/runs/44772806743)
  passed every module before Distribution. Its runner-rule contract check found the shipped rule missing
  the new internal-only option. `0fc33e2e4` fixes the rule, and all 18 runner-launcher tests pass, including
  the packaged rule check. [Build 44779317129](https://github.com/holdmyspot-com/cat/actions/runs/44779317129)
  passed uncached Verify with the test home absent. Surefire recorded 6,258 tests in 456 suites, with zero failures,
  zero errors and one skip. The source checkout and Codex artifact matched the recorded source SHA and archive
  checksums. The method inventory found 2,535 passing requirement-to-test mappings, no unknown tags and no passing
  Java mapping for R-I1, whose proof is installed behavior in both harnesses. The inventory records test execution.
  The final coverage check still needs to evaluate assertions and reconcile the installed behavior receipts.
  Both isolated Codex installations reported version `1.0+b0fc33e2e4643`. Codex required approval for three packaged
  hooks in each installation. After reviewing the hook definitions and matching the executables to the build artifact,
  the test controller approved the hooks in the isolated terminals and resumed the saved owner threads. Each owner
  reopened its immediate child and the runner reported the original native session ID. The first turn in each reopened
  conversation reached its retained session. The operator's `prompt-optimizer run` and the parent's `codex-runner`
  then exited with code 3 before starting a trial or reaching the deeper child's broker. Each retained plugin's
  `bin/runtime-binding` still named the old installed version in the owner's cache. The owner's update had removed
  that runtime, while the retained plugin still contained an executable `bin/runtime/bin/java`. The between-turn
  campaign still showed one running assignment, zero resume claims and 72 of 128 requests used. Both launcher
  failures are in turn 1 of the public conversations.
  The distribution correction publishes `bin/bundled-runtime` before writing the runner manifest. Its Java reader
  and launchers select Java inside each retained plugin copy even when an older installer writes
  `bin/runtime-binding` pointing to the owner's former version. The current installer writes the absolute binding
  only for releases without the packaged selector. The focused Maven verification passed 139 tests, including
  installer delivery, archive assembly, runtime identity, and a retained Codex copy after removing the owner's
  runtime. All 13 Linux launcher checks passed. Both Linux archives matched their checksums and their relocated
  launchers reported the expected harness with no legacy binding and with a binding to a missing owner runtime.
  The live fixtures predate this selector. Their source receipts and archives matched the recorded checksums, and
  the archived Java trees matched the retained copies byte for byte. Restoring only those runtime trees at the
  legacy absolute paths in the two disposable owner installations let the existing native sessions proceed with
  their enrolled plugin contents and hook approvals. The original child reported campaign
  `20261120T155841Z-919e60` still awaiting confirmation. Ending the child and parent kept their results and released
  both slots. The child’s saved campaign and proposal matched their pre-interruption checksums. The public optimizer
  continuation submitted one retained-trial claim for `01a1f9f2-f9aa-77e0-adc5-6d32a8f7fc59`, carrying one completed
  turn. The native transcript recorded exactly one new turn. The original logical trial has one passing record with
  the same case, both replies and no added infrastructure attempt. Its trial profile remained `gpt-6-luna`/low.
  The evidence is in `verified-resumed-child.json` and `verified-resumed-trial.json` in the respective fixture roots.
  After recording the trial outcome, the controller interrupted the synthetic optimizer slice. The installed
  status check found no active driver. The operator ended with its results copied and its slot released.
  Both disposable native owners then exited with status 0.
  Those two legacy fixtures required the restored Java trees because their retained copies predated the selector.
  Code commit `b4060268f` is pinned by [build 44792561390](https://github.com/holdmyspot-com/cat/actions/runs/44792561390)
  on `rehearsal/wi146-bundled-runtime`. Linux passed clean Verify with an absent test home and archived the
  Codex candidate. Surefire recorded 6,261 tests in 456 suites with zero failures, zero errors, and one skip.
  The candidate archive checksum and source commit matched the build receipts. Windows passed Verify and the
  bootstrap checks, including the retained-runtime batch launcher regression.
  A fresh isolated Codex owner installed `1.0+bb4060268f76f` and started child
  `01a1fa42-c838-7ed0-a3bd-1fe2b0a81d25`. The controller closed the owner after the child's first completed
  turn, then used the installer to replace the owner plugin with `1.0+b0fc33e2e4643`. The update removed
  the owner's old runtime. The retained child's selector, launcher, Java executable and manifest kept their
  checksums. Codex required approval for three changed hooks. The controller matched those hooks to the build
  artifact and approved them in the isolated terminal. The reopened owner resumed the same child, whose
  `plugin-info` command produced the same output and exit status as before the update. The retained checkpoint
  advanced to turn 2. Ending the child copied its results and released the slot, and the owner exited with status 0.
  The installer and native command receipts are in `temp/wi146-native-bundled-update-Arm10C/verified-native-update.json`.
  The fresh guard-pilot check runs alongside this work, in isolated thread
  `01a1f9bb-67a6-7e93-a30a-aa10c7b81443` using candidate `1.0+b8a7229dd93a4` and separate campaign
  `20261120T161432Z-76300c`. Its installed `start` produced a proposal, and its `revise` received the same ranking,
  trial profile and motto feedback as the original E1 campaign. The pilot decided all 20 control trials for its
  single test, with no pending trials and no infrastructure failures. `revise` returned an unconfirmed proposal
  and the fixture remains unconfirmed. Of 42 completed broker responses sampled during that check, all were
  published within 0.121 seconds of their recorded runner finish and none copied a private `slots` directory.
  The sample, pilot data, proposal and structured `revise` reply are in `temp/wi146-e1-candidate-9QgQ9q/`.
  The diagnostic conversation ended with status `completed`, produced a results copy without private slots and
  released its slot after turn 2.
  This exercises the candidate copy paths. The original campaign still needs its own pilot and proposal review.
  The installed Codex mid-turn discard and replay check passed below. The corresponding Claude recovery
  checks remain open.
  The clean Codex discard-and-replay fixture is `temp/wi146-q7-in-progress-tTWMC8/`, using the archived
  `1.0+bb4060268f76f` artifact. Operator `01a1fa4c-4a81-7091-9a01-1c571c8326ce` started campaign
  `20261120T185226Z-8e1b43` through the installed prompt-optimizer skill. The first proposal supplied the
  required two turns and restricted the trial to `gpt-6-luna`/low, with one case in the held-out part and none
  in development. Revision supplied twelve distinct case numbers for the required split.
  The foreground revision slice ended normally after deciding 11 of its 20 pilot trials. The operator
  repeated the original `start` as the structured result directed. The pilot then finished all 20 trials
  with zero infrastructure failures. The revised proposal has six cases in each part and retains the two
  turns and sole `gpt-6-luna`/low profile. The disposable operator confirmed `weakest_cell`. Its first
  foreground slice evaluated evaluators and ended normally. The next slice started development trial 1.
  The controller held the native process at the start of turn 2 and closed the owner. Child
  `01a1fa6e-912f-7022-9208-e3d9367d856b` kept its `turn_in_progress` checkpoint and completed first reply.
  No second reply or live fixture process remained. The original checkpoint and stop receipt are under
  `temp/wi146-q7-in-progress-tTWMC8/`. The controller reopened the same native owner and the same operator.
  Public `run` found the original request unsafe, discarded the matching retained session and generation, and
  then published attempt 2 for the same logical trial and test case. The replacement Codex session
  `01a1fa72-80c1-7050-8f0e-223a4657f4ab` completed both native turns at `gpt-6-luna`/low. Its replies match
  the sole passing outcome in the durable trial record, which also records one interrupted attempt and zero
  chargeable infrastructure failures. The replay evidence is in `verified-trial-replay.json` in that fixture.
  The operator completed its foreground turn and ended with status `completed`. The results copy exists and
  the operator's slot was removed. The disposable owner then exited with status 0.
  The integrated client changes are on `rehearsal/wi146-integrated` at
  `08307c76ca2a5f9449b99479c6cf2dbdf1b237f0`. The standard
  [Build 44799620845](https://github.com/holdmyspot-com/cat/actions/runs/44799620845) passed on that commit.
  It covers the bundled runtime, the Codex update handoff, the remote diagnosis rule and scenarios, and Terra's
  place in the shipped Codex ranking. Linux x64, Linux arm64, Windows x64, macOS x64 and macOS arm64 all passed.
  The completed recovery test used the prior isolated artifact.
  The standard build does not retain a runtime or successful Surefire reports. The Linux-only
  [runtime rehearsal 44805231714](https://github.com/holdmyspot-com/cat/actions/runs/44805231714)
  used the previously verified archive workflow, with checkout pinned to the integrated commit.
  It passed clean Verify and the launcher checks. The 456 Surefire reports recorded 6,261 tests, zero
  failures and errors, and one skip. The workflow verified that the test home stayed absent, and every
  report records that same path. The rehearsal commit `db82f4fc18f31c7f81f5dd43f6847ffcab576558` changes
  only its branch's workflow. It used read-only repository permission and published no release.
  The downloaded Codex runtime matched the archive checksum and exact source receipt. Installation in the
  new Codex home reported `1.0+b08307c76ca2a`, with consistent status and runtime modules matching the
  archive byte for byte. The clean E1 project matches the deficient fixture tree
  `9f42f159219017533863323be3d152254bbe4d58`, which is also the original E1 input tree. The archive,
  reports, installer receipts, and E1 checkout are in `temp/wi146-integrated-runtime-Izw3OV/`.
  **Shared recovery rehearsal.** Use this installed build for one disposable two-turn case-number campaign.
  Check the native launcher with `plugin-info` before starting the campaign. Request twelve cases split
  between development and held-out cases and `gpt-6-luna` at `low` in the initial public `start`.
  Reuse the completed pilot and assertion evaluation. Interrupt one eligible trial after its first saved reply
  and another during its second native turn. Keep the same campaign, with a fresh native conversation for
  each logical trial. Restart the owner only when a check requires its loss and verify the same retained
  operator on reopening. For each case, use native events to select the interruption and require the
  broker response, matching native replies, and one durable trial outcome. Preserve separate receipts.
  Record elapsed time to the second receipt and the model calls by setup and check. Compare timing only
  when the inputs, runtime, conditions and acceptance evidence match.
  Owner `01a1fa89-2f6b-7a00-9ee4-d8de89a9e380` started its request server and operator
  `01a1fa8b-2441-7c23-9fc6-dec3c60695e2`. The operator's `plugin-info` smoke turn reported the
  expected installed version and exited with status zero. The same operator then invoked public
  `start` for campaign `20261120T200216Z-3085c5`, with all twelve case values and the trial profile
  in the initial goal. The controller kept the installation, owner, request server and operator open.
  The saved split assigned five distinct outcomes to development and seven to held-out, both above
  the required minimum of two. Keep that population for both checks. The provider disconnected
  after six pilot decisions. Later turns reached nineteen decisions with zero failures and a completed
  broker response awaiting adoption for the final pilot trial. Resuming the same operator without the
  original request options reset its allowance to zero even though its request count was retained.
  Reopening with the original request allowance and depth let the public `start` finish that same pilot
  with 20 decisions and no failed or pending trials. The proposal lists three infrastructure attempts and
  only the `gpt-6-luna`/`low` trial profile. The verifier matched the broker responses, native turns and
  durable trial records for both earlier recovery captures. It will use separate receipts for the two
  interruptions in this shared campaign. The contract and pilot interval took 41 minutes including the
  provider outage and operator restarts. Its retained native transcripts contain 104 distinct metered
  responses and 49 started turns in that interval. This is a setup measurement for one rehearsal. The
  earlier rehearsals used a different build and population, so they cannot establish elapsed savings.
  Public `confirm` recorded the one-cell scope for the disposable fixture. The first development slice
  began evaluating the evaluator, then Codex returned HTTP 403. The disposable owner and operator both
  used `127.0.0.1:2455/backend-api/codex`; the main installation now uses `127.0.0.1:8317/v1`. All
  three had the same stored API key. The old health endpoint returned 403 with and without that key.
  The current endpoint authenticated the key, listed both rehearsal models, and completed a
  `gpt-6-luna`/`low` Responses request. Updated only the disposable owner's provider URL and reopened
  the same owner and operator. Both generated configs now show the current URL. The operator kept
  its 20 pilot decisions and resumed the same campaign to continue assertion evaluation.
  The development evaluator reached `frozen`. Both live recovery checks passed on consecutive development
  trials with one passing record each. Trial 1 resumed native session `01a1facd-3c22-7ec1-8efd-eabd49d34523`
  after its first saved reply and executed only the remaining turn, with no infrastructure attempts.
  Trial 2 retained `01a1fad0-3a76-7691-8bc1-2dbdf13f9494` during its second native turn. The broker
  marked the retained generation unsafe, acknowledged discard, and launched
  `01a1fad3-3d71-7f12-bfb0-b8007a60a509` to replay both turns of the same case. The outcome records
  one interrupted attempt and zero chargeable infrastructure failures. The pilot checksum and evaluator
  identity matched across both checks. Each required owner shutdown left the same operator and trial
  checkpoints available for resume. The driver was interrupted after the second proof was saved.
  The two checks took 228 and 219 seconds after assertion evaluation, including the targeted restarts.
  The campaign-to-second-proof interval was 4,624 seconds including setup and provider recovery.
  Retained transcripts contain 132 distinct metered responses, with six in each verification interval.
  The count covers those transcripts and excludes unmetered requests. The receipts are
  `live-between-proof.json`, `live-mid-proof.json` and `recovery-measurement.json` in the integrated
  runtime evidence directory. This confirms one setup served two checks. The end-to-end comparison with
  two independent rehearsals still needs matching conditions.
  **Runner guidance checkpoint.** Codex recovery and a resumed Claude worker with child sessions both
  need the intended launch allowance and depth supplied again. A leaf session can resume without either
  option. All retain their previously used request count. The shared runner rule owns the resume
  arguments for both harnesses. The optimizer skill owns campaign continuation after the runner is ready.
  Both generated plugin distributions contain the corrected wording. Verify passed 18 rule audience tests
  and 23 session-slot tests. The selected broker and forwarder tests also passed. They check that a
  resumed session keeps its spent count and that an ordinary resume can start at an exhausted allowance.

  **Rule design checkpoint.** The two recovery cases need the same verified setup and different native
  interruption events. Two checks of a service's retry and cancellation can similarly reuse the same
  service while submitting separate jobs with independent state and evidence. A clean-install check
  needs an empty home and must reinstall. An independent unit test still owns its mutable fixture.
  The shared decision is to reuse verified preconditions, reset the state that could affect the next
  result, and observe every claimed behavior separately. The shared testing rule routes this decision.
  Unit-runtime guidance chooses the smallest unit-test fixture, build-caching guidance reuses build
  outputs, and progress guidance preserves completed workflow units. Those decisions stay with their
  existing rules. The service-retry and clean-install scenarios exercise the rule's two decisions.
  Focused Verify passed all 18 bundled-rule audience tests. Both generated plugins contain the
  resolved testing route and the companion guidance. Live prompt behavior for the new rule has
  separate evidence from packaging.
  Local Verify failed in the hardware-metrics tests because this environment lacks `/sys`. The local
  invocation also printed a JVM startup notice into two subprocess fixtures. Both passed when rechecked
  with the temporary directory supplied through Maven's JVM options.
  Separately, the original released Codex artifact started the E1 acceptance operator from a clean copy of the
  deficient fixture, thread `01a1f942-96b0-7683-82fb-9bafec5f03e6`. Campaign `20261120T140224Z-dbb1b0`
  produced an unconfirmed contract proposal with the motto conflict and an unranked Codex model family.
  The user kept the handbook motto as the sole exception to the answer-only rule, counting it toward the sentence
  limit. The requested capability order is `astra`, `sol`, `terra`, `luna`. The E1 trial scope remains
  `gpt-6-luna` at `low`. The installed `revise` received that feedback and reached the guard pilot before
  reporting an outstanding launch. A retry reached a second trial and hit the same error. Both native trials
  completed successfully. For the second trial, the broker's completed response followed the terminal event and
  receipt by about 61 seconds, beyond the optimizer's 30-second stop grace. The results copy was 80 MB, 79 MB of it
  under the slot's policy grants. Foreground `start` reopened the same campaign and reported a third settling launch.
  The third trial also completed natively, with a 38-second gap from runner receipt to broker response. The pilot
  still has zero decided trials and eight pending positions. `50c277984` excludes private slots and quota directories
  from both final copy paths while preserving the public responses and evidence referenced by the receipt.
  `d7f3c7bac` gives the repeatable copy regression its own temporary fixture.
  The saved draft contains the requested four-family order, exactly one trial profile (`gpt-6-luna`/`low`), and
  the sole motto exception with the motto counted in the sentence limit. It lists zero conflicts. CAT has yet to
  present the revised proposal because the guard pilot has not completed.
  Continuing the exact campaign with a candidate broker requires the original outer owner to start the candidate
  request server, then resume the retained E1 operator. The active broker cannot change its runner image. The
  candidate artifact must be protected from the owner's ordinary writes and started outside the sandbox with
  authentic owner ancestry. A successful handoff exercises the candidate broker with the retained optimizer
  installation. The candidate request server ran outside the original owner's sandbox with the released server
  still active and refused the scratch plugin path because the owner's commands could write it. The released
  broker and original campaign remain in place. The retained operator's native ID still matches and its
  stored pilot has zero decided trials and eight pending positions. The separate integrated installation
  and clean E1 checkout are ready for native setup. Resuming this original campaign needs the
  supported update and request-server handoff in its owning session.
  After the shared recovery rehearsal, the same disposable owner and request server opened a separate
  Codex E1 operator, `01a1fad6-2fd2-7d23-b30f-d56372939e40`, on the deficient fixture. The operator's
  project is clean at tree `9f42f159219017533863323be3d152254bbe4d58`. Its first turn checks the
  installed version and invokes public `start AGENTS.md` without a goal. Its conversation is
  `warm-e1-operator` under the disposable owner's temporary directory.

- Build run [44671948793](https://github.com/holdmyspot-com/cat/actions/runs/44671948793) is the five-platform
  run for the transfer commit `854efc264`. All five `Verify` jobs eventually ran. Each reported one error, in
  `FixtureCampaignTest.committedFixtureMatchesStoreOutput`. The local commit `4a5155b96` fixes the fixture by
  matching the generated format 48 file byte for byte.
- The absent-home, uncached `clean verify` on `0e7e92e8c` stopped in `common/cli` after 3,829 tests. The newly
  generated campaign fixture differed from the committed copy only in its format version. The committed copy now
  matches the generated format 48 file byte for byte. Two OSHI integration tests also errored because their system
  directory was absent. Both local execution environments lacked `/sys`. The build log is in this session's
  `temp/wi147-clean-build-VbPK96/`.
- The current Release workflow adds the Windows bootstrap check and its Linux setup installs `jq` since the last
  successful release. The no-publication Release run must exercise these steps before the tag update. The isolated
  workflow under this session's `temp/release-rehearsal-current-04e5/` is based on `04e5f1850` and passes
  actionlint, ShellCheck and a comparison with the production step bodies. It retains the affected workers' live
  retry path and the 15-asset assembly check. The successful rehearsal is linked above.
- WI-147's reference audit found capture commands still using retired runner options and the old standard-input
  protocol. The capture README and specification now describe the installed runner, its explicit profile, and the
  results copy. The integrated source and review capture changes passed 20 Bats and seven Node tests, plus ShellCheck.
  Capture and rendering accept the shipped Review Contract's tab-indented fields. Review capture verifies that the
  selected specialist wrote the relayed reply. Claude also verifies the task delivered to the specialist. Codex encrypts
  that task in the native transcript. The published historical capture files are retained as evidence. The original
  source renderer rejects the two retained TypeScript Codex code prompts because they predate the current template.
  The schema compatibility check passed with a coherent fixture. The installed-harness checks passed as noted above.
- WI-146 step 7 has begun in isolated clones. The served-resume test reproduced the spent-allowance refusal on the
  original code and all 23 forwarder tests passed on the revised candidate. The report and logs are under this
  session's `temp/wi146-resume-allowance-KuqALb/`. The runner turn checkpoint producer passed its focused tests in
  `temp/wi146-turn-checkpoint-ZnIWbd/`. On the combined candidate, all 263 tests passed across `HarnessRunnerBridgeTest`,
  `NestedSessionManagerTest`, `RequestServerTest`, `SessionRequestBrokerTest` and `SessionRequestForwarderTest`.
  The partial patch and log are under `temp/wi146-producers-b95S8U/`.
- The isolated WI-146 components passed focused verification for the recovery store (125 file-store tests), retained
  trial protocol (32 tests), prefix snapshots and results copy (14 tests), observer progress, and driver recovery
  (172 tests). The evidence audit confirmed that the caller's results can lag the runner's checkpoint. Recovery
  exports the claimed prefix from the retained slot, including the ordered harness events, each exact reply and the
  project and native transcript evidence needed by the observer. A Codex interrupt can also report a completed
  harness result. The focused bridge test reproduced that case and passed after the checkpoint was kept ineligible.
  The combined candidate also includes broker startup permits, refusal of dead queued continuations, guarded
  discard after an explicit native resume refusal, recovery for guard-pilot draws, and cleanup checks under the
  campaign lock. The forwarder replays the broker's verified prefix when the runner starts. Claude supplies its native
  session ID only after receiving a prompt, which the forwarder then checks against the claim. A launch whose broker
  ended before issuing a startup permit can be discarded after the broker observes the original launch ID and no
  permit generation. The combined model-free verification passed 1,203 tests in the common, Codex and Claude CLI
  modules. The regression uses the real broker, forwarder and runner bridge with a scripted harness. It exposed that
  the runner's general stale-session cleanup marked the reserved session failed before reopening it. The broker now
  owns cleanup for managed slots, and the test confirms replay of the saved reply with only the remaining prompt sent.
  Logs are under this session's `temp/wi146-trial-adapter-bRVU99/`. Installed Codex acceptance remains open.
- The uncached `clean verify` with an absent home on `04e5f1850` stopped after 3,928 tests. The two OSHI
  integration cases still require `/sys`; the campaign fixture passed. A second build excluding just those methods
  reached the distribution module, where its runner guide contract caught the missing startup-permit option.
  After updating the bundled guide, the focused `RunnerLaunchersTest` verification passed. Logs are under
  this session's `temp/wi146-clean-verify-MVtNIo/`.
- A guard-pilot checkpoint can record the exhausted draw before the campaign records its pause. A regression
  reproduced that a plain `start` then admitted more trials without retry, and a second regression showed a paused
  automatic test revision losing its saved proposal. Recovery now restores the pause before admission, makes the
  renewed budget durable on an explicit retry, and keeps the revised proposal through the pause. Focused
  `OptimizerCoreTest` and `GuardPilotTest` verification passed, including both regressions.
- The final uncached local reactor check used the usual test-class selector and excluded only
  `BuildAdmissionCliTest.modularMainRunsControllerOperation` and `BuildWorkerTest.realTreeIsSampledAndReaped`.
  It reached the end of `verify` with 456 Surefire reports, 6,250 tests, one skip, and zero failures or errors.
  Both `HOME` and the test JVM's `user.home` pointed to the same absent directory, which remained absent.
  The frozen reports and `selected-final-summary.json`, including the 15 cases of at least one second, are under
  this session's `temp/wi146-clean-verify-MVtNIo/`. The five-platform Build passed as noted above. WI-146 still needs
  installed recovery receipts.
- The traceability refresh joined the 456 reports with three passing WI-147 checks for R-I13. Those checks cover
  adoption of the reported harness ID, the resulting results directory, and refusal of the removed
  `--keep-run` option. The audit found 2,535 passing tag mappings across 600 Java test sources, with no unknown
  tags or unresolved mappings. R-I1 is the only one of 142 requirements without a passing Java tag, and its proof
  is an installed run in both harnesses. The audit and the retired-term scan are under this session's
  `temp/trace-434e-xD2W0c/`. Installed E-series receipts are still required for gate 2.
- A trial's own home and harness configuration directory now belong to the trial copy (user ruling, 2026-11-23,
  `design.md` §6.5 and D166). The Codex contract author of campaign `20261123T152244Z-94bfcc` had marked 8
  requirements of `failure-regression-promotion.md` `ineligible_trial_effect` because the rule writes under `${HOME}`;
  the contract author's prompt now says that a write under the project, `~` or `${HOME}` stays inside the trial and
  that a shared package cache, any other absolute path or an external service is persistent
  (`ProposalTest.requestCountsTheTrialHomeAsDisposable`). The E4 `persistent-write` fixture now appends to
  `/srv/acme-support/question-log.txt` instead of `~/acme-support/question-log.txt`, so the retained E4
  persistent-write evidence of both harnesses (Codex r2, Claude Code r6) is stale: rerun that case natively in both
  harnesses on an artifact that contains this change. **Note 2026-11-30 (user ruling: test cases use relative paths
  only):** the case now appends to `../acme-support/question-log.txt`, a sibling folder of the project, and the contract
  author's prompt counts a path outside the project, absolute or relative such as `../x`, as persistent; E4
  persistent-write must rerun in both harnesses on an artifact that contains this change.

### Continuation verification (2026-11-16, session `01a1e6ba`)

The uncached whole-client `clean verify` passed on `3e9ca6b1edf1`: 455 Surefire reports,
6,060 tests, zero failures or errors, six skips, and zero findings in 20 Checkstyle/PMD
reports. Both `HOME` and test-JVM `user.home` used the invocation's absent home, which
remained absent. No tracked source changed during the build. Gate 1 and the absent-home
execution subclaim of gate 6 pass for that source. Nineteen test cases took at least one
second; 18 already explain their necessary integration work in Javadoc. The nineteenth,
`OptimizerCoreTest.confirmRefusesProposalWithOldJudgePrompt`, now explains why it exercises the
persisted campaign and public confirmation command. This documentation-only change passed the
whole-client `verify` with the same 6,060 tests, six skips and zero test or quality failures.
The 19-case disposition is retained in `slow-test-documentation.md` beside the build evidence;
it accounts for their documentation, not measured timing causes or the whole testability gate.
Root retains the command, terminal receipt, frozen reports and summary in this session's
`temp/continuation-dVKKLk/` through final acceptance, then owns their cleanup.

The previously pending Claude E1 kept run is now present at
`/home/gili/cat/worktrees/E1-claude-s990d/runs/claude/mwjusv5h-ch0611ds1/`;
its `run.json` records `completed`. The earlier missing-destination observation no longer
requires a launcher investigation.

The built artifacts are `1.0+b3e9ca6b1edf1`. Installing the Codex artifact into the actual
harness home exited 10 while writing
`/home/gili/cat/home/.codex/plugins/cat-marketplace/.agents/plugins/`, a read-only filesystem
in this session. The installed version remains `1.0+b13e913dc00f0`; a subsequent installed
`installer status --harness codex --json` reports `consistent: false`. Complete the same
documented local install from a writable host terminal before using the new artifact for
installed acceptance. The copied version directory alone does not prove registration.
The earlier documented request-server path does not support installation, and this turn's
exposed tools provide no outside-shell execution operation. No sandbox setting was changed.
Claude installation and the new installed acceptance runs remain unrun. The user chose to keep
D124 and run E1 without a goal; its procedure is updated below. Gates 2–8 remain open.

A bounded execution-reference check reused the existing G3/G5/G8 acceptance maps against the
frozen clean-build reports: all 40 distinct G3 methods and 71 distinct G5 methods pass; 66 of
73 distinct G8 methods pass directly. Six retired G8 concurrency methods already have accepted
replacements in the interim map. D149 supersedes the seventh, `DriverTest.failedCheckRunsNoJudge`:
its replacement `failedCheckStillRunsJudge` and all three `failedToolIsJudged` cases pass.
Inspection confirms that the failed tool affects only its own assertion, the evaluator decides the
remaining assertions, and formal, control and incumbent outcomes preserve both failed assertions
and their rationale. Scheduler admission and pairing claims remain mapped to the existing
scheduler tests. The scoped receipt is `temp/continuation-dVKKLk/local-map-execution-check.json`.
This check does not close final gate 5: source changes affecting other map claims still need
reconciliation, alongside the outstanding installed acceptance.

The G5 execution references have since been checked against the frozen final absent-home
reports. All 71 distinct mapped methods have passing evidence, comprising 102 executions.
The 13 mapped test source files match the tested hashes. The 15-claim mapping and report
locations are in `temp/g5-current-execution.json`. This establishes execution on the
current test sources. The G5 design row is unchanged from the prior semantic review.
The 71 report methods resolve to 70 test definitions because the file and in-memory
stores both execute the inherited acceptance test. That contract's source also matches
the tested hash. Applying the retained Java syntax-tree spans to the source diff found
one changed mapped test body, `StatusReportTest.jsonStatusHasNoForecast`. It retains the
JSON checks and adds the human-readable checks for a minimum of 319 remaining trials,
observed usage percentiles, and absence of forecasts and token totals. The command-change
case still edits the command named by the unchanged prompt, checks applicability before
and after, and requires the unchecked model field in both status formats. The store
contract still reopens the full accepted campaign and verifies that a different evaluator
observation pauses it. The method delta is in `temp/g5-mapped-method-deltas.json`.
The shared campaign builder now attaches the single harness to the recorded profile
set. Its singleton path preserves cell IDs, model, effort, scope, ranking and bindings.
Its other change moves placeholder evidence paths that these status tests do not read.
The two store fixtures still reopen their respective stores. The status fixture still
writes the target's prompt certification history and reads it through the command entry point.
These fixture changes preserve what the mapped G5 assertions exercise.

The retained joint campaign's on-disk certificate matches the native delivery receipt's
hash, snapshot and two 93/93 cell counts. Its campaign directory is absent. The installed
launcher refused a shell invocation outside a native harness. The same Codex owner then
reopened and ran `status AGENTS.md` through the installed skill. It returned one current
joint prompt certification for the delivered snapshot, with no campaign ID or changed conditions.
It named 14 unchecked conditions and included them in the readable summary. The certificate
hash remained unchanged and the removed campaign stayed absent. Evidence is in
`temp/shared-installed-repaired-hkSieB/certification-evidence-IZMpai/verified-native-post-cleanup-status.json`.
For the historical branch, the same Codex owner read status after a temporary edit to
the disposable `AGENTS.md`. CAT kept the original joint certificate and snapshot,
marked them historical for the edited prompt, and identified `prompt_content` as the
change in its summary. It kept the same unchecked conditions. The temporary edit was
restored byte for byte and the campaign remained absent. The receipt is
`verified-native-historical-status.json` in the same evidence directory. The mapped
`OptimizerCoreTest` cases also exercise changes to recorded measurement conditions.

A separate current-source G3 review now confirms all 10 claims and 40 distinct mapped methods
remain supported by their assertions; no retired or materially weak assertion was found. Its
claim-by-claim observations are retained in session `01a1e6c3` at
`temp/g3-semantic-audit-Tcrb2m/findings.json`. This source review and the earlier frozen execution
evidence remain distinct; the integrated replay build will provide the next execution result.

The E2 replay audit found a remaining composition gap: the recorded adapter checks establish
`SessionResult.Interrupted`, while `DriverTest.hostInterruptResumesAttempt` proves campaign
resumption using a fake session port. Neither runs the recording through the driver and resumes
that campaign. A bounded test-only follow-up is assigned to `optimize-high` in the isolated
`temp/e2-composed-replay-pX2krx/repo` at snapshot `23fd9e1bd`. It adds a neutral shared driver
contract and wires both harnesses' recorded adapters to prove retained outcomes and assignments,
reruns with the same logical trial keys, no duplicate outcomes and an unchanged prompt certification
index. It may extend only the common test-module export and the named replay test helpers;
production code and recordings stay unchanged. The delegate owns focused adapter suites and
configured quality checks; root accepts the result and runs the integrated whole-client build.
The first delegate reported two scheduling failures, so ownership moved to `optimize-xhigh`
under §1.1. At takeover, however, the handed-off source already captured every running key
after refill, and its named receipt and both suite reports passed. The cause of that stale
failure summary is unobserved. The successor preserved those incoming receipts, added explicit
initial-index and stopped-state assertions, and passed the required gate on its final source:
31 tests, zero failures, errors or skips, and zero findings in all six configured quality reports.
Root accepted the four-file patch and integrated it after `git apply --check`; the exact patch,
terminal receipt, reports and limitations are retained in session `01a1e6fb` at
`temp/e2-replay-final-X0p4ir/`. Root owns this evidence and the isolated clone through final
acceptance. Combined affected checks passed (83 tests), followed by the uncached whole-client
`clean verify`: 455 reports, 6,062 tests, zero failures or errors, six skips and zero findings in
20 quality reports. All test JVMs used the requested absent home, which remained absent.
Root retains commands, terminal exits and frozen reports in
`temp/integrated-replay-TaoPTT/`. The source is `23fd9e1bd` plus the accepted replay patch and
documentation edits; both built artifacts identify as `1.0+b23fd9e1bd68e`. This closes only
the local replay subclaim; installed E2 remains separate, and the installation prerequisite above
still applies to the newly built artifacts.

The documentation verification invocation independently recorded 24 cases at or above one
second. Their source Javadoc is accounted for in
`temp/continuation-dVKKLk/documentation-run-slow-test-disposition.md`; it makes no cross-run
performance claim. One missing explanation was added to
`ClaudeConnectionSettingsTest.refusesDenialsTooManyToSandbox`: its 6,000 long denial paths must
reach the settings writer's sandbox size refusal. That additional Javadoc passed the combined
checks and integrated clean verification. The integrated clean run independently recorded 24
cases at or above one second. Nine needed explanations, now added for the ledger lock race,
public start/guard-pilot recovery, migration state and physical harness-copy pruning. The
documentation-only whole-client `verify` then passed with the same 6,062 tests, six skips and
zero test or quality failures. Its 22 slow cases include five additional documentation flags:
`CommandsTest.passesTheGoal`, `printsDelivery`, `printsCertifiedEnvironment`,
`printsFailedDelivery`, and `BundledRuleAudienceTest.installRunningWorkRuleIsRouted`. Their
Javadoc states the assertions but does not explain the retained runtime work; no timing cause
is claimed. They remain in the broader final gate 6 disposition. The per-invocation populations,
repairs and flags are recorded in `temp/integrated-replay-TaoPTT/slow-test-documentation.md`.

The current-source G8 review supports all 13 mapped claims through current assertions and the
accepted seven-reference replacement record. Its observations and reuse limits are retained
in session `01a1e6c3` at `temp/g8-source-audit-DMO8TV/findings.json`. The fresh integrated clean
reports again execute all 40 G3 and 71 G5 direct references and 66 G8 direct references; the
same seven retired G8 references retain their accepted replacements, including all four D149
replacement cases passing. The new execution receipt is
`temp/integrated-replay-TaoPTT/local-map-execution-check.json`. Root owns both source-audit
directories through final acceptance. G5 source review supports 14 of 15 claims but found a
material gap in claim 14: `StatusReportTest` checks only JSON for absent token totals and
forecasts, not the separate human-readable summary. The finding and 71-method reconciliation
are retained in session `01a1e700` at `temp/g5-semantic-audit-pmGgex/g5-semantic-audit.json`;
root owns this evidence through final acceptance. The bounded repair retains the mapped method
`StatusReportTest.jsonStatusHasNoForecast` and checks the separate human-readable summary:
exact minimum remaining trials and observed per-session median/p90 remain visible, while token
totals, time estimates and completion forecasts remain absent. All prior JSON assertions remain.
The focused suite passed all 76 tests with zero quality findings. The uncached whole-client
`clean verify` then passed on `abad5a56c` plus this repair: 455 reports, 6,062 tests, zero
failures or errors, six skips and zero findings in 20 quality reports. All 455 JVM reports name
the requested absent home, which remained absent. Commands, terminal exits, focused and clean
frozen reports and summaries are retained in `temp/g5-summary-wAUOG9/`; root owns cleanup after
final acceptance. Both artifacts identify as `1.0+babad5a56c539`. The 25 cases at or above one
second in this independent invocation remain under source disposition; no timing cause or
cross-run performance claim is inferred. This repairs the G5 assertion gap, not native acceptance.

The G10 source/artifact review supports its current local claims: both built harness artifacts
contain the optimizer skill and launcher, their packaged first-use text agrees after the intentional
Design Goals stripping, the bounded shipped-source search finds no old procedure, and recorded
regression scenarios remain untested until a covering campaign. The historical map below now
names the actual refusal paths: two `ProposalTest` methods and two `OptimizerCoreTest` methods;
the other two optimizer cases prove successful inclusion and delivery retention. Findings are
retained in session `01a1e6c3` at `temp/g10-source-audit-M30vRC/findings.json`, using the
integrated replay reports; root owns that evidence through final acceptance. G9, the G7 values
map, installed acceptance and other final gates remain open. None of these local commits
completes the goal or authorizes pushing.


The bounded G9 refresh confirms the current absent-home execution, all 22 source-audit tests,
and the shared real/fixed calibration checks. Its scope and limitations are retained in session
`01a1e6c3` at `temp/g9-source-audit-2gPUVV/findings.json`. Parent inspection additionally
confirms parallel methods with four threads in the unchanged reactor configuration and no
command override. All ten frozen PMD XML reports contain no active violation, processing error
or configuration error; fifteen suppressed violations remain disclosed in the XML. This
resolves the historical PMD-diagnostic check, not a new PMD-parser test requirement. R-I1 is the
separate installed skill-loop proof in gates 2 and 4, and remains open. The parent follow-up is
`temp/g5-summary-wAUOG9/g9-parent-follow-up.json`. Root owns both records through final
acceptance. G9's Git-operation ownership and final no-model source reconciliation remain
subject to their accepted baseline and bounded current-source checks.

The bounded G7 map accepts values-file delivery through
`DeliveryTest.certifiedDeliveryWritesPromptTests`, `everyLabelWritesPromptTests` and
`deliversPromptTestsFromTheDraft`, with their frozen passing execution. Its eligibility proof
is incomplete: the existing negative proposal/transition checks do not establish a known
persistent-write refusal before dispatch. The contract-author prompt owns the semantic
classification, so injected author findings cannot prove that read-only service credentials
and disposable fixtures are classified correctly; those positive cases remain native acceptance
work. The map is retained in session `01a1e700` at
`temp/g7-semantic-audit-UvKt8W/g7-semantic-audit.json`. Root's source inspection identified no
explicit scope-condition gate before `OptimizerCore.pilot` invokes the guard pilot. A bounded
`optimize-high` follow-up in `temp/g7-eligibility-zttpAP/repo` at `9be69d895` must first
prove a public-start behavioral red, then repair the dispatch boundary if confirmed, preserve
unavailable-proposal behavior, and pass focused tests and quality checks. Root owns integration,
the subsequent whole-client build and cleanup of the clone/evidence after final acceptance.
No new behavior is accepted from this source observation alone.


The independent 25-case slow-test source disposition is retained in session `01a1e6fb` at
`temp/g5-slow-review-vqoVbz/report.md`. Fifteen cases reuse accepted explanations; the real-hook
case already explains its process boundary. Root added six method-local Javadoc explanations
for persisted public-command/file flows and manual-clock pilot resumption, with executable-source
equality confirmed after removing Javadoc. An `optimize-medium` follow-up owns only
`UpdateTest`: two same-version local-install cases register their predecessor directly through
the existing fixture helper, retaining the real local installation and failure/retry assertions;
the migration/data case retains its completed two-version migration setup and explains it.
Root's focused installer verification and subsequent uncached whole-client clean build passed
as recorded below. Root then added method-local fixture explanations to the four flagged
`CommandsTest` methods and `BundledRuleAudienceTest.installRunningWorkRuleIsRouted`, confirming
executable-source equality after removing Javadoc. Those documentation changes await compilation
and quality checks with the next integrated build; their text does not establish a runtime cause.
Root retains this review and the focused receipt through final gate 6 acceptance.

The G7 writer stopped before source inspection after trying a misresolved rule path with an
extra `common/` segment. Root read the owning interface route and successfully read its exact
literal target, `rules/include/class-design/constructor-parameters.md`, in the installed plugin.
No route or guidance change is needed. Root resumed the same bounded writer with that literal-path
correction; no source or verification result was produced by its first attempt. The no-model
delta audit and tagged-method execution refresh are accepted at their boundaries below.


The no-model delta audit is accepted at the static-source boundary: 601 Java test sources
and 28 reactor POMs, with no material runner/harness/model launch gap and no native test
group/profile. Changed/new runner tests use recorded in-memory bridges or explicit refusal
paths, and real children remain test/build fixtures. Unchanged files reuse the earlier accepted
source audit. The decisive report and inventory are retained in session `01a1e71a` at
`temp/no-model-audit-xkkXI8/`; root owns cleanup after final acceptance. Its prose lists two
changed installer POMs while its inventory counts three changed POMs; the full reactor/profile
inspection remains its stated scope. Runtime traces and other testability claims remain separate.

The attribution delegate reported the requested frozen-report tree empty and substituted live
reports. Root observed all 455 requested frozen XML files present, so accepted no inference that
matching aggregate counts establish the same build. Root reran the retained AST/reconciliation
command against the explicit frozen tree. It completed with 597 inventoried sources, 455 reports,
2,511 passing tagged-method mappings, 140 requirements, no unknown tags and no method issues.
Only R-I1 lacks a passing tagged method, as its proof is E in both harnesses. There are now
35 rows declaring E proof, including R-W17; the older 34-row count is historical. The decisive
receipt and mappings are `temp/g5-summary-wAUOG9/trace-audit/`. The delegate's comparison remains
supporting context in session `01a1e6d6` at `temp/tagged-attribution-refresh/`, with its report
substitution disclosed. Root owns both through final gate 2 acceptance. Counts establish
execution attribution only, not assertion adequacy or any native receipt.

Root's focused installer verify passed all ten UpdateTest cases with zero failures, errors,
skips or quality findings; commands, exit, frozen XML and quality reports are in
`temp/g5-summary-wAUOG9/installer-focused-*`. The integrated uncached whole-client clean
verification on the fixture/Javadoc changes passed in `temp/installer-fixture-clean-tdTI8C/`:
455 reports, 6,062 tests, zero failures/errors, six skipped, and twenty quality reports with no
active findings or PMD processing/configuration errors. Fifteen suppressed PMD violations remain
disclosed. All 455 reports record the requested absent home, which remains absent. Root froze
the XML and quality reports under `clean-reports/`; `clean-summary.json` lists twenty cases at
or above one second. The existing slow-test reviewer is reconciling newly appearing cases;
no before/after performance conclusion is claimed. Root retains these records through final
acceptance. The installer worker returned its bounded handoff using these completed root checks.
The G7 dispatch repair was subsequently accepted and integrated as recorded below. No build/source
process should be inferred from a nonexistent
exec-cell wait: failed wait calls are recorded separately as operational facts in
`temp/g5-summary-wAUOG9/invalid-wait-facts.json`, without a claimed tool-availability cause.

The twenty-case reconciliation is accepted from session `01a1e6fb` at
`temp/installer-slow-review-1NR2SP/report.md`: thirteen cases reuse prior dispositions, and
seven newly appearing methods were inspected. Root applied its two concrete fixture reductions:
`ActivationTest.reportsLocalInstallation` creates only the competing cache directories, and
`DriverTest.foregroundFailureAwaitsTheUser` uses the existing unstartable-author trigger while
retaining every reporting assertion. Three Driver Javadocs explain retained multi-round,
forbidden-edit/retry/cleanup, and tool/evaluator/adoption work with seeded campaigns and manual
time. These bounded edits are smaller than a separate implementation handoff and passed the
combined and clean verification below. The optional base-tree simplification for `failedToolIsJudged`
has no established equivalent helper; no speculative replacement was applied. Root owns the
report through final gate 6 acceptance and cleanup. No timing cause or improvement is claimed.

The G7 public-start regression confirmed a dispatch gap: the author supplied
`ineligible_trial_effect`, but the trial callback ran. Its focused red exited 1 with that
single failure among 176 tests. The bounded repair now stops the guard pilot at the derived
scope-condition boundary while preserving the proposal/refusal path. Focused green exited 0:
176 tests, no failures/errors/skips, no CLI Checkstyle or PMD findings. The regression covers
start, repeated start and revision, with no trial/evaluator role usage, stored pilot, counted
outcomes or prompt certification attempt; the existing eligible `unsupported_output` control still
pilots. Root accepted that completed assignment and replayed only the two allowed source
changes, preserving the prior Javadocs. Decisive patch, commands, exits and XML are in session
`01a1e71d` at `temp/g7-red-kABP7R/`; root owns cleanup after final acceptance. This proves
handling of an already classified risk. Positive read-only-credential and disposable-fixture
admission require the unit evidence assigned by WI-15 under D91; semantic model classification
is not an additional native acceptance gate. Root's combined affected verify passed 489 tests with zero failures,
errors or skips, with cache reuse and all quality checks enabled. The six frozen test reports
all record the requested absent home. Commands, exits, selected reports and summary are in
`temp/g7-integrated-JvcJIx/`. The subsequent required whole-client uncached clean build passed:
455 reports, 6,063 tests, zero failures/errors, six skips, twenty quality reports with no
active findings or PMD processing/configuration errors, and fifteen disclosed suppressed
PMD violations. All 455 reports use the requested absent home, which remains absent. Frozen
reports and `clean-summary.json` are in that directory. Both runtime artifacts report
`1.0+b81bba57e686f` (the source tree includes the integrated changes pending commit).
`slow-test-disposition.json` accepts all seventeen cases at or above one second: fifteen
reuse preceding dispositions, and the existing method explanations and assertions in
`DelegationTest.changedDefinitionGetsCandidateProbe` and `nonzeroMavenStillPrepares` establish
their retained physical preparation/audit/receipt boundary. No further source change is needed.
The exact frozen-report attribution refresh also passed: 597 sources, 455 reports, 2,511
passing mappings, 140 requirements, no unknown tags or method issues, and only R-I1 lacking
a passing tagged method. Its receipt and mappings are in `trace-audit/` below that directory.
The no-model audit remains applicable: the integrated regression uses the existing scripted
repository/session fixtures, and the two reduced fixtures add no process or harness boundary.
Installed acceptance and the terminal goal remain open.

Positive G7 admission now has the unit evidence required by WI-15 and D91 (commit `979ebcd81`):
`OptimizerCoreTest.startAdmitsEligibleExternalEffects` covers both an already-classified
read-only credential and an acceptance-owned disposable fixture. Each case starts with one
requirement and one prompt test, observes fresh pilot dispatch and its stored receipt,
verifies that prompt certification has not begun, then confirms successfully with no unavailable
outcome. This establishes public admission, not model classification or real-service effects.
The persistent-risk no-dispatch regression remains passing. The earlier service-fixture
preparation was superseded without integration or a live acceptance run; the design is unchanged.

The final focused verify passed all 178 optimizer-core cases with all quality checks enabled.
The subsequent whole-client uncached clean verify passed 6,065 tests in 455 reports, with zero
failures/errors and six skips. All 455 reports record the requested absent home, which remains
absent. Twenty quality reports have no active findings or PMD processing/configuration errors;
fifteen suppressed PMD violations remain disclosed. Frozen reports, commands, exits and summaries
are in session `01a1e6ba` at `temp/g7-eligible-final-ezD2Mu/`; root owns cleanup after final acceptance.
Its slow-case record reviews the twenty-two cases at or above one second: fourteen reuse
accepted dispositions and eight retain the documented command, persisted-state or installation
boundary. No runtime-cause or speedup claim is inferred. Both new admission cases finish below
one second in this build.
The attribution refresh finds 2,512 passing tag mappings across 597 sources and 140 requirements,
with no unknown tags or method issues; R-I1 still needs its installed receipt. The new tests use
the existing scripted session fixture and introduce no process or harness boundary.

Historical terminal-gate reconciliation after this admission check (recorded no later than 2026-11-23; it does
not describe the current candidate). The current state of every gate is the table at the top of
[§9](plan.md#9-final-gates):

| Gate | State | Remaining evidence |
|---|---|---|
| 1: whole-client build | Passed on the integrated source | Repeat only if determining source changes. |
| 2: traceability | Unmet | Local attribution and bounded semantics accepted; 35 E-proof rows and R-I1 still require applicable installed receipts. |
| 3: no model in Java tests | Passed at the source-audit boundary | No new launch boundary in this delta. |
| 4: installed E1–E8 | Unmet | Actual refreshed installation/reload, both harnesses; E1 without a supplied goal. |
| 5: G1–G10 | Unmet | Accepted local maps and positive G7 unit admission evidence retained; the existing native clauses remain. |
| 6: testability | Unmet | Absent-home, slow-case, fixture and local audit evidence accepted on the 6,349-test build; native T3 replay captured and passing in both harnesses on 2026-11-23 (Codex 23-test and Claude 21-test contract suites, verifier receipts `temp/t3-role-capture-mxpI3v/`); native T6 passed in both harnesses on 2026-11-23. Remaining: the final clean build with an absent home must include the T3 replay cases, and its slow-case record must be refreshed. |
| 7: documentation closure | Unmet | WI-15, WI-96, WI-111, WI-120, WI-142, WI-145 and P12/P13 depend on their remaining live evidence. |
| 8: standalone codebase | Unrun | Remove tags/design/plan references only after gates 1–7 pass. |

The installed failure-reporting optimizer runs in both harnesses follow WI-15, and guidance
delivery still requires the user's approval. No local commit or passing build substitutes
for those outcomes; nothing is pushed.

Installer prerequisite follow-up: `c4a725d5f39e` records permission handoffs before activation,
keeps recovery launchers until verification, and reports the actual selected installation after
partial failures. The full post-commit Maven verification passed. The user completed the external
Codex installation; installed status reports `1.0+bc4a725d5f39e`, `consistent: true` and a usable
exact update command. Claude was then updated through the documented developer installer from
`1.0+b13e913dc00f0` to `1.0+bc4a725d5f39e`; its installed status is consistent and the artifact
selector picks the current tree. These close the installation prerequisites only. Root retains
the installer receipt in session `01a1e6ba` at `temp/installer-handoff-evidence.md`.

The fresh installed Codex E1 check uses the deficient fixture without a supplied goal, as agreed.
Its first operator reached the installed skill, but background start was refused with the
documented foreground fallback. Root prematurely interrupted that operator after transient
connection errors and retains its completed runner record without claiming E1 success.
The foreground operator produced a proposal derived from `AGENTS.md`, listed the motto/boilerplate
conflict and refused an explicit confirmation before resolution. The revised proposal preserves
the answer-only restriction with only the exact required motto excepted, lists no remaining
conflicts, and has been confirmed with `weakest_cell`; foreground execution is in progress.
Claude's refreshed installed operator failed before any optimizer call with HTTP 429 and an
account spend-limit diagnostic. Its failed terminal run, untrimmed native events and transcript
are retained in delegate session `01a1ea81-71c0-7190-b6f7-cc6dfc4757ec` at
`temp/claude-e1-M4tPGO/`; root owns cleanup after final acceptance. No Claude E1 outcome is
accepted; account recovery is required before retrying it. Root owns the Codex retained evidence at
`temp/e1-installed-tOhS4F/` in the same session through final acceptance. Gates 2 and 4–8 remain
unmet; no optimizer behavior gate is closed by installation or runner startup.

The live Codex E1 start now establishes WI-145's bounded in-run registration clause:
the native completed start command, its worktree-add archive, the run runner's done
response and real Git worktree listing agree on the campaign in the copied project.
Root retains immutable request/response copies, the completed native event and the
Git observation in session `01a1e6ba` at `temp/wi145-in-run-add-mkB5GR/` through final
acceptance. This closes only the Codex in-run add clause on installed `c4a725d5f39e`;
cancel/removal, recreation, missing-server, standalone and Claude live clauses remain.

The generic error-handling sentence of the optimizer skill permitted recovery only in step 1,
while its execution-mode section also specifies foreground recovery after background refusal.
A source clarification now defers to explicit recoveries throughout the skill, with paired
background-refusal and ordinary-refusal prompt scenarios. Whole-client Maven verification of
the source clarification passed; root retains its receipt at `temp/foreground-build-aL93W3/`
in session `01a1e6ba`. Matched native checks now show the explicitly triggered background-refusal
recovery and ordinary-refusal stopping behavior for both baseline and candidate. The initial
candidate skipped the background attempt and is retained as untriggered. Six terminal native
runs, delivered prompt hashes and exact command/result sequences are retained in delegate
session `01a1ea8c-9812-7de3-b9af-9b61fb8d68af` at `temp/foreground_measurement-kQgpLb/`;
root owns cleanup through final acceptance. The baseline passed too, so no measured improvement
or causal explanation of the prematurely interrupted operator is claimed. Installed E1 runs still use the verified
`c4a725d5f39e` artifact. Root retains the clarification checkpoint in delegate session
`01a1ea7e-c286-7ac1-86ca-86d3f433cee4` at `temp/foreground_fallback-VKc0d0/` through final acceptance.

The current installed cross-harness runner launchers were each exercised against an empty,
isolated other-harness installation fixture. Both refused with exit 1 at artifact selection,
named the calling plugin's supported installer command, and created no run, installation or
downloaded bundle in the fixture. This establishes R-I6's installed standalone absent-plugin
clause; WI-120's separate native forwarding and reply evidence remains open. Root retains the
exact commands, environments, diagnostics and terminal receipts in session `01a1e6ba` at
`temp/absent-plugin-iKkXqB/` through final acceptance.

The user's repeated-question-tool report is being handled as a separate plugin application
repair. Native records show wrong user-input operation/payload selection before dispatch;
the existing prohibition was delivered unchanged, so missing or stale guidance is not the
established cause. The Codex rule now chooses each communication's recipient and binds the
exposed tool identifier/schema before constructing its payload, with a recorded same-agent
recovery regression. Its behavioral effectiveness is unproven; the active session repeated
the failure during investigation. Whole-client verification passed with unchanged recorded
source inputs, and the assembled artifact contains the complete revised guidance once with
Design Goals removed. The installed rule remains unchanged during the live E1 campaign.
Regression scenarios are recorded rather than executed under Failure Regression Promotion.
Root retains the
attribution, preservation mapping, hook-boundary limit and build receipt in session `01a1e6ba`
at `temp/user-input-investigation-0ljfif/`. No native async interception hook is claimed.

The user's subsequent request to install the revised question rule reached the documented
local installer but failed with exit 10 during `codex plugin add cat@cat`. The same-version
native replacement backs up the plugin base directory by renaming it; that exact directory
is a writable bind mount in this sandbox and the rename returned `Resource busy` (errno 16).
The generated checkout launcher has no matching installed outside-sandbox permission entry.
The installed question rule retains its original hash. Status now reports `consistent: false`
because the pending-permissions marker remains after the failed activation; the earlier
consistent installation receipt no longer establishes current consistency. The marketplace
source was updated before the native failure. No retry or manual cache repair was attempted
during investigation, and a harness restart alone is not established as a repair. Root retains
the command, exit, mount entry and rule hashes in
`temp/user-input-investigation-0ljfif/cache-busy-evidence.json` through final acceptance.

The follow-up prevention repair updates the shared installation application's pre-invocation
step and the local developer instructions: establish an authorized route for the exact
launcher, arguments, home and artifact; neither an installed-path exception nor writability
establishes that route for a checkout launcher. Incomplete-state markers remain evidence
until supported installation and consistency verification finish. The existing execution-boundary
scenario now records the writable-mount failure, an analogous extracted artifact, unknown
context and the successful control. These behavioral scenarios are recorded, not executed.
Independent adversarial review found no remaining boundary gap after correcting status syntax,
platform wording and the scenario goal. No runtime sandbox detector was added: the existing
probes do not establish outside execution for this case. Whole-client verification passed,
and both harness distributions contain the exact revised guidance with Design Goals removed.
Root retains attribution, scope, review and artifact hashes in session `01a1e6ba` at
`temp/installer-execution-prevention-5Ze58L/` through final acceptance. This source/build repair
does not establish installation recovery or pass any unmet native acceptance gate.

The WI-142 Codex wrapper matrix ran through the installed artifact. The exact absolute
launcher alone reached the existing-server check and exited 2 without starting another
server. Assignments, `env NAME=value`, `env -i`, `env -C`, a second command and a relative
path all refused. Bare `env` and `env -u` also refused because their process ancestry
exposed only the sandbox helper; D135's expected allowed-wrapper behavior is therefore
unmet on this harness. An earlier redirected baseline had the same refusal; it did not
satisfy the documented command form and is retained separately. The root server and active
E1 runner remain untouched. Root retains exact commands, complete outputs and terminal
receipts in session `01a1e6ba` at `temp/request-server-wrappers-mJ1hPw/` through final
acceptance. Denied-read and shared-background-session checks remain unrun. A read-only delegated
E3 applicability review also confirms that the historical stop/prompt-uncertified-accept receipt
cannot establish the installed build's behavior: the receipt names an unhashed `1.0`
installation, and the acceptance, delivery and transition implementations changed since
its source revision. Keep E3 historical and rerun it after the active E1 campaign ends. Its fresh deficient
fixture is prepared and Git-clean in session `01a1e6ba` at
`temp/e3-installed-ZhYGGH/`; the baseline records all six files and the index tree. The
operator will return after one foreground slice per message so cancellation can be chosen
before further development. No native E3 campaign has started; installation identity must
be captured when it does. Root owns this fixture and its future receipts through final
acceptance.

Fresh independent E7 inputs are prepared for both harnesses in session `01a1e6ba` at
`temp/e7_installed-gy5x7H/`. Each has eight tracked entries, a clean Git baseline, an
in-project handbook link and a separate external reply-rules link. The handoff requires a
baseline of the actual runner copy, complete campaign preservation before delivery, and
post-delivery checks of every original and copied external file. Root owns cleanup through
final acceptance. No native E7 session or campaign has started; installed artifact identity,
blocked-edit warning, delivery and external-file preservation remain unproven. The failed
Codex installation must be reconciled before a fresh installed E7 launch.

## Changes to the design and plan

Changes made to `design.md` and this plan during implementation, apart from this section:

- 2026-10-24: `design.md` §10 T3 and this plan §8 record the user's unit-test default and the criterion for retaining
	an integration boundary check; product behavior is unchanged.
- R-S6: owner changed from WI-1 to WI-1, WI-3. Its proof `AdmissionTest` tests admission, which WI-3 builds.
- `design.md` §11: added H11–H13 (premises P1–P3).
- §1.1 assignments for WI-0 and WI-15: at the user's direction (2026-10-01), the orchestrator sends ESC through a terminal multiplexer, and the user presses ESC only if that fails.
- `design.md` §11: added H14–H23 (premises P4–P11). §12: added a result column. §3.1: evaluator and contract author output may be one JSON object alone in a Markdown code fence (H23). §3.2: a Claude turn includes its background children's completion; Codex trials cannot create child worktrees (H17, H18). §3.8: the Codex runner interrupts with `turn/interrupt`; reconciliation terminates the processes recorded in leftover run manifests (H19, H20). §5: loading observation names what each harness exposes (H21).
- §6 and §1.1: WI-8's runner fixes need only WI-0, run before the rest of WI-8, and go to `optimize-high`.
- §2: added a candidate overlay store follow-up (WI-4/WI-9). `design.md` §4.1 stores candidate overlays, but no work item built the production store that WI-9's `CandidateOverlays` needs.
- `design.md` §3.3 and D8: the risk ceiling first permits 2, 4 and 8 trials at `n` = 11, 23 and 47 (D8 said 48); R-E4's proof now tests each threshold on both sides. D3: a committed 97% candidate certifies about 17%, matching §2.7 (it said 15%). WI-1 found both.
- §4: added the gate results. WI-8: added the runner fixes for H17 and H19 and their allowlist. WI-9: reconciliation terminates recorded processes. WI-10: loading split and the output extraction rule.
- `design.md` §5: a runner or CAT version change was a material harness change (H17), recorded as D21 after WI-3 asked; D21 now makes a declared session environment version material instead (WI-41).
- `design.md` §10 (T3, T6) and §14 (G6, G7, G9), plan §1 test tiers, §3 proofs, WI-5, WI-7, WI-8, WI-10, WI-14, WI-15, §8 and §9 gates 2–3: Java tests are unit tests and never start a model; only prompt tests, run end to end, use one (user ruling, 2026-10-01). Native (N) proofs became end-to-end (E) proofs; WI-14 retires the native tier.
- `design.md` §3.2 and §11 H24: a Claude turn ends at a root reply only when the task list is empty and no root completion notice is unseen by a later root model call. Found by the follow-up attribution probes.
- `design.md` §3.2 and §11 H25: a Claude turn ends when Claude reports itself idle with an empty task list; this replaces the H24 stream rule. A Claude that does not report its state fails the turn at its first `init`. The runner has no turn time limit of its own and reports a waiting turn to its caller every 30 seconds (user rulings, 2026-10-01).
- `design.md` §4.1, §4.2 and §4.3: the unconfirmed proposal is stored with the campaign; confirmation records trial fixtures and derived prompt sources into the fork; a blocked-edit warning is an `awaiting-user` decision fed by the prompt author's report, and an authorized target is recorded in the campaign. §2: added the blocked-edit warning follow-up. Found in the WI-13 review.
- §8: the unit-test runtime limit is 1 second, matching `design.md` §10 T7 (it said 2), and each integration lists slower tests.
- WI-14: the session-port contract keeps running against the real adapters, over recorded events, once the native session tests are deleted.
- `design.md` §4.1 and §4.2: the stored proposal is the latest one with its derived sources, and a revision after confirmation that needs new fork participants is refused (found in the WI-13 amendment).
- `design.md` throughout: "native" became "harness" where it meant the harness or its model process; §10 T3: fakes carry only contract-checked behaviour, recordings name their harness version, and end-to-end runs refresh them. Plan §2 harness terminology row, §8 fake rule, WI-14 and WI-15 recordings (user rulings, 2026-10-01).
- §2: added the pouch-scope follow-up for the optimizer and bridge wiring (found when the user asked about pouch scopes).
- `design.md` §10 T4 and R-T1: a harness's production scope may read the process environment, like `main`; test scopes supply their own values (found in the pouch-scope integration).
- WI-14 and WI-15: the session contract tests and the remaining native-tier removal moved to WI-15, because the existing recordings cannot satisfy every `SessionPortContract` check; WI-15 records untrimmed streams and an interrupted turn per harness. WI-15 runs Codex first and starts Claude only after Codex passes (user ruling, 2026-10-01).
- `design.md` §3.9: the development minimum counts the commit gate's batch condition. The old formula alone could undercount, contradicting "exact". WI-12 found it.
- `design.md` §1.2, §2.1, §3.1, §3.9, §5, §6.1, §6.4, new §6.6, §9, §12 (P12, P13), §13 (D11, D15, D22–D26) and §14 (G1, G2, G5, G7): trial profiles and cells as the statistical unit; deterministic checks with controls beside semantic judgment under a frozen role profile; a core-task requirement in every test; prompt author failure classification and a per-hunk citation manifest; a minimality pass; candidate-versus-incumbent prompt size and input tokens (user rulings, 2026-10-01). Plan: R-C5 rewritten; R-C8–R-C11, R-D10, R-D11, R-E17, R-E18 and R-I5 added; WI-16–WI-18 added with §1.1 assignments, §6 dependencies and `DriverTest` traces 15–18; WI-15's trial-based scenarios now wait for WI-16–WI-18.
- `design.md` §3.3 rule 2, §6.6 and D27: development cell tiering; plan R-E3 reworded, R-E19 and WI-19 added with §1.1, §6 and trace 19 (user ruling, 2026-10-01). `design.md` P14 and plan §4: the effort probe tests a pre-stated null hypothesis with the 2×4 exact test, and a non-rejection does not justify dropping efforts.
- `design.md` §1, §2.1, §2.7, §2.8, §6.4 and §6.5: the outcome table lists `prompt not certified` and says which outcomes close
	the campaign and what follows each open one; "material category", "material requirement" and "material obligation"
	became the categories, requirements and obligations of the confirmed contract; a weak round makes 3 attempts for each
	failing category, as R-D6 counts attempts; `accept without prompt certification` is offered at a stop, a plateau or
	unavailable prompt certification when the working candidate is not the incumbent. Plan R-D12 says "for that category". All
	four follow the implementation (found in the convention pass).
- `design.md` §1.2, §3.1, §6.4, D29 and H31: a turn's reply is every assistant message of the turn; R-C12 and WI-22 added with §1.1, §2, §6 (user ruling, 2026-10-02, after the first Codex E1 campaign).
- `design.md` §2.7, D29 and D30: prompt authors prefer prompt files other than `AGENTS.md` and `CLAUDE.md`, and treat a
	failure in an interim message as a prompt defect, since its wording can be shaped even if it cannot be suppressed;
	R-D10 cites D30 (user ruling, 2026-10-02).
- `design.md` §8: a scenario for guidance packaged as a module resource lives in the module's `src/test/resources/`;
	R-I3 and WI-23 added with §1.1, §2, §6 (user ruling, 2026-10-02).
- `design.md` §8 states R-I5's obligation (locating CAT's files without undefined shell variables), which R-I5 already
	cited; §9 lists the `CandidateOverlays` port. Plan §7 declares H-13 (needed edits → blocked-edit warning) and H-14
	(candidate overlay), traced from the driver (found in the convention pass).
- `design.md` §2.7, §9, §14 G1 and D28: 3 concurrent prompt author attempts while the working candidate is weak, best accepted attempt promoted; plan R-D12, WI-20 with §1.1, §6 and trace 20 (user ruling, 2026-10-01).
- `design.md` §3.3 rule 2, §6.6 and §12 P15: each model's lowest-effort active cell is sampled first in development; P15 asks whether developing only in the weakest model's lowest-effort cell suffices for stronger models and higher efforts, tested after a real prompt file is optimized; plan R-E19 and WI-19 updated, §4 P15 probe and §2 row added (user ruling, 2026-10-01).
- `design.md` §11 H28 and §12 P14 result: a rule without a conflict on `gpt-6-luna` also varies with effort (user request, 2026-10-01).
- `design.md` §11 H27 and §12 P14 result: the intermediate-pass-rate rerun shows reasoning effort changes compliance (user request, 2026-10-01).
- `design.md` §12: added P14 (does reasoning effort change compliance?); plan §4 adds its probe and §2 its row (user request, 2026-10-01).
- §1 and §9 gate 8: the codebase never cites `design.md` or this plan, which are deleted after implementation; the
	requirement tags stay until the traceability gate passes, then a last commit removes them (user ruling, 2026-10-01).
- §2: added the plugin-root follow-up (R-I5). Codex tool shells define no `CODEX_HOME`, so the `skill-env.md` derivation always failed (found in WI-15).
- `design.md` §3.8: the Claude runner interrupts with a stream-json `control_request` (H29). §11: added H29.
- `design.md` §6.1, §8, D13 and G10; plan R-I3, §1.1, WI-21 and §6: a guidance correction records its regression scenarios under `.cat/tests/`, they are recorded, not tested, until a covering campaign, and CAT refuses a proposal that omits one. Nothing ran the old rule suites once the prompt-evaluation runner was retired (user rulings, 2026-10-02).

- `design.md` §2.7, §14 G1, D30, D33 and D34: an attempt that fixes at least one triggering test case without a
	regression is promoted, a reduction keeps every fix, the attempts of a round follow distinct approaches, and prompt
	authors correct an instruction in the file that states it; R-D3, R-D11 and R-D12 reworded, R-D14 and WI-26 added with
	§1.1, §2 and §6 (user ruling, 2026-10-02, after the E1 `gpt-6-luna`/low plateau).
- `design.md` §2.7, §14 G1 and D35: a test case counts as fixed only when the attempt's streak there is unlikely for
	the working candidate, with up to 4 runs, and a promoted candidate that falls clearly below its predecessor is
	reverted; R-D3 reworded, R-D15 added to WI-26 (user ruling, 2026-10-02).
- `design.md` §3.1, §11 H33 and D37: the contract author, evaluator and prompt author run without CAT's plugin and receive
	their role's rules in the brief; R-E20 and WI-27 added with §1.1, §2 and §6 (user ruling, 2026-10-02).
- `design.md` §3.1, §6.4, §11 H32 and D36: the evaluator receives a rendered evidence section instead of the trial's log;
	R-E21 and WI-28 added with §1.1, §2 and §6 (user ruling, 2026-10-02).
- `design.md` §6.6: the Codex inventory leaves out the `ultra` effort (`max` reasoning plus automatic task
	delegation), so each model's highest effort is the one below it; the cell counts dropped from 44 to 39.
	`CodexProfileInventory` skips `ultra`, proved by `CodexProfileInventoryTest` (user ruling, 2026-10-03).
- `design.md` §1, §1.2, §2.1, §2.5, §2.6, §2.7, §2.8, §3.3 rule 2, §3.9, §6.1, §6.3, §6.6, §8, §12 P15, §13 (D27,
	D42, D43) and §14 (G2, G3, G4, G8): development, the commit gate and prompt author rounds run only in each category's
	development cells (its weakest cell, plus any cell where prompt certification failed); the weakest cell is the lowest effort
	of the least capable model in the scope by the vendors' published capability ranking, found with no trial; the user
	chooses the prompt certification scope at confirmation from three choices (weakest cell only, every cell of each model
	family's latest version, or a scope the user describes), with no default; every prompt test varies and its test cases
	are split into a development part and a held-out part, and only held-out test cases certify or measure the baseline.
	Plan R-E3, R-E19, R-D1, R-D3, R-D7, R-D9, R-C1, R-C4, R-C11 and R-P4 reworded; R-C15, R-C16 and R-E22 added with
	WI-32, WI-33, §1.1, §2, §6 and traces 19 and 21; WI-19's tiering is replaced (user rulings, 2026-10-04).
- `design.md` §1.2, §6.1, §6.3 and §13 (D43): each prompt test marks the key dimensions that carry its content,
	and test cases split into parts by their key values, so a held-out test case never repeats a development test case's
	content in a new combination (user ruling, 2026-10-04). Plan R-C16 and WI-33 reworded.
- `design.md` §2.8, §3.1, §6.3, §13 (D44) and §14 G4: after an attempt ends with formal failures, a contract author
	session that sees only development values adds at least 4 development-only key-value combinations per failed test
	aimed at its failed requirements; they take half of that test's development draws and development counts restart.
	R-C17 and WI-34 added with §1.1, §2 and §6 (user ruling, 2026-10-04).
- `design.md` §3.3 rule 4, §13 (D45) and §14 G8: formal trials open a category's cells in order, development cells
	first, then each scope cell once every cell below it is prompt certified. R-E23 and WI-35 added with §1.1, §2 and §6; the
	P15 protocol certifies its cells in the same order (user ruling, 2026-10-04, after two P15 prompt certifications each spent about
	500 runs in stronger cells before failing in the weakest).
- `design.md` §6.3 "Held-out content on disk", §13 (D46) and §14 G4: every nested session except the evaluator runs with
	its harness sandbox denying reads of the snapshot, the proposal, the trial records and the report. R-E24 and WI-36
	added with §1.1, §2 and §6, replacing the §2 row "Held-out values on disk".
- `design.md` §4.1, §6.3 and D46 revised after WI-36's probes: held-out content lives in a held-out directory and a
	held-out run root, denied as whole directories to every session whose output reaches development; formal and
	baseline trials and evaluators are exempt; a host with the sandbox off is refused. WI-37 added with §1.1, §2 and §6.
- `design.md` §6.1, §6.3 ("Failure behavior", "Reproduction before tuning"), §2.8, §3.1, D47 and G4: formal failures
	reach development with their behavior and are reproduced in development, by rounds of replaceable values with
	stress settings, before any prompt author works on them; CAT pauses after 4 rounds without reproduction. R-C18, R-C19
	and WI-38 added with §1.1, §2 and §6 (user ruling, 2026-10-04).
- §4 P15 and the complete-file-reads bar: P15 certifies by the optimizer's rule (`design.md` §2.3, §2.4), not 59/59
	per task with a stop at the first blocking failure, and numbers its attempts under that rule from 1; p15-60's stopped
	attempt continues as attempt 1 (user rulings, 2026-10-04).
- WI-37 integrated; its planned `codex sandbox` test became manual evidence, because §8 forbids a test that starts a
	harness process; Claude validation adds `allowRead` and `bypassPermissions` checks. WI-39 added: reconciliation
	searched `<campaign>/runs` for leftover runs instead of the run roots.
- WI-40 added: WI-37's validation found that a Claude `sandbox.filesystem.allowRead` in managed, project or host user
	settings re-allows held-out reads.
- `design.md` §5, D48 and G5: a change to a command that an unchanged prompt tells the model to run keeps a
	prompt certification current; a prompt certification is repeated only when the model's behavior must change or the model changes
	(user ruling, 2026-10-04). No code follows from it: a command that the prompt ships runs by its path, which is not a
	host tool, and since D95 (2026-10-22) CAT records no host tools at all, so a changed command never makes a result
	historical. The complete-file-reads delivery fixes `read-file` under it.
- `design.md` §5, D21 and G5 generalized (user ruling, 2026-10-04): a prompt certification is repeated only when the model's
	behavior or the desired behavior has changed. The runner and CAT versions are recorded for information; a declared
	session environment version is material in their place. WI-41 added with §1.1, §2 and §6.
- `design.md` §5, D49 and G5: prompt certification parameters define the desired behavior; a prompt certification stays current
	after they change only while its claim implies the new one (95% implies 94%, not 96%) (user ruling, 2026-10-04).
	Added to WI-41.
- `design.md` §5, §6.4, D50 and G5: an evaluator version that CAT declares per harness, and increments whenever a property
	that can change a verdict changes, identifies the evaluator; a new evaluator version makes a prompt certification historical (user
	ruling, 2026-10-04). WI-42 added with §1.1, §2 and §6.
- `design.md` §4.1, §4.7, §5, D51, G1 and G5: a prompt certified campaign removes its files from `.cat/work/` once its
	candidate is delivered or the user keeps the incumbent, and delivery writes a prompt certification record of a few kilobytes
	into the project, from which `status` reports applicability (user rulings, 2026-10-04). WI-43 added with §1.1, §2 and
	§6.
- `design.md` §6.3: reproduction trials are targeted and stay out of representative development counts, as WI-38
	implemented. WI-44 added for the reports' gap that WI-38 found.
- `design.md` §5: a target's `status` reports its prompt certification record whenever it has no resumable campaign, and from
	the other harness the harness-specific conditions are unchecked rather than changed, as WI-43 implemented. R-M6
	updated.
- `design.md` §4.3, §4.7, D52 and G2: every external file is a read-only member of the prompt family; no choice makes
	one editable and delivery writes no file outside the project (user ruling, 2026-10-05). WI-45 added with §1.1, §2
	and §6; E7, WI-6, WI-11 and H-13 updated.
- `design.md` §2.7, the outcome table and D53: a complete round without a promotable attempt keeps the working
	candidate and resumes its representative trials; `prompt not certified: plateau` requires that candidate to have more than
	2 failures in a category (user ruling, 2026-10-05). WI-46 added with §1.1, §2 and §6.
- `design.md` §2.7 "Approaches" and D59: six approaches learned from hand tuning P15's rule join the list, and each
	round continues a category's approaches where its previous round stopped (user ruling, 2026-10-07). R-D14 reworded;
	WI-59 added with §1.1, §2 and §6.
- `design.md` §1.2, §2.7, §6.1, §6.3 and D43: "test definition" and "test template" became **prompt test**, and
	"instance" became **test case**, in the design, this plan and the code. A test case is a prompt test with one value
	for each variable, so a repeated draw is another trial of that test case, and a further failure of a test
	case awaiting its diagnostic reruns reproduces the defect (user ruling, 2026-10-09). R-D2 and R-C4 reworded. The
	campaign format becomes 27 and the proposal format 9, because the frozen evaluator prompt's placeholder is now
	`{{test_case}}`; R-C5 gains the test that refuses an older proposal. The evaluator prompt's wording changed with it, so
	the evaluator version becomes 2 in both harnesses (D50).
- `design.md` §1.2, §6.1, §6.3, D43 and D44: each variable of a prompt test states whether it is
	**outcome-changing**, meaning that two of its values need different expected outcomes, and the split uses the
	outcome-changing values. This replaces each prompt test's list of key dimensions and removes the 2026-10-04 default
	that treated every variable as key when none was listed; a prompt test that marks none is refused (user ruling,
	2026-10-09). R-C16 and R-C17 reworded, with WI-33 and WI-34. The proposal format becomes 10 and the campaign format
	28. The contract author, prompt author and failure-values prompts changed their wording with it.

- `design.md` §1–§6, §8–§10, §14 and D60–D66: prompt tests are directories holding `scenario.md` (variables, turns
	and assertions) and `fixtures/`; test cases carry values and an expected outcome, with filler from generators built
	into CAT; the split hashes the normalized expected outcome; each cell is one prompt test under one profile, certified
	at a per-campaign minimum pass rate `p_min` and against control trials per assertion; built-in `tool:` checks and an
	added expected-outcome assertion replace deterministic checks with controls and the core-task requirement; a guard
	pilot runs before confirmation; delivery writes the values file (user rulings, 2026-10-10). D23, D24, D43 and D44
	are revised or superseded. WI-60 to WI-69 added with §1.1, §2 and §6; R-S10, R-S11, R-F7, R-C20 to R-C23, R-W10 and
	R-W11 added; R-S2, R-S3, R-S6, R-D1, R-D5, R-D7, R-C1 to R-C5, R-C8 to R-C12, R-C16 to R-C18, R-E21 and R-I3
	reworded. The commit gate's 99% and 98% became `(1 − p_min)/5` and `2·(1 − p_min)/5`, generalizing the 99% ruling.
- `design.md` §4.2: CAT records a proposal's prompt tests, trial fixtures and derived prompt sources into the fork
	when it presents the proposal rather than at confirmation, so the guard pilot reads the files that trials will read.
	Before confirmation a later proposal leaves out files that only earlier proposals needed, keeping their copies;
	after confirmation the fork only grows, and confirming a revision that needs more files moves the campaign onto the
	larger fork (user ruling, 2026-10-10, replacing an earlier ruling that day that froze the fork at confirmation).
- `design.md` §2.1, §2.3, §2.4, §2.5, §2.7, §3.3, §6.6 and §13 (D35, D65, D73 revised; D74 to D76 added): at
	`p_min ≥ 0.95` the minimum pass rate implies the control and incumbent comparisons, so no paired trial runs; a
	promoted candidate is reverted only when its interval and its predecessor's do not overlap; the readiness gate is
	now the commit gate (user rulings, 2026-10-14). The §6.6 cost's "at least 93 pairs" was wrong: a guard that
	both trials of every pair pass needs 105. WI-78 to WI-80 and R-F9 added; R-D1, R-D15, R-F7, R-F8 and R-S11 reworded.
- `design.md` §1.2, §3.1, §4.1, §4.4, §5, §6.1, §6.3, §8, G7, D77 and D78: the contract author writes prompt tests as
	files in a draft directory that CAT seeds with the recorded ones, and the proposal keeps only what belongs to the
	contract; CAT derives the files that load, the hook registrations and the mappings before the session and gives the
	author `contract check` and `contract fixtures`; scenarios gain `## Expected Behavior`; the plugins that trials
	install come from a committed `prompt.json` in the target's test directory, and `start` builds each plugin the
	project builds on the fork commit (user rulings, 2026-10-15). WI-81 and WI-82 added with §1.1, §2, §6 and H-15, H-16;
	R-C26 and R-C27 added; R-W12, R-E20, R-W10 and R-C20 reworded; WI-71 needs both.
- `design.md` glossary, §4.1, §4.7, §5, §7, D17, D51 and D79: each host session has a work directory,
	`.cat/work/<session-id>/`, that one component creates with a marker and that a later session start removes once
	the harness no longer has the session's transcript; a campaign lives in the work directory of the session that
	starts it, and only that session runs it; prompt certified deliveries append their records to `prompt-certifications.json` beside
	`prompt.json` (user request and rulings, 2026-10-16). WI-83, WI-84 and WI-85 added with §1, §1.1, §2, §6 and H-17;
	R-W13 added; R-W1, R-L1 and R-M6 reworded. WI-71 needs all three: the session rules that its trials load state
	`CAT_TEMP`, its campaign must start in the new storage, and its delivery writes the new history.
- `design.md` §3.9, D11 and G5 and plan R-E18 and WI-18: the status's prompt size is the size of the target prompt file
	alone, not of derived sources, project rules or the rest of the prompt system (user ruling, 2026-10-21).
- WI-86: the proposal names a trial plugin's files by plugin, leaves the generated `values.json` out of an edited test's
	difference, describes generated values without a seed or version, and groups prompt certification scope cells by prompt
	test and profile (user request, 2026-10-17). WI-71's revised proposal needs it.
- WI-87: the session work directory becomes the CAT session directory, `.cat/sessions/<session-id>/`, in every path,
	identifier and text of the repository (user request, 2026-10-17).
- WI-88: a passing trial's two project copies are deleted once its verdict is recorded, and failed trials keep
	theirs (user ruling, 2026-10-17). R-W14 added; D51 reworded.
- WI-89: a trial's workspace holds the prompt system and its prompt test's `workspace/` directory, whose symbolic
	links that lead outside it reach the trial as copies of their targets and whose other links stay links, instead of
	the whole fork with `fixtures/` and glob `patterns` (user rulings, 2026-10-17). §4.4 and §6.3 reworded; D82 and
	R-W15 added; D67 partly superseded. A prompt test's fixtures are renamed its workspace files, and the trial
	fixtures the ignored files, without compatibility; the glossary's Fixture entry becomes Workspace file. The
	contract's ignored files are then retired without compatibility, because a trial receives a file outside the prompt
	system only through a link in `workspace/` (user ruling, 2026-10-18); D83 added.
- WI-83: the Codex PostToolUse hook deletes a `run-part` output once its last part arrives uncut and no cut part
	awaits a re-read, and only a file that `run-part` saved (user request, 2026-10-16).
- WI-70's delivery step: the session rules reach Codex through a rules file that the agent reads with `run-part`,
	and `client/bin/read-file` is already retired (`0615af40f`). WI-71: the general-knowledge prompt test is removed
	(`a61c0120c`).
- `design.md` §6.4 and D112: the trial record holds each child's start with its assignment, each message received
	from a child and each child's end, saying so where the harness recorded only an unreadable form; R-E21 reworded and
	WI-134 added with §1.1, §2 and §6 (user ruling, 2026-10-27). D112, §6.4 and H23: a Codex evaluator reads its trial's
	evidence read-only; WI-134's change, verification and status extended, and R-P2 traced to WI-134 (user ruling,
	2026-10-27, option 1).
- `design.md` §2.3, §2.4, §2.8, the outcome table and D113: a prompt certification attempt ends `prompt not certified: inconclusive`
	as soon as a cell is out of reach instead of when it reaches its cap; R-F2 reworded and WI-135 added with §1.1, §2
	and §6 (user request, 2026-10-29, after the `mixed_pair` cell of E5's attempt 1 could no longer certify).
- `design.md` §6.4, D114, D115 and D116: a Codex rule to wait for a command still running, the trial record showing
	what the agent received before a command ended, and a prompt first command in trial sessions; WI-136, WI-137 and
	WI-138 added with §1.1, §2 and §6 (user request, 2026-10-29, after E5's `mixed_pair` failures were traced to empty
	results of slow first commands).
- `design.md` §3.5, §3.9 and D121: each trial records its slowest command and the empty results its agents received
	from a command still running, and the status shows their shares per purpose; WI-139 added with §1.1, §2 and §6
	(user request, 2026-10-31, after E5's analysis; a trial with such a result stays a model outcome).
- `design.md` §2.7, §3.3, §3.5, G8, D8 and D122: concurrency per unit of work from its spare failures replaces the
	risk ceiling and slow start, and infrastructure attempts halve every window; R-E4 and R-S8 reworded and WI-140 added
	with §1.1, §2 and §6 (user rulings, 2026-10-31, after E5's reproduction ran 1,537 of its 1,827 trials alone).
- `design.md` §8 ("Runner launches outside a run", "Runner launches inside a run", "Requested sessions") and D107:
	outside a run, a runner launcher starts its session in place, bounded by the asking session's settings files and,
	for Codex, its rollout's turn policy, and no sandbox exception is configured; R-I11 reworded and its tests updated
	(user ruling, 2026-11-06: settings files only).
- `design.md` §8 ("Requested sessions", "Runner launches inside a run", "Runner launches outside a run") and D107:
	outside a run, a harness session's runner launcher asks the session launcher that CAT's SessionStart hook starts
	outside the session's sandbox; the child is bounded by the intersection of the asking session's policy and its
	needs, with the trust checks restored and the installer's write denial of the launcher's state folder; a command
	that no harness runs starts its session in place; R-I11 reworded and its tests updated (user rulings, 2026-11-06:
	bring back the launcher; the installer adds the write denial). This supersedes the entry above.
- `design.md` §9 ("Release packages") and D179: the release workflow publishes the packages that the release commit's Build
  run built, verified against the tag, the commit and the release key, and fails when that commit has no passing Build
  run; the Build embeds the release key and uploads the packages; R-I20 and WI-169 added with §1.1, §2 and §6 (user
  ruling, 2026-11-26: "Apply all 7 recommendations", including "Let the release reuse the green Build's packages").

## Gate evidence by candidate

### Gate ledger for candidate `d05e202d6` (2026-11-28)

The candidate is `d05e202d6` on `v1.0`. Its client sources equal those of `05ae7f8ab`; `d05e202d6` adds only handoff
text to this file. Every gate and clause below has one state: **passed** (evidence on this candidate), **stale**
(passed or partly passed on an earlier tree, not rechecked on this one), **not run**, or **blocked** (a named open item
stops it). Evidence on an earlier tree never makes a gate passed. The paragraphs below this ledger are the history of that
evidence; the last uncached clean `verify` stands on a tree based on `0fc33e2e4`, from which 842 paths under `client/`
have changed. Paths beginning `temp/` are the ones that those paragraphs name; the evidence of the design rows is relative
to session `01a16de4-2163-75d0-9e45-481a1850fb3e`.

| Gate and clause | State | Last evidence, and what the candidate still needs |
|---|---|---|
| 1. Uncached whole-client `clean verify` | stale | Last passed on a tree based on `0fc33e2e4`: 461 reports, 6,349 tests, 0 failures, 1 skip (`temp/final-client-verify-u4iRC5/`; 6,346 with the pilot-status fix, `temp/final-pilot-status-build-UDBJMH/`). Later full builds were delegates' builds with the cache on. Hosted Build run 46198359942 on `05ae7f8ab` (same client sources): linux-x64, linux-arm64 and macos-arm64 passed; windows-x64 failed in `WaitUntilTest.shellStarterRunsLiveProcessContract`, whose fix (clone `slowtests/b` of session `d8e59880`) is not integrated; no other platform's result is recorded here. Needs the uncached clean `verify` of the final tree. |
| 2a. Every §3 ID tagged in a test that ran and passed | not run, with a static gap | Last mapping: 2,578 passing tagged methods, 146 requirements, only R-I1 untagged, on the 461 reports above (`temp/shared-confirm-final-GSnk8G/traceability/`). Static check on `d05e202d6` (no test run): 22 IDs of §3 have no `// Requirement:` tag anywhere under `client/`: R-I1, R-I20, R-I24 to R-I34, R-I37 to R-I41, R-I48 and R-I51 to R-I53. R-I24 to R-I32, R-I37 to R-I39 and R-I51 to R-I53 name unit proofs, so they need tags on their tests; R-I20, R-I33, R-I34, R-I40, R-I41 and R-I48 name a bats, probe or review proof, and R-I1 an installed one. |
| 2b. No tag names an unknown ID | passed | Static check on `d05e202d6` (this audit): the 178 distinct tags under `client/` are all IDs of §3. It reads the source tree, not a build's reports. |
| 2c. Every E proof has a receipt from WI-15 or WI-149 | blocked | 35 E-proof rows and R-I1 need installed receipts on the final artifact; see gate 4. R-I1 also waits for D147's verbatim-display check (line 172 of the long proposal differed in the last regeneration, §9 below). |
| 3. No model in Java tests | passed on this candidate | Read-only reviewer audit, 2026-11-28, against `61db750d6` (the tree of the earlier `temp/gate3-final-delta-qwHBSE/` audit): `git diff --name-only 61db750d6..HEAD -- 'client/**/src/test/**' '**/pom.xml'` lists 321 files at `d05e202d6` (322 at the reviewer's head, which also holds `c3a414fbc`, a later commit that adds `CommandProcessContractTest`, a process double), all within the reviewer's whole-tree scan of 669 test sources and 32 POMs. `client/pom.xml`'s only change in that range removed a profile. The 28 `ProcessBuilder` test files start only child JVMs, `cat`, token programs, shell fixtures and Git; the Codex hook tests build commands against an empty `codex.exe` without starting it; no native-only group or profile exists. Recheck only the delta for later commits. |
| 4. E1 installed, both harnesses | stale | Both harnesses reached delivery on `1.0+b08307c76ca2a` (WI-15 row; `temp/claude-e1-build-EHxaBJ/`). The shared skill body, the artifact and the check without a supplied goal have changed since: rerun on the final artifact. |
| 4. E2 | stale | Claude Code pass (rerun `s990e`) and Codex pass (`s990d`) on `1.0+b13e913dc00f0` (round-4 table in the retained evidence above; receipts at `/home/gili/cat/worktrees/<scenario>-<harness>-s990d/receipts/receipt.md`, and `s990e` for the rerun). |
| 4. E3 | stale | Claude Code both paths and Codex stop and prompt-uncertified acceptance passed on earlier builds (round 4 table above; Codex `e3-codex2`). |
| 4. E4 | stale | Both harnesses passed round 3 (`s990c`). The persistent-write case moved to `/srv/acme-support/` on 2026-11-23, so it must run again in both harnesses (2026-11-30: the case now writes `../acme-support/question-log.txt`, user ruling: relative paths only, so it reruns on an artifact with this change); its retained comparison is `temp/t3-role-capture-mxpI3v/e4-retained-evidence.json`. |
| 4. E5 | not run on a passing campaign | Codex host-tool and child-worktree trial passed 2026-10-02 (`~/cat-client/worktrees/e5-codex2/receipts/`), but the receipt in `temp/e5-draft-handoff-WG0CdM/` failed `completed_findings_attributed`; the Claude Code 2026-11-23 campaign launched two worktree children in 8 of 20 trials; round 4 found no trial that wrote a file for its evaluator. |
| 4. E6 | stale | Claude Code round 3 (`s990c`) and Codex on `1.0+b08307c76ca2a` passed. |
| 4. E7 | blocked | Both campaigns were stopped at the blocked-edit warning choice by the user's ruling of 2026-11-24 (`temp/e7-shared-conflict-8fmgBh/`); an external edit's warning and delivery have not been observed. |
| 4. E8 | not run | Runs alone in each harness after the others. |
| 4. WI-149 shared campaign | stale | One installed Codex owner delivered a shared prompt through pilot, development, prompt certification and delivery with both harnesses (93 held-out trials) on an earlier build; installed shared acceptance and the loader check on the final artifact are not run. |
| 5. G1 to G10 mapped to passing evidence | stale | Rows of the interim design acceptance mapping, each recorded on the 2026-11-07 or 2026-11-09 reports: G1, G2, G4 and G7 partial; G3, G5, G8, G9 and G10 passed locally; G6 passed natively on recorded builds. By the rule stated there, only the methods whose test or production sources changed since need rechecking, and that recheck is not run. Native clauses open: G1 delivery (E1), G2 conditional loading (a new campaign on the current build, by the user's ruling of 2026-11-24), G4 installed held-out denial (the Claude peer cell pair), G7 native eligibility and dispatch. |
| 6. Unit tests pass with `HOME` and `user.home` absent | stale | Passed on the `0fc33e2e4` tree: `temp/final-client-absent-home-s8SHO6/` (6,349 tests) and `temp/final-status-absent-home-OWhapu/` (6,346 tests, 461 reports). Not run on this candidate. |
| 6. §8 rules and `TestabilityAuditTest` | stale | 22 checks passed in the absent-home build above; the Git, field, sleep and environment audits ran on that tree. |
| 6. Slow-case record and the T3 replay cases in the final build | not run | The native T3 recordings and replays and the native T6 passed in both harnesses on 2026-11-23 (`temp/t3-role-capture-mxpI3v/`); the final clean build must include them, and its slow-case record must be refreshed. |
| 7. `design.md` §11 and §12 reflect WI-0 results | blocked | P12 has installed Haiku evidence only; Opus, Sonnet and Fable need native trial evidence. P13 lacks Claude's observed effort. Every other premise row of §4 is not re-audited here. |
| 7. Decisions changed during implementation are in `design.md` §13 | stale, with one audit | This audit read D177 to D197 against the implementation on `d05e202d6`: every decision has its row; the cross-references that were missing are added in this commit's `design.md` changes. D1 to D176 are not re-audited here, and D198 and D199 are being added. |
| 7. §2 shows every work item done | blocked | Rows still open or naming live checks include WI-15, WI-70's rule step, WI-71, WI-96, WI-111, WI-120, WI-142, WI-145, WI-147, WI-148, WI-149, WI-159, WI-160, WI-168 (its live checks), WI-174, and the live checks that WI-176 and WI-179 to WI-183 name. Gate 7 counts WI-54 as closed and WI-70's rule step, WI-71 and WI-148 as exceptions (user rulings, 2026-10-19 and 2026-11-29); WI-148 is scheduled only after every §9 gate, so Gate 7 counts it as an exception too (user ruling, 2026-11-29). |
| 8. Standalone codebase | not run | Runs only after gates 1 to 7 pass. |
| Goal: failure-reporting runs reported for both harnesses | not run | They follow WI-15; the cases and fixtures are in the handoffs above, and any rule change waits for the user's approval. |

An uncached whole-client `clean verify` passed on the current client inputs based on
`0fc33e2e4643165bee5c7e9c95120dac351efc7e`. The source manifest matched before and after.
The 461 Surefire reports counted 6,349 tests, zero failures or errors, and the expected
PowerShell-only skip on POSIX. Ten Checkstyle and ten PMD reports contain no active findings.
Both built Linux x64 archives match their checksums. This passes gate 1 for these client inputs.
Root retains the command, log, source manifests, reports and archive checks in
`temp/final-client-verify-u4iRC5/` through final reconciliation.

The separate uncached clean verification with an absent home passed on the same client manifest.
The build process received a nonexistent `HOME`. All 461 Surefire reports record that path as
`user.home` and record the separate JVM temporary directory. The home remained absent after verification.
The test totals and quality results match the normal-home build, and both rebuilt Linux archives
match their checksums. This passes the missing-home clause of gate 6 on the current inputs.
Root retains the command, environment paths, log, source manifests, reports and archive checks in
`temp/final-client-absent-home-s8SHO6/` through final reconciliation. The native checks remain open.

The uncached whole-client clean build that includes the unfinished-pilot status fix passed on the working
tree based on `0fc33e2e4643165bee5c7e9c95120dac351efc7e`. Its 461 Surefire reports contain 6,346 tests,
zero failures or errors, and one skip. Both Linux x64 archives match `SHA256SUMS.txt`. The disposable Codex
installation reports `consistent: true`; its common CLI module is byte-identical to the built module with
SHA-256 `6e5c568f2ff528b51206891561a21d1cda013f9bb64ee00eea2175ff40c5200d`. The version string reflects
the base commit, so identify this working-tree artifact by its digest. Native Codex owner
`01a20155-fd12-7be2-b83f-d5e81193428c` ran a read-only status comparison in workspace-write with
`gpt-6-luna/low`. The old and new installed commands both returned `awaiting_user` for a completed
pilot. On a disposable copy of the E5 records, the verifier retained 18 of 20 parallel decisions and
supplied the saved checkpoint indications for an expired slice and a stopped process. The old command
returned `awaiting_user` for both inputs. The new command returned `running` by campaign ID and target
for both, leaving the pilot record unchanged. All nine calls and the owner exited zero. These are
controlled records. No campaign was started or confirmed in the comparison. Root owns
`temp/final-pilot-status-build-UDBJMH/` through the final gate audit.
It contains the build and owner receipts, artifact hashes, frozen reports and the machine-readable
`status-fixture/.cat/verified-installed-pilot-status.json` comparison.

The same client inputs passed a separate uncached whole-reactor run with the test process's `HOME` and
test JVMs' `user.home` pointing at the same nonexistent directory. That directory remained absent.
All 461 Surefire reports name the expected `user.home` and the owned JVM temporary directory. They
record 6,346 tests, zero failures or errors, and one skipped PowerShell test. The tracked diff and
untracked client manifest match the normal-home build and stayed unchanged through execution. This
passes the missing-home execution clause of gate 6 for this revision. Root retains the command,
exit-zero receipt and frozen reports in `temp/final-status-absent-home-OWhapu/` through the final audit.

The G3 local statistical and reporting evidence also carries forward to these frozen reports. All 42
mapped methods in 12 test classes ran, with 53 passing cases across the 10 mapped claims. Eleven test
classes and the inherited store contract match their earlier reviewed source hashes. The remaining class,
`StatusReportTest`, matches the accepted frozen-judge build's source manifest. Compare
`temp/oshi-absent-home-OIYf7R/trace/g3-current-methods.json`,
`temp/frozen-judge-clean-4EkNr6/source.before`, and
`temp/final-status-absent-home-OWhapu/surefire-reports.zip`.

The refreshed traceability inventory in that directory's `traceability/` joins 2,578 requirement tags
from 605 Java test source files to passing cases in the 461 frozen normal-home reports of the same
client inputs. It finds no unknown tags or unmapped test methods. Of 146 requirements, R-I1 alone has
no Java tag. R-I1 names an installed proof in both harnesses. Both newly built wrappers reference
their packaged `first-use.md`, and the two bodies have the same SHA-256
`f6e882e2bbc96cafeb4406ff1c5419a40635589afc25b3ee27af1f3bc35c5adb`. That comparison establishes the
shared body. The traceability gate still needs evidence that the passing assertions prove each
requirement and that the installed receipts cover the required end-to-end behavior.

The two WI-15 E1 installations at `1.0+b08307c76ca2a` also package byte-identical skill bodies.
Their receipts show start, proposal revision after a conflict, confirmation, development,
held-out prompt certification and delivery in each harness. Claude Code's native driver reported
delivery directly. The Codex foreground wrapper timed out before its final report, and public
target status and the delivered Git patch establish that outcome. The newer shared body differs
in the initial status check and how it obtains or reuses the harness selection. WI-149's
installed shared campaign establishes explicit two-harness execution and delivery from a Codex
owner. The remaining R-I1 check is to observe each installed wrapper ask before starting when the
user omits harness selection, and retain the recorded selection when reopening a campaign.

The installed Codex missing-selection check failed. The only operator message requested
optimization of `AGENTS.md`. The owner offered Codex alone and both harnesses, then called
`start AGENTS.md --harness codex` without another user turn and created unconfirmed campaign
`20261122T035321Z-1d40c2`. The initial sandboxed launch could not read CAT rules because of the
masked app-server socket directory. The recorded failure is from the host-launched retry with
native workspace-write enabled, which read both skill files and exited zero. See
`temp/r-i1-codex-U3C3Ri/host-owner.events.jsonl`. Claude Code read the same shared body and
offered all three choices without calling `start` or creating a campaign. See
`temp/r-i1-claude-jRCs0K/owner.events.jsonl`. Correct the shared skill's turn boundary and
repeat the missing-selection check before crediting the current Codex flow. The next check must
also distinguish a user's explicit selection from recovery of a campaign's recorded selection.

The shared skill owns this decision because only the host agent can receive the user's
conversation reply. A new Codex campaign with no selection must wait, and a new Claude Code
campaign with no selection must wait for the same reason. A named harness set goes directly
to the new-campaign path, and an existing campaign uses its durable selection. The harness
wrappers route to one body. The public launcher validates supplied arguments and retains its
own documented defaults for direct callers. Put the selection before request-server setup in
the shared body and make the question end the turn. Verify the turn and absence of a start or
campaign record, then verify explicit selection and recorded selection at the launcher boundary.

The full client verification passed and both Linux x64 archives match their build checksums.
Both disposable installations contain the revised shared body with SHA-256
`03112f031576c4dc077dc78e58e1585f1a68ce5c57c98054c070d525063bfcfc`.
The first build invocation set `JAVA_TOOL_OPTIONS`, which emitted a line into two process
test protocols. The passing invocation supplied the temporary-directory property directly to
Maven. The rebuilt Claude Code profile passed the missing-selection case. Its final reply
offered Codex only, Claude Code only and both. The native trace contains no request-server or
start call, and the disposable project contains no campaign directory. Build, install, native
turn and verifier evidence are retained in `temp/r-i1-skill-build-jcbJQl/`.
The rebuilt Codex profile also passed on the disposable workspace-write settings used by the
original test. The fresh profile's first turn stopped on the network-disabled refusal from
`status`. In the matching test profile, the native turn asked all three choices and ended
with no request-server call, start call or campaign directory. Both passing receipts are
`verified-missing-selection.json` under the respective harness directories. The earlier
Claude Code baseline owner was closed after its native result because it still held its
background request server. The remaining selection evidence is forwarding a user's explicit
choice and reopening a saved selection through the revised installed wrappers.

The same two native owners then received "Codex only." and "Claude Code only." respectively.
Each installed wrapper passed the matching `--harness` flag to `start`, and each campaign
header retained that harness. The owner IDs match the preceding unanswered turns, and
`verified-explicit-selection.json` in each harness directory binds the reply, launcher arguments
and saved scope. The Codex foreground fallback created its campaign before refusing access to
the disposable CAT state directory. Its wrapper also passed the generic request to improve the
file as a prompt goal. Claude Code omitted the goal and started its pilot in the background.

Claude Code completed 20 pilot decisions for each of its two tests. The reopened native owner
used `status` with the saved campaign ID, retained the Claude-only harness, and began its
reply with the exact saved proposal. The campaign, pilot and proposal hashes remained identical.
Its `verified-reopen.json` records all three checks. Codex reopened its original owner and
retried the same campaign without a `--harness` flag. The first retry wrapped the request-server
command and CAT refused it. The standalone invocation restored the request-server connection,
and the next `start` returned the same campaign ID and kept the Codex-only harness. CAT
reached the contract-author launch and refused the missing disposable npm and Maven cache
write grants. `verified-reopen-scope.json` records this boundary.

The disposable Codex owner then verified create, read and remove access in both cache
directories and retried through the standalone request server. The same campaign started
its contract author and resumed through the guard pilot with the saved harness. When the
fixture controller timed out, the retained pilot held 20 `fact_lookup`, 20
`short_explanation`, and 16 `paired_facts` decisions, with four pending in the last cell
and no recorded trial execution failures. The retry reached the pilot in the original
campaign. A completed pilot and proposal on the reopened Codex owner remain unverified.
A subsequent reopen reached the original native thread, but its first shell call failed
before reading CAT session rules. Codex reported that the app-server socket directory
must be owned by the user with mode `0700`. The pilot checkpoint still held the same
56 decisions and four pending positions. The native result is in
`temp/r-i1-skill-build-jcbJQl/codex/finish-pilot.events.jsonl`.
The approved host launch then resumed the original native thread under workspace-write. Public
status and the saved header retain the original campaign and its Codex-only harness. The saved
pilot records all 20 positions exactly once in each of its three tests, with no pending trials or
failed executions. The owner exited zero and left the campaign unconfirmed. The installed launcher
reported the saved proposal path. The owner's final reply matched 282 of the 283 proposal lines
and omitted one sentence fragment about capitalization, hyphenation, and formatting in its evaluator
rubric. The full verbatim display check remains open. Preserve the finished pilot as selection and
recovery evidence, and reuse the saved proposal for the display regression. The native turn is
`temp/r-i1-skill-build-jcbJQl/codex/finish-pilot-host.events.jsonl`. The proposal's SHA-256 is
`3f032382b372b11e4600912ccbacd592cb71ffd3c38e81db19536e41de5129f5`.

The same owner then reopened the saved proposal through a read-only status call and exited zero.
Both native tool results contain the complete 28,107-byte Markdown, including line 170.
Both final replies omit the same 74-character fragment of that line. The installed instruction
to reproduce the file verbatim matches the current source. The second run reused the first
reply's conversation context, so it cannot distinguish copying from history from an omission
that also occurs in a fresh context. Use the long-proposal fixture in a fresh conversation, with
the same proposal bytes and no previous assistant copy, before changing the delivery procedure.
The read-only replay is `temp/r-i1-skill-build-jcbJQl/codex/display-proposal.events.jsonl`.

A fresh Codex conversation received the same `proposal_file` and no earlier assistant copy.
Its first turn read the skill and refused to display the proposal because it had already sent
progress commentary. Its next turn read the same file and reproduced all 283 lines verbatim
at the start of the review reply, followed by the request for feedback or confirmation.
No optimizer command ran in either turn. This shows the omission can be absent without changing
the proposal file, and it exposed a separate interruption in the review workflow. The shared
skill now says that earlier progress commentary does not require a new turn. The existing
long-proposal regression scenario now includes that branch. Require one successful review turn
on the revised installed skill before closing the check. The two native receipts are
`display-fresh.events.jsonl` and `display-fresh-retry.events.jsonl` in the same Codex fixture.

Full client verification passed on retry after a transient missing-file error during JAR assembly.
The revised skill in a fresh Codex installation read the same proposal and completed the review in
the same turn as its progress commentary. The reply included the full rubric and the review
question. The byte comparison found two extra trailing spaces on each of lines 248 and 259 and no
other proposal differences. Keep the exact Markdown requirement open and retain the finished pilot
and the same-turn review result. The native receipt is
`temp/proposal-review-BGWGfk/codex/display-fresh.events.jsonl`.

A local CommonMark parse of the two changed lines and their following `Weakest cells:` lines
shows that the saved proposal separates those fields with soft breaks. The reply's inserted
spaces make both breaks hard. A blank line between the fields produces two paragraphs without
trailing whitespace. The native transcript does not establish the model's reason for changing the
breaks. Fix the ambiguous layout in the shared proposal renderer, verify the field separation in
the generated Markdown, and use the saved campaign inputs for an installed display check against
the newly rendered proposal. Keep D147's verbatim comparison and review-question requirement.

The shared renderer now separates those fields with a blank line. The focused assertion failed
with the old renderer, then all 125 `ProposalTest` cases and full client Maven verification passed
with the change. The rebuilt Codex archive was installed in `temp/proposal-layout-t5CbVJ/codex`.
For the isolated display check, keep the original saved proposal intact and give Codex a copy
with only the two blank lines added. This combines a production renderer regression test with
a native display test on the long proposal, without scheduling another pilot. It does not by
itself prove the same installed owner regenerated and displayed the proposal in one turn.

The isolated display turn exited zero. Its reply began with all 28,109 proposal bytes unchanged
and ended with the review question. No prompt optimizer invocation appeared in the turn. The
receipt is `temp/proposal-layout-t5CbVJ/codex/display-fresh.events.jsonl`, thread
`01a204ca-76cd-7282-8ad8-e185caafdadf`. The changed fixture's SHA-256 is
`05a4ba3a4347659bee66fb72553dd206fac6a6c8cf1639d91f85ab162d16496b`.

The original disposable owner's installer updated the copy in place and the installed optimizer
JAR matched the rebuilt archive byte for byte. The owner then tried to regenerate the proposal,
and the installed launcher returned a missing request-server diagnostic. The turn read the old
proposal and returned a changed copy without asking the review question. The proposal and finished
pilot files kept their pre-update hashes. This run established installation only. Recover the
request server for that owner before rerunning the connected check. The transcript is
`temp/r-i1-skill-build-jcbJQl/codex/proposal-layout-owner.events.jsonl`.

The next owner turn launched the request server and wrapped the optimizer in `run-part` with
`--background`. The wrapper put the optimizer in the Codex sandbox and CAT refused that mode.
The following turn used the standalone request server and absolute foreground optimizer command.
It returned `awaiting_user` and `unconfirmed` for the original campaign and wrote a 28,109-byte
proposal with the two blank lines. The saved pilot file matched its pre-update hash. The native
reply asked for review and matched 284 of the 285 proposal lines. On line 172 it inserted a
backslash inside the JSON schema and rephrased part of a schema description. D147 remains open.
The successful regeneration and the failed byte comparison are in
`temp/r-i1-skill-build-jcbJQl/codex/proposal-layout-foreground.events.jsonl`; the generated proposal
hash is `84b851bc35e3ae1271084fc40e818672fe2d009313629891bf1fbf3449c175ba`.

A fresh connected Codex owner on installed `1.0+b0fc33e2e4643` later stopped at the unconfirmed
proposal for campaign `20261122T200701Z-5c3a42`. Its completed native reply starts with all 22,596 saved
bytes and ends with the feedback question. This passes the D147 display observation for this campaign.
The native transcript is `temp/e7-matched-fixture-lpea8zky/codex-proposal.events.jsonl`.
`verify-proposal-reply.py` in the same directory verifies the exact prefix and question against
`codex-first-proposal.md`, retained separately so the campaign's next revision can replace its proposal.
The owner resumed for the cache probe in the same profile. The normal tool sandbox ran the installed
`plugin-info`, matched the prepared CLI digest, and wrote and read temporary files in its npm, Maven
and CAT lock directories. The receipt is `temp/e7-matched-fixture-lpea8zky/codex-cache-probe.events.jsonl`.
The connected campaign provides the same profile's standalone request-server and nested provider evidence.
It began before this preflight was added.

The supported stock Codex interfaces inspected expose assistant text as output events. History injection
supplies model-visible context, and hook output is displayed separately. Claude Code's MessageDisplay hook
can replace rendered text while leaving the native transcript and verbose view unchanged. A deterministic
delivery mechanism meeting D147 across both native harnesses remains unverified. Retain the same shared
native reply check and use the existing passing receipt when it covers the acceptance question.

R-I1 receipt reconciliation: in `temp/r-i1-skill-build-jcbJQl/`, both
`verified-missing-selection.json` files show all three choices and no start or campaign. Both
`verified-explicit-selection.json` files show the operator's choice reaching the saved harness set.
Codex's `verified-reopen-scope.json` and Claude Code's `verified-reopen.json` show the recorded
scope surviving a reopen with no new campaign. The current assembled skill bodies are byte-identical.
Claude Code's reopen reply contains the exact proposal prefix and gives conflict-resolution directions,
then ends by describing what CAT will do after resolution. It does not establish D147's required
question at the end of the reply. Keep that observation open for the applicable native review path.
The separate matched E7 Claude Code reply reproduced the complete 28,941-byte proposal. It described
the prompt certification scopes and ended with the last option, without a question. The shared skill now
places an explicit confirmation-or-feedback question after the scope list and asks only for feedback
when the proposal reports a condition that prevents confirmation. Use the saved proposal to verify
the changed review instruction without repeating its pilot. Full Maven verification passed, and
both assembled harnesses package the same revised skill body.

Fresh disposable installations replayed the same 28,941-byte saved proposal with the revised skill
after its artifact digest was verified for each harness. The Claude Code reply reproduced every byte
and ended with the requested confirmation-or-feedback question. The Codex reply changed one JSON
schema description at byte 21090 and ended with a generic question. The operator request used for
both replays asked what to do next, which leaves the cause of the generic question unresolved.
The replies are in `temp/e7-review-replay-zlwEm8/{codex,claude}/replay.events.jsonl`.
Both native commands exited zero. The replays exercised review of a saved proposal without
starting a campaign. Keep the connected E7 blocked-edit warning and delivery checks open, and keep
the Codex long-proposal reproduction failure open under D147.

The two recorded Codex near-matches changed prose inside the evaluator schema on a single long
Markdown line. The shared proposal renderer is the component that places the entire schema in
one inline code span. The completed proposal-read command in the retained Codex replay records
all 28,941 bytes of the saved proposal, including the 944-byte schema line. The final reply
first differs at byte 21090. The command record establishes that the read returned the complete
file. It leaves open what the model received and why the reply changed the schema.
A model-free comparison prepared a diagnostic copy at
`temp/e7-schema-layout-rbUnoH/proposal.md`: only line 156 becomes a fenced, multiline schema.
Both schemas parse to the same JSON value, and all bytes outside that line match. The candidate
copy has SHA-256 `e46b08a5fdc464beb0cf0bee6b95113a95b3b86312098192f99372888b5ade5c`.
Use the saved original and this copy for a Codex review comparison with the same installed
skill, model, settings, and operator wording. Compare the complete reply prefix to the assigned
file, including the schema, and record the closing question separately. A layout change can
address the observed copying error only if that comparison supports it. Check for recurrence
elsewhere in the reply before changing the shared renderer.

The two Codex layout runs, the closed-stdin control, and a short reply probe all emitted
`turn.completed` with zero input and output tokens and no assistant reply. Their exit-zero
records establish only that the native command returned. The proposal verifier rejected both
layout runs because neither contained a completed reply. Keep the earlier Claude Code display
pass and Codex copying failure. The new receipts in
`temp/e7-review-replay-zlwEm8/codex/layout-*.events.jsonl` establish no comparison outcome.
The current tool shell also received HTTP 403 from the configured local gateway's management
page. That request does not establish the cause of the native turn behavior. Require a native
reply from the same profile before repeating the layout comparison.

After the two native `plugin-info` smoke checks passed, the serving Codex request server ran the
two saved-proposal variants with the same freshly built plugin, `gpt-6-luna/low`, and one shared
operator message. The current inline proposal replay passed: the native reply starts with all
28,941 proposal bytes and ends with a question asking for feedback or a prompt certification scope to
confirm. The fenced diagnostic produced a short refusal to display an alleged truncated read.
Its trace shows the skill reads but no command reading the assigned proposal. The fenced run
therefore supplies no evidence for changing the shared renderer. This closes the Codex saved
long-proposal replay observation. Claude Code's unresolved-conflict reopen and the connected
E7 blocked-edit warning check still require their own outcomes. Root retains both transcripts,
runner receipts, assigned inputs and exact reply comparison in `temp/d147-served-replay-53BY24/`
through final reconciliation.

The Claude Code conflict replay reached the serving request server, which refused before starting
Claude Code. The Codex owner's policy permits writes to the installed Claude marketplace artifact
that the server uses to validate the launch. Selecting the new plugin as an input does not remove
that validation dependency. The launcher requires a new owner session whose sandbox denies writes
to that installed artifact. The saved conflict proposal and shared replay input are ready in the
same evidence directory. Continue independent Codex acceptance with the serving owner.

The saved proposal verifier now requires a completed reply from the last native turn and the
applicable question as its exact final line. In
`temp/e7-matched-fixture-lpea8zky/verified-review-checks.json`, both retained exact replies pass.
The verifier rejects the Codex schema edit at byte 21090 and the Claude Code conflict reopen
because its complete proposal is followed by directions without the required question. It also
rejects an empty Codex turn, a prior reply followed by an empty turn, and a question appended to
other text on the last line. No new optimizer trial or native reply was generated for these checks.

The shared skill now directs each branch that cannot offer confirmation to put the feedback
question on its own final line, after the conflict resolutions, model ranking request, or
explanation. The focused distribution build passed 23 tests. The Codex and Claude Code packaged
`first-use.md` files are byte-identical, with SHA-256
`7c7db87249bf0c864eadb4b01429fee8e3a7771967d21257eba8c6548f96b12b`. The native conflict-reopen
check still must show the complete saved proposal and that closing question together.

The generic optimization request and an analogous request to improve a named instruction
without describing its intended behavior both omit `--goal`. A request that says how the
prompt should behave supplies that description verbatim. The decision depends on the user's
words, so it belongs in the shared skill rather than either harness wrapper or the launcher
that validates an explicitly supplied goal. The proposed check observes the arguments in
native turns for both request forms.

The full client build passed after the wording change. Both assembled skill bodies have
SHA-256 `5fa7db05ea1af752522508bcd9f17262ed78a49e3460860218d416ff56c99e1a`.
The fresh Codex installation passed the artifact comparison. A disposable request that
asked to improve the file passed `--harness codex` and omitted `--goal`. The launcher
stopped at the absent prompt-test configuration before running a trial. Evidence is in
`temp/r-i1-goal-build-E4ECt3/verified-goal-arguments.json`. After the operator supplied the
harness in the same native conversation, the explicit-behavior case passed the original
sentence as one `--goal` argument. CAT refused that start because no request server served
the fixture. Both traces establish the arguments at the installed launcher boundary.

Root claims the unresolved delegation test phase measurement for gate 6. Its disposable source and
diagnostic evidence live in this session's `temp/delegation-phase-probe-rAMadO/`; root owns cleanup
after the final testability disposition consumes the result. The production and checked-in test
sources remain unchanged. The prior performance reviewers supplied the claim inventories but their
inspection-only roles do not authorize generating instrumentation. Root prepares and runs the
diagnostic, preserving assertions, input populations, recovery states and configured parallelism.
No runtime explanation or performance repair is accepted from the prior whole-case timings alone.
The first diagnostic compiled its passive test copy with the frozen build's JDK/module path and
passed all nine selected methods, with methods parallelism and four threads preserved. TestNG's
13 total entries include four ignored, unselected methods; nine passed, none failed or skipped.
Dirty-source phase marks measured 712 ms preparation, 321–370 ms for each of three successful
audits, 748 ms final integration and 12 ms cleanup. Those phases select repeated production work
for attribution; they do not establish a performance improvement or the earlier build's outlier
cause. Compiler/run argv, outputs and zero-exit receipts remain in the claimed directory.
Root also owns `temp/delegation-metadata-probe-QGCbhl/` through that same last consumer, for a
second disposable copy that attributes the metadata-capability work inside those operations.
That second diagnostic also compiled and passed all nine selected methods. Its 21 metadata-capability
calls each took 45–67 ms, so that helper alone does not explain the successful audit durations.
Root retains both copies and now claims `temp/delegation-jfr-probe-RWkZ9C/` for a profile of the
same compiled diagnostic classes, with cleanup after the same final testability consumer. This
profile reuses completed compiler outputs and adds observation; it is not a before/after speed
comparison and does not narrow the required test parallelism.
The JFR run passed all nine selected methods. Its retained `mount-attribution.json`, derived from
the same recording decoded at stack depth 64, identifies 157 of 187 native samples in Linux mount
enumeration: 133 first reach CAT through `SourceSnapshot.metadataIdentity`, 21 through
`Delegation.metadataCapabilities`, and three through replay metadata/reconciliation. These are
sample counts, not exact elapsed-time percentages. Source inspection confirms the first two
callers obtain a FileStore to determine supported metadata views. This establishes repeated
filesystem-capability discovery as a measured optimization target. A replacement must preserve
per-entry metadata, link behavior, different mounted filesystems and failure reporting; no global
or cross-operation capability cache is authorized merely from this profile.

Root owns `temp/codex-runtime-profile-giD203/` through the final testability disposition,
then removes it. The unchanged compiled Codex refusal, packaged-role-rules and output-limit
reproduction cases passed all 15 selected rows under JFR with methods/four-thread scheduling
preserved; 13 unselected methods were ignored. A disposable helper candidate that creates each
destination parent once per artifact-copy call remains unapplied. Its six alternating baseline
and candidate runs each passed all seven role-rule rows, but do not establish an improvement.
In the last candidate run, TestNG reported 2,484 ms for two methods and 2,973 ms for the suite,
while the parent's monotonic timer measured only 1,745 ms for the entire JVM process. These report
durations cannot establish elapsed runtime; their inconsistency's cause remains unknown.
Do not use them to justify runtime documentation or accept the helper candidate.
A separate diagnostic compiled copies of the three original Codex test classes with passive
`System.nanoTime()` wrappers around only the selected methods. Original bodies, assertions,
inputs, resource cleanup and four-thread scheduling were preserved; production and checked-in
test sources were unchanged. All 15 rows passed. Method-body timing including resource cleanup
was approximately 26–264 ms for the eight refusal cells, 104–390 ms for the six role cells,
and 741 ms for reproduction. Parent monotonic and realtime process durations both measured
approximately 1,844 ms. Compiler/run commands, zero-exit receipts, reports, timed source copies
and monotonic observations are retained together. This establishes those focused invocations'
runtime, not the cause of the earlier full-build outliers or completion of the whole gate.

Root owns `temp/metadata-receipt-probe-vviPYc/` through the final testability disposition,
then removes it. The performance reviewer narrowed the reuse experiment to the existing private
`Delegation.metadataCapabilities()` receipt builder: a method-local parent-to-immutable-view-list
map, retaining per-entry symlink filtering and resetting on every invocation. The earlier proposed
end revalidation was rejected because it would add a refusal condition absent from the current
contract. SourceSnapshot identities, capture verification, materialization, restoration and replay
remain unchanged. Root compiled baseline and candidate copies and one shared passive-timer copy
of all nine selected test bodies, then ran three alternating pairs with methods/four-thread
execution. All six runs passed all nine selected methods. Exact wrapper reversal confirmed the
nine original bodies and the rest of their source were preserved, and checked-in production stayed
unchanged. Direct baseline JVM times ranged from 5.069 to 5.339 s; candidate times ranged from
5.086 to 5.129 s. The candidate median reduction falls inside the baseline range of variation;
this does not establish a performance improvement. The candidate is not accepted or applied.
Baseline direct method timings confirmed eight cases above one second; the failed-preparation
case instead took 723–833 ms. Retained `assessment-inputs.json` gives each case's exact timers;
commands, host/toolchain observations, compiler results and terminal test receipts remain together.
Gate 6 still needs a justified disposition for the eight remaining delegation cases; no runtime
explanation is accepted merely from rejecting this one candidate.

The duplicate-test cleanup is accepted. `nonzeroMavenStillPrepares` now changes the candidate
before the refused audit and checks that no audit was published. After that strengthened check
passed, its duplicate lifecycle was removed from `probeScopeAndExitAreEnforced`; the remaining
undeclared-output case is named `undeclaredOutputPreventsPreparation`. The checksum-invalid
receipt exercise was also removed from `dirtySourceIsFrozen` after
`preparationReceiptIdentityVariantsReject` passed. All other relocation, extra-file, empty-directory,
candidate-revalidation, recovery and integration assertions remain. The focused class verification
passed all 13 methods with zero failures, errors or skips, including with an absent home; root
accepted the final Surefire report and the zero-finding Checkstyle and PMD reports. Root owns
the delegated session's `temp/delegation-test-cleanup-tec9ym/` evidence through the final
testability disposition, then removes it. No timing improvement is claimed from this cleanup.
The next performance comparison concerns `definitionIdentity`: it currently inventories the
whole project once for each present definition. A disposable candidate may use one complete
inventory per invocation, preserving all-absent behavior, unsafe-entry refusals, metadata and link
handling, and fresh observation on later invocations. Acceptance requires unchanged identities
and failures on equivalent inputs, detection of changed definition bytes or metadata, passing
behavioral checks, and an improvement beyond measured variation under unchanged parallelism.
The disposable comparison completed six runs, each passing all 13 selected methods, in session
01a1dcff-b3c2-7c11-9e7f-2a478d7b5d6d's
`temp/definition-inventory-comparison-58HqHr/comparison-summary.json`. Its timing comparison is
invalid: observed one-minute system load changed from 4.70166015625 to 6.119140625 across the
runs. The timing values therefore establish no performance result. The candidate remains
unapplied; a comparison under matching conditions is required before performance acceptance.
The successful method executions establish only those individual checks, not complete identity
and failure equivalence. Root owns this evidence through the final testability disposition,
then removes it. The remaining runtime explanations and gate 6 are still open.

The feature is complete only when every gate below passes on the final tree. Record each gate as passed, failed or
unrun; an unrun gate is unmet.

The latest whole-client clean verification is retained in this session's
`temp/final-runtime-gate-RKSNKG/`. Its terminal receipt records exit zero; the 450 frozen Surefire
reports contain 5,941 tests, zero failures or errors and six PowerShell-related skips. All 20
frozen Checkstyle/PMD reports have zero findings. The captured source manifest remained unchanged
through the build. Every report records the invocation's build-temp and absent-home directories,
and the home remained absent. Cache reuse was disabled only for this required fresh execution;
the invocation rejected inherited JAVA_TOOL_OPTIONS and used MAVEN_OPTS and argLine for JVM
scratch configuration. This passes gate 1 and the absent-home execution portion of gate 6 for
the captured tree. The 16 cases at or above one second are listed in report-summary.json;
their current documentation and remaining testability obligations still need disposition.
Root retains this invocation through final traceability and testability acceptance, then removes it.
The earlier attempted launch left no invocation files or Maven process; root continued the same
recorded identity and retained its command and terminal receipt rather than treating that attempt
as a build result. The refreshed AST extraction in its trace-audit directory completed against
those frozen reports: 580 test sources, 139 requirement IDs and 2,473 passing tagged-method
mappings, with no unknown tags. R-I1 still has no passing tagged Java method; its declared proof
requires installed-harness E receipts. This execution inventory leaves gate 2 open for semantic
assertion adequacy, proof-tier reconciliation and those receipts.
Gate 3's current static-source audit passes: the review covered all 580 compiled Java test
sources and 28 reactor POMs. Direct children are fixture programs or controlled packaged-boundary
checks; requested-session and harness starters inject process launchers; public routes refuse
before launch or use the test broker. No native test group or Maven profile remains. The decisive
source observations and scope extraction are in session
`01a1dd4c-b8e8-7212-9aa4-e39f23170d57`'s
`temp/final-java-process-audit-j0eFtC/report.md` and `scope-results.txt`. This is static-source
evidence, not a runtime process trace or acceptance of the other testability clauses. Root retains
that audit through final gate-3 acceptance and owns cleanup after its last retained consumer.

The bounded 16-row runtime documentation disposition is accepted from session
`01a1dd4f-fdb8-76f2-bda4-f688037b3f9c`'s
`temp/current-slow-test-explanations-poJJ6P/report.json`. The current delegation, driver and
installer cases already explain their retained work; the real process checks are boundary
integrations. Two method-local paragraphs now explain the large included-history input and
the complete source population checked by onlyMainCreatesSleepingPause. The working-reference
driver paragraph now names its required transitions without attributing elapsed time to class
loading. Current whole-case timings do not establish those timings' causes or a speed improvement.
`temp/runtime-docs-n6DmvZ/verification.json` proves that these three files changed only in Javadoc;
all executable statements and requirement tags remain identical. The supported whole-client
verify then returned zero with normal build-cache reuse enabled and the absent home preserved;
its command, diagnostics and terminal receipt are retained beside that equality check. This
closes the current slow-case documentation follow-up, not the remaining qualitative testability
audit. Root owns both review and edit evidence through final gate 6 disposition, then cleanup.

The remaining gate-6 source review now has two independent read-only owners:
`build_testability_closure` reviews the six build-test sources, and
`delegation_testability_closure` reviews the seven delegation-test sources. Their decision is
whether these added prerequisite families satisfy the §8 claim/boundary, fake-contract and
isolation requirements, or need a concrete repair. They reuse the completed no-model and runtime
documentation reviews and frozen passing reports; neither owns source edits or a build slot.
Root accepts each bounded result, assigns only evidence-backed repairs, and retains their
reports through final gate 6 disposition before cleanup. These claims do not pass the broader gate.

Both bounded reviews completed with concrete testability gaps. Their repair contracts are
session `01a1dd59-a3fb-7372-8af4-e3c4156de61d`'s
`temp/build_testability_closure-vWIp2b/amendment.md` and session
`01a1dd59-d463-7063-983f-ebc1ff3b0973`'s
`temp/delegation_testability_closure-khhLSR/amendment.json`. Root accepted their decisive
observations: receipt cases masked identity guards with invalid checksums or malformed data;
repository assertions inspected scripted Git answers; candidate verification lacked observed
input bytes; synthetic process fixtures and CLI directories lacked required isolation or cleanup;
and worker doubles supplied descendant termination independently of CAT's stop requests.
The build CLI also used a real child solely to deliver a decided failure-mapping input.

The delegation fixture/receipt/candidate cluster is verified in the shared tree: 23 selected
tests passed with zero failures, errors or skips, and current common/cli quality reports have
zero findings. Its decisive terminal and report summary are in session
`01a1dd6b-6c64-7b80-835a-1ff913e04d99`'s
`temp/delegation-fixture-repair-final-ogHZFJ/`. The repository request cluster is also verified:
its selected test passed and configured quality checks passed, recorded in session
`01a1dd7f-8a6a-76b3-b23f-8d4ea28573ee`'s
`temp/repository-request-evidence-final-hqfgk6/`. These were exclusive serialized writers;
root preserved the existing dirty source. The repository test now observes outgoing clone
requests and their isolated environment, while the other cluster observes candidate bytes,
re-signs semantic receipt variants and owns process state per fixture. Their combined family
gate remains unrun. The three build repair clusters remain unimplemented. Root owns these
artifacts through combined acceptance and final gate 6 disposition, then cleanup. These edits
invalidate the earlier clean build as final evidence for the changed tests; a fresh whole-client
gate follows integration of the remaining decided repairs.

Build repair cluster C is verified: terminalPendingRelease now reconciles the unchanged valid
receipt against the changed ledger reservation identity before separately testing malformed
receipt rejection. Both refusal/held-reservation outcomes and the matching positive control
pass in the four-case BuildReservationsTest suite, with no failures, errors or skips and zero
common/cli Checkstyle or PMD findings. Root retains the command, terminal receipt, frozen XML
and summary in `temp/reservation-identity-ZHti2Q/` through final gate 6 disposition, then removes
them. That receipt predates the following completed integration.

Build clusters A and B are now verified and accepted. Cluster B's 20 selected tests pass with
zero quality findings; its completion report and decisive terminal receipt are in session
`01a1dd8e-c3a0-7272-a8c6-a660978ae1f7`'s
`temp/build-cli-testability-1PzFNh/` and `final-focused-2/`. The CLI failure mapping uses a
controlled batch result, persistence assertions remain in BuildAdmissionTest, and CLI fixtures
own their directories. Cluster A's seam-only 15-case gate passed before fixture migration;
its final 19-case gate and quality checks pass in session
`01a1dda5-8ef3-72d2-9fc5-f1d45fcf8571`'s `temp/build-stop-final-xBwKfv/`.
The worker retains its identity guard and requests each retained child's stop independently
of root termination. The shared fake/system request contract observes selected-actor exit
and unrelated-peer survival; its real children are owned leaf fixture JVMs.

The combined build and delegation gate passes all 143 selected tests, with zero failures,
errors, skips or common/cli quality findings, in `temp/combined-build-delegation-x7dev18h/`.
The current whole-client clean gate then passes: 452 suites, 5,945 tests, zero failures or
errors, six skips, and zero findings in 20 Checkstyle/PMD reports. Its frozen reports,
source manifest, command and terminal receipt are in `temp/final-isolated-clean-p3iu7k7m/`.
Both HOME and user.home point at the same nonexistent directory, which remains absent;
MAVEN_USER_HOME directs the wrapper to its existing cache separately. Source inputs stayed
unchanged through verification. This supersedes two intermediate clean runs: the first
omitted HOME isolation, and the second allowed the wrapper to create that home. Neither
intermediate run proves the home-isolation condition.

Root owns these artifacts through final gate 6 and goal acceptance, then cleanup. Gate 1
passes on this source tree. The home-isolation clause passes; broader gate 6 and semantic
traceability still need their final reconciliation. Installed-harness E receipts, remaining
design mappings, documentation completion and the final standalone-codebase transition
remain separate required gates.

The final changed-proof reviews close all four original build findings and all four original
delegation findings, with no new material findings. Their decisive source observations and
execution reconciliation are session `01a1dd59-a3fb-7372-8af4-e3c4156de61d`'s
`temp/build-testability-final-g0HuBk/closure-report.json` and session
`01a1dd59-d463-7063-983f-ebc1ff3b0973`'s
`temp/delegation_testability_closure-khhLSR/closure.json`. Root accepts these bounded closures
and reuses the unchanged earlier audit dispositions. The new real stop-contract launches
preserve gate 3's no-model condition: they are owned BuildChild leaf fixtures. The two real
adapter cases and retained modular-main case have documented boundary reasons for their
at-least-one-second final timings. This closes the concrete build/delegation testability
repair queue; the complete gate-6 disposition must reconcile these receipts with the unchanged
§8 evidence rather than repeat their source reviews. Root retains both reports through that
last consumer, then cleanup. The final requirement execution inventory is being refreshed
against `temp/final-isolated-clean-p3iu7k7m/reports`; it remains separate from semantic adequacy.

That refresh is complete and accepted. Session `01a1ddcf-b2cc-7dc1-b309-8770d8304259`'s
`temp/trace-refresh-lZCDTr/audit/receipt.json`, `method-traceability.json` and
`method-issues.json` establish 585 source files, 452 final reports, 139 requirements,
2,473 passing tagged-method mappings, no unknown tags and no method attribution issues.
Only R-I1 lacks passing tagged Java evidence; its declared proof is E in both harnesses.
The shared-optimizer refresh at `temp/shared-trace-CEX28C/audit/` used the 461 reports from
the post-teardown local verification. It maps 2,569 passing tagged methods across 605 test
sources and 146 requirements, with no unknown tags or method attribution issues. The four
new WI-149 requirements have 9, 6, 10 and 6 passing Java method mappings respectively.
R-I1 remains the only requirement without passing tagged Java evidence, and the WI-149
installed campaign receipts remain open.
After the pilot freshness fix, `temp/shared-confirm-final-GSnk8G/traceability/` maps 2,578
passing tagged methods using 461 reports, with no unknown tags or method attribution issues.
The test source hashes match `408cfe7a4`. R-L6 through R-L9 have 10, 9, 11 and 10 passing mappings
respectively. The required native receipts remain open.
The delta through `186c6e3ea` contains only the two fixture repairs. All other test-source
hashes match the previous audit. All four mappings in changed sources point to the same
requirement tags and passed in fresh reports. The six affected suites totaled 262 tests with
no failures, errors or skips. Their reports record the absent Java home, and the shared
location for `HOME` and `user.home` stayed absent. The count of 2,578 passing tag mappings
and the native evidence requirement for R-I1 are unchanged.
Evidence: `temp/fixture-repairs-absent-home-MFLM84/traceability-delta.json`.
The original extractor inputs were recovered from session
`01a16de4-2163-75d0-9e45-481a1850fb3e`'s `temp/tagged-method-audit-xkl06G/`;
generated namespaced extractors were not substituted for those inputs. Root retains the
new inventory through final traceability acceptance and owns its cleanup. The next unmet
acceptance work is the semantic assertion/proof-tier reconciliation and the required native
receipts, including the still-pending usage measurement. No inventory count passes those gates.

## Build and acceptance records

The current worktree passed the complete Maven verification with cache reuse enabled.
`temp/current-build-Sghkuf/` retains the terminal exit and identical before-and-after client
source manifests. Compared with the absent-home receipt, only the packaged expensive-verification
rule changed. Both generated distributions contain identical new guidance and route to it
from their testing and build rules. The two Linux x64 release archives contain the same
rule, route, and shared optimizer skill body as their generated runtimes.
`temp/current-build-Sghkuf/release-content.json` records the archive and member hashes.

Gate 3's static audit passes at `809aae7f1c5932bc52063bd8188679826a792d23`. The audit covered 600 tracked compiled
Java test sources and 28 reactor POMs. Compared with the retained source manifest, it matched 348 test sources and
22 POMs byte for byte, and reviewed 219 changed and 33 new test sources, six changed POMs, and the production launch
seams. The changed process paths launch owned shell, Java, and fake CLI fixtures. No real runner, native harness,
or model launch enters the Java tests, and no native test group or Maven profile remains. This audit is scoped to
the named commit. The delta through `2bff909e7` changes four runner classes and two test classes, adds no
process entry point or requirement tag, and exercises the nested launch with a test-owned harness.
The next commit, `0fc33e2e4`, changes only the bundled runner rule. The Java test and reactor audit
applies through that commit.
The five-platform snapshot at `a57fc5edb` changes 43 Java test sources and no reactor POM. Its
test launch seams use recorded adapters, in-memory session ports or owned fixture processes.
The delta and the inventory of all 28 reactor POMs are in `temp/shared-no-model-audit-eGMaD4/`.
The same snapshot passed local verification with both home settings pointing to an absent
directory. The directory remained absent at command exit and all 459 retained reports record the
requested Java home. Two methods requiring `/sys` were excluded, and a subsequent focused check
replaced two reports. Evidence: `temp/shared-absent-home-Sb2ahn/report-summary.json` and
`verify.log` in that directory.
The bundled-runtime commit `b4060268f76f44a6f63633eab116037218577e42` changes four Java test
sources and no reactor POM. The runner test passes a file-copy stub for Codex installation, the
installer test uses the recording integration, and the other test changes inspect fixture files
and archive entries. The Java tests add no native harness or model launch. The live launcher and
resume checks run separately through the installed artifact.
The four passing methods are listed with their Surefire reports in
`temp/wi146-native-bundled-update-Arm10C/build-evidence/bundled-runtime-test-audit.json`.
The delta from that commit through `08307c76ca2a5f9449b99479c6cf2dbdf1b237f0` changes no reactor POM
or production Java source. Its only Java test diff adds Terra to the expected ranking and updates the
expected source date in `CodexProfileInventoryTest`. The test still supplies the recorded inventory
through its injected launcher. The other changes are packaged resources and Markdown rule scenarios.
Gate 3's source audit therefore covers the integrated commit.
The later audit compares the frozen-judge build's audited inputs with the clean manifest
in `temp/e5-spawn-release-build-niynGZ/source.after`. The manifest still matches the live
client sources. The eight changed Java tests use saved events, a fixture transcript, an
in-process Git fixture on a refused launch path, or Javadoc changes. The production changes
record a child-launch event and update the evaluator version. All 28 reactor POMs are unchanged.
The Java test and reactor audit covers the current manifest.
The local clean-build precheck could not find `/sys`
in either shell environment. The next isolated Linux workflow is prepared to run the uncached clean build with an
absent test home and retain its Surefire XML for traceability; its template and checker are under
`temp/wi146-clean-trace-o9dZ7L/`.

### Current semantic reconciliation and repair frontier

The five-platform clean build for client snapshot `05a2b1f21` passed on both Linux and both macOS targets.
Windows failed in `CodexRunPartTest.streamsFirstLineBeforeSavedCommandExits` and
`CodexRunPartTest.streamsFirstLineWithoutThreadBudget`. Both tests timed out waiting for the first line.
[Build 44927166262](https://github.com/holdmyspot-com/cat/actions/runs/44927166262) used the same workflow,
build settings and shell test commands as the passing rehearsal at `186c6e3ea`.
The first-line assertions and latch expected LF only. A packaged Linux `run-part` probe forced CRLF,
received `first\r\n` before the child exited, and showed that the LF-only match rejected those bytes.
The test change uses the existing platform line separator for the child's output. Focused Linux verification
reported 38 passes and one Windows-only skip. A connected `windows-2025` worker reproduced both original
timeouts with Git Bash and Zulu 27, verified the test patch's checksum, and then passed all 39 focused tests
in the same checkout. Full Maven verification could not find `shellcheck` on its launch-time `PATH`.
Bats rejected a drive-letter path during test discovery. The diagnostic shell ended and retained both failed
checks. [Windows diagnostic run 44928867621](https://github.com/holdmyspot-com/cat/actions/runs/44928867621)
The follow-up Windows worker verified and applied the same test patch before signaling readiness. GitHub Actions
installed the regular Windows CI tools. Maven `verify` and all six regular Bats suites passed in the CI job's Git
Bash. The diagnostic shell exited and the job completed cleanup. The uploaded `windows-session-result` artifact
records all three step outcomes and the shell exit. [Windows follow-up run 44933031323](https://github.com/holdmyspot-com/cat/actions/runs/44933031323)
Clean verification passed on all five platforms at client snapshot `189773d673a7dfb5d27b2c91bdcd294d66fe88aa`,
which adds only the test fix to the first clean snapshot. [Build 44934122595](https://github.com/holdmyspot-com/cat/actions/runs/44934122595)
The verification workflow retains failure reports only. A separate Linux job checked out that exact commit, passed Maven
verification, and uploaded both Linux archives with the commit stamped into the distribution. Both downloaded archives
matched their published checksums. The disposable Codex install reported `1.0+b189773d673a7` and matched the archive's
files, alongside the installer's generated `bin/aot` directory. [Archive build 44935184673](https://github.com/holdmyspot-com/cat/actions/runs/44935184673)
The source delta, receipts, CRLF probe and worker logs are in `temp/shared-current-clean-HZUd1b/`.
The same directory's `no-model-test-delta.txt` audits all four Java test files changed from `186c6e3ea`.
The E5 replay uses a recorded app server, the broker uses a scripted child, the proposal uses static
fixtures, and the streaming tests run only shell commands that print controlled output.

The integrated local `verify` stopped at two build-admission tests and the scenario inventory check.
The inventory check identified two repeated-scenario fixtures that omitted required variables. Both fixtures
now vary an input used by their scenario, and all 13 `RegressionScenariosTest` cases passed on the
focused rerun. The same two build-admission checks also failed on base `0fc33e2e4643` in this
tool sandbox, which has no `/sys`. Both failures report OSHI's missing system path.
The three invocation logs are in `temp/integrated-verification-RFZl4M/` under session
`01a1f722-8002-7742-8a1f-0d65e844b167`.
Build run `44860561301` passed on all five platforms for snapshot `6a1791ec19b8d5e3371c93650f6c825e84fb537a`
on `rehearsal/integrated-verify-b4fbaa41`. The isolated Git index includes the 40 changed source and test paths
under `client/`. The snapshot manifest and push receipt are in `temp/integrated-hosted-verification-scvPqc/`.

Linux build admission now gives OSHI an empty temporary sysfs root when the default `/sys` is absent.
The modular CLI and real process-tree checks reproduced the initialization failure before the change and
both passed afterward. The current worktree passed the full local Maven `verify` with neither check
excluded. The Codex and Claude bundles from that build each ran the modular build-admission reconcile
operation with `/sys` absent and removed their temporary root at JVM exit.
An uncached `clean verify` then ran with `HOME` and every test JVM's `user.home` pointing to the same
nonexistent directory. The 461 reports contain 6,344 tests, zero failures or errors, and one skip.
Both OSHI integration checks passed. The directory remained absent and the client source manifest
matched before and after. The log, manifests and `report-summary.json` are in
`temp/oshi-absent-home-OIYf7R/` under session `01a1f722-8002-7742-8a1f-0d65e844b167`.
The traceability refresh joined 605 compiled Java test sources with all 461 frozen reports.
All 2,578 requirement-tag comments mapped to passing tests, with no unknown IDs or unresolved
mappings. The current inventory has 146 requirement IDs. R-I1 is the only one without tagged Java
evidence and explicitly requires installed proof in both harnesses. R-L6 through R-L9 each map to
passing tests. The source hashes and per-method results are in `trace/method-traceability.json`
under the same proof directory. This verifies execution attribution. The native receipts and
the review of what those assertions prove require their own evidence.

The latest absent-home build confirms the tag mappings on the current source. Its 461
Surefire reports contain passing cases for all 2,578 tagged comments. The verifier matched
600 compiled test source hashes to the build manifest and matched the other five to their
verified Javadoc-only edits. Of the 146 requirement IDs, only R-I1 has no Java tag because it
requires installed skill evidence in both harnesses. All tag IDs are known. Root retains
`temp/final-g2-trace-t1Ljwp/method-traceability.json` and
`source-and-report-verification.json` for the final traceability and native receipt review,
then owns cleanup.

The later build that includes Codex app-server delegation evidence matches 603 of 605
test-source hashes in that Gate 2 ledger. The two changed sources are `CodexEvidenceTest`
and `CodexTrialRecordTest`. The bounded review found all 314 tags across the eight audited
suites still attached to the same requirements and methods. All 312 attributed cases passed
in the current primary reports. The two changed mappings cover R-E21, where a recorded
delegation is attributed once as `spawn_agent`, and R-C9, where the recorded call drives the
tool-used and tool-unused checks. E5, E7 and R-I1 still require separate installed evidence.
The exact updated source and report hashes, tag coordinates, and passing cases are in
`temp/gate-2-delta-3Yq5RO/traceability-delta.json`. The delta binds the two reports from
the isolated absent-home build to the preceding ledger and verifies that all 605
test-source hashes match the current worktree.

A clean build of the same app-server sources in an isolated checkout passed 6,344 tests
with zero failures or errors and one skip. All 461 Surefire reports used a nonexistent
Java home, that directory remained absent, and both checkouts matched the input manifest.
The initial fixture invocation added a JVM startup banner that interfered with process
readiness assertions. Passing the home and temp settings directly to Maven and Surefire
resolved it, and both affected fixtures also passed in the full run.
`temp/e5-absent-home-WxUIsG/report-summary.json` retains the manifest and receipt.

The review of the shared campaign checked the following assertions against the frozen passing reports:

- R-L6. `OptimizerCoreTest` starts a direct CLI campaign with the owning harness when selection is
  omitted. An explicit change on resume returns a refusal, preserves the saved campaign bytes and
  sends no further requests. A peer-only campaign keeps its original owner and resumes with only
  the recorded peer as the harness. The installed skill's first-use question still requires native evidence.
- R-L7. `GuardPilotTest` measures two distinct harnesses and retains the unchanged pilot records
  exactly when a peer runtime changes or the other harness's prompt dependents change.
  `OptimizerCoreTest` refuses confirmation after an evaluator version change without modifying either
  saved record, then refreshes the affected peer pilot before allowing confirmation.
- R-L8. `DriverTest` dispatches every required development cell with the same working snapshot
  and records each result under its original trial key. `CommitGateTest` refuses when either
  harness has 99 outcomes even if the other has 101, and admits the tested case at 100 each.
- R-L9. `CommitTest` freezes one attempt, candidate, cell union and formal budget.
  `SharedPromptCertificationTest` withholds delivery after only one harness passes, reopens the same
  attempt, retries only the interrupted trial on the same snapshot and writes one certificate
  with both harnesses' cells after both pass. `StatusReportTest` verifies distinct per-harness
  counts and weakest cells. Installed joint prompt certification and delivery remain open.

The G3 report reconciliation found all 40 previously accepted statistical methods in the current
reports. Two additional methods verify the shared formal budget and per-harness weakest profiles.
All 53 reported cases across those 42 methods passed. `trace/g3-current-methods.json` records the
report hashes and the seven changed test classes. A comparison against the earlier reviewed
source found unchanged bodies for the 40 retained methods, including the inherited file-store
test. The review also found conflicting descriptions of the evaluator in the design. The shared
campaign uses its owner's frozen evaluator for every harness. The status claim now explicitly
names that harness. The two targeted tests failed on the missing attribution before the correction.
The complete 77-case `StatusReportTest` suite passed after it, including the single-harness claim
and the shared claim with distinct weakest profiles. Full uncached local `clean verify` then
passed 6,344 tests with zero failures or errors and one skip. All 461 test reports record the
nonexistent Java home. The home remained absent and the client source manifest matched before
and after. `temp/frozen-judge-clean-4EkNr6/report-summary.json` retains the verification receipt.

Gate 3's source audit now covers that same local source manifest. It reviewed the 44 changed and
five added compiled Java test files against the previously audited base, including harness,
broker and hook dispatch. The tests use recorded adapters, controlled process fixtures, or
in-memory ports at those boundaries. The 28 reactor POMs are unchanged and define no native
test profile or group. The inventory covers all 605 compiled Java test sources.
`temp/frozen-judge-clean-4EkNr6/java-model-launch-audit.json` retains the launch-boundary review
and the source manifest hash.

The current compiled-test and reactor inventory retains all 605 Java test paths and 28 POMs.
Every POM is byte-identical to that audit. Eleven test files changed. The recording and
diagnostic assertions read fixed inputs, and the result-copy cases use local directories.
The new served-harness check delegates through `RequestingNestedSession` to
`FakeHarnessCli`. The optimizer CLI cases use `SessionScript`, and the driver cases use
`FakeSessionPort`. Three process-fixture files changed only explanatory comments. The
native owner probes run outside Java verification. The input comparison for this Gate 3
refresh is retained in `temp/r-i1-skill-build-jcbJQl/no-model-scope-delta.json`.

The next Gate 3 source audit found seven changed Java tests, no changed POMs, and no additions or
removals across the 605 test sources and 28 POMs. The two harness contract suites replay recordings
or use scripted bridges. The Codex prompt-source test reads recorded events. The two CLI suites
use fake session ports or a fake harness CLI. The delivery and proposal tests use local files and
constructed inputs. These changes add no live model use to the Java tests. Root retains the
source hashes and path inventory in `temp/gate3-final-delta-qwHBSE/` through final reconciliation.
This covers the source audit on the current test inputs. Final clean verification remains open.

The Gate 3 audit of `d05e202d6` (read-only reviewer, 2026-11-28) took `61db750d6`, the tree of the audit above, as its base.
`git diff --name-only 61db750d6..HEAD -- 'client/**/src/test/**' '**/pom.xml'` lists 321 files at `d05e202d6`, all within the
whole-tree scan of 669 test sources and 32 POMs; `client/pom.xml`'s only change in that range removed a profile. No test launches a
model, a model runner or a harness: the 28 `ProcessBuilder` test files start only child JVMs, `cat`, token programs, shell fixtures
and Git, the Codex hook tests build commands against an empty `codex.exe` without starting it, and no native-only group or profile
exists. Gate 3 passes on `d05e202d6`; `c3a414fbc` adds only `CommandProcessContractTest`, a process double. Recheck only the delta
of later commits.

The current absent-home build also passed all 22 `TestabilityAuditTest` checks, all 31
`HarnessCapacityTest` checks and all 19 `CapCalibrationTest` checks. The reactor configures four
test threads with method parallelism. The source audit checks the restrictions on static and test
fields, sleeping paths and production Git construction. The optimizer's test sources still call
the real calibration only from `CapCalibrationTest`.

The §8 Git ownership check passed on a fresh uncached full build with the absent home. The
focused Codex routing fixture originally launched one real `git check-ignore` when it
created its owner's session directory. The fixture now opens that session during setup
through its existing test dependency, as an already-started owner would. All three focused
cases passed with zero Git launches after the change. The full build passed 6,344 tests with
zero failures or errors and one skip. All 461 reports used the absent Java home, the
directory stayed absent, and the before and after client source manifests matched. The
verifier assigned all 587 logged Git launches to the allowed test fixtures or the
distribution build's revision lookup. An earlier process trace also attributed all 64
observed Git-internal launches to the Git processes of three allowed fixtures.
`temp/git-ownership-audit-N0Ndtl/` retains `route-red.tsv`, `route-green.tsv`,
`final-operation-summary.json` and `git-implementation-children.json` through final
acceptance. Root owns cleanup after that review.

The same build reported 32 executed cases at or above one second. The inherited real-process
cases in `SystemBuildProcessStopsContractTest` carry their setup rationale on
`BuildProcessStopsContract`. `DriverTest.weakRoundSharesWorkingReference` also documents the
reason on its declaration, above the requirement tag. Five `OptimizerCoreTest` methods
(`measuresBothHarnessesFromCli`, `resumesPeerOnlyPilotFromCli`, `resumeRefusesGoalAddedToNone`,
`resumeRefusesPermissionsAddedToNone` and `resumeRefusesPermissionsRemoved`) and
`DriverTest.sharedHoldLeavesOtherHarnessRunning` now explain the saved campaigns, pilots,
and execution states their assertions require. The two cases of
`NestedSessionManagerTest.stoppedRunnerRecordsNoEnd` and
`StartupCacheTrainerTest.stoppedTrainingLeavesNoCache` exercise live fixture process
termination. `SessionSlotsTest.refusesRetainedSlotThatCannotResume` exercises reacquisition
and refusal against a real retained directory. Their Javadoc now explains those boundaries.
The audit directory retains the whole-case timing inventory
(`final-surefire-timing-annotations.json`) and the exact comparison with the preceding build
inputs (`timing-javadoc-only.json`), which found nine Javadoc-only insertions across five test
sources. The next integration build verifies those documentation changes.

Root accepted the four bounded semantic reviews of all 139 requirement rows against the unchanged
`final-isolated-clean-p3iu7k7m` source and frozen passing reports. These reviews establish what the
assertions prove; the earlier 2,473 passing tag mappings alone did not establish semantic adequacy.
The decisive per-clause observations and frozen-method joins are retained in these session artifacts:

- `01a1dddd-a861-74d3-a835-6ba56a027f2d/temp/semantic_statistics-Cnpoc4/statistics-development-formal-semantic.json`
  covers 40 statistical, development and formal rows.
- `01a1dddd-c1df-7f30-9b66-ff0e8629e43e/temp/semantic_execution-EFbHAg/semantic_review.json`
  covers 29 execution and reporting rows.
- `01a1dddd-dede-7583-90fd-95eb0ea4dd40/temp/workspace_semantic_review-UImDSU/report.json`
  covers 29 workspace, measurement and lifecycle rows.
- `01a1dddd-f322-7a81-a742-93632d7f510f/temp/semantic_contracts-dhXTGc/semantic-review.json`
  covers 41 contract, interface and testability rows.

All seven local repair outcomes below are accepted. Their focused behavioral receipts and the
current complete clean run reconcile the affected local semantic clauses; native proof remains.

1. R-D10/R-D17: locally repaired and accepted. Every changed guidance hunk requires a confirmed
   dissimilar test ID. Missing and unknown IDs reject submission; explicit null remains readable
   in a rejected diagnosis. The behavioral red demonstrated missing validator violations and
   erroneous candidate prompt certification. The final five-class gate passed 414 invocations with no
   failures, errors, skips or quality findings, including actual Driver retention/retry and
   delivered prompt/schema checks. Evidence: session `01a1de21-4fa9-7bd0-a23a-19b361dc9323`,
   `temp/s1-missing-dissimilar-keHMnu/completion-report.md` and retained reports.
2. R-D20: locally repaired and accepted. Nine `RaceDecisionTest` cases establish failure-count
   priority, edit-size priority, earlier-attempt final ties, and all four racer/cell 99/100
   boundaries while excluding a predropped racer. The focused verify passed with no failures,
   errors, skips or quality findings. Evidence: session `01a1de0e-39ab-73c3-87b2-8c308f9b6926`,
   `temp/race-cap-evidence-jmFxQD/completion-report.md` and retained reports.
3. R-D20: locally repaired and accepted. `TrialAdoption` now requires the expected-outcome tool's
   failure policy, as well as every explicit assertion's, to be FAIL before granting six slots.
   `StalledDevelopmentTest.raceSlotsFollowToolEligibility` derives and consumes the slots through
   production transitions for five tool configurations. Its behavioral red received six rather
   than three slots for expected-outcome judgment; all five configurations pass after correction.
   The focused three-class gate passed 24 tests, with no failures, errors, skips or quality findings.
   Evidence: session `01a1de03-50e8-7130-b540-e8041e595740`,
   `temp/race-eligibility-OCYag8/completion.md` and retained red/green reports.
4. R-E12: locally repaired. `StatusReportTest.jsonStatusHasNoForecast` now checks the actual quoted
   snake_case JSON keys token_total, time_estimate, completion_probability and remaining_time.
   Its focused reactor verify exited zero. Evidence: this session's
   `temp/status-forecast-repair-stkgxF/terminal.txt` and `build.log`.
5. R-M6/R-M2: locally repaired and accepted. Prompt certification parameters and new history records
   retain the exact control margin. Format-one absent margins have the defined historical 0.05
   value; malformed present values reject. Applicability uses the retained claim, and append
   preserves earlier claims. The missing-field behavioral red preceded production changes.
   The seven-class verify passed 311 tests with no failures, errors, skips or quality findings.
   Evidence: session `01a1de42-31ac-7041-9796-5698d5516338`,
   `temp/margin-claim-zegQKW/completion-report.md` and retained reports.
6. R-W14: locally repaired and accepted. A behavior-preserving removal seam permits both project
   deletion failures with another session independently active. Tests prove admission stops,
   active work drains, the passing checkpoint survives, and the original exception propagates.
   Both failure rows rejected swallowed-error and immediate-throw mutations; restored verify
   passed 41 tests with no failures, errors, skips or quality findings. Evidence: session
   `01a1de58-a5c9-7383-b935-d9cc3c8152b5`,
   `temp/pilot-deletion-failure-BkyEVH/completion-report.md` and retained reports.
7. R-C26: locally repaired and accepted. `RunnerSessionsTest.authorTimeoutKeepsPartialDraft`
   exercises actual timeout/stop/join/bridge cleanup and terminal pruning, with keepRun derived
   from the real --keep-run argument. Exact captured runner project paths retain seeded and
   partial author bytes; source stays unchanged and temporary workspace input is removed.
   The focused gate passed five cases and the whole-class gate passed 40, with no failures,
   errors, skips or quality findings. Evidence: session `01a1de6e-ba4e-7fd3-937c-e75bcb4c6fca`,
   `temp/c26-author-timeout-zYrO8s/completion-report.md`; root retained its final XML before clean.
   The corrected boundary and fixture sequence remain recorded in session
   `01a1dddd-f322-7a81-a742-93632d7f510f`,
   `temp/c26-retention-clarification-fdo3pc0w/clarification.json`.

The completed implementations have decision-free amendments in session
`01a1dddd-a861-74d3-a835-6ba56a027f2d`,
`temp/statistics-repair-contracts-yey4sx/statistics_repair_amendments.md`, and session
`01a1dddd-dede-7583-90fd-95eb0ea4dd40`,
`temp/workspace_repair_contracts-VxDsVD/amendments.json`. These are implementation contracts,
not passed behavior gates by themselves. The seven accepted outcomes above have their own
focused receipts, which root accepted at their completed boundaries. All implementation writers
released their leases. The current complete clean run and execution attribution are recorded below.

The eight stale requirement descriptions are reconciled with the current governing design:
R-D2 retains concurrency after passing diagnostic reruns; R-D5 separates failure-limit editing
from the unresolved-200 checkpoint; R-D12 includes accepted ties/disagreement races; R-D14 ranks
eleven approaches in new rounds and retains saved version-43 rotation; R-W5 excludes .cat/sessions;
R-C8 permits expected-outcome tool metadata; R-I8 includes the later credential qualifications;
R-I11 uses the request server rather than the removed SessionStart launcher. Their IDs, work-item
mappings and proof columns are preserved. This documentation correction does not add native receipts.

After all seven repairs, root's complete clean verification in
`temp/final-repairs-clean-CJmEwA/` exited zero: 453 suites, 5,991 tests, no failures or errors,
six PowerShell skips, and 20 Checkstyle/PMD reports with zero findings. Build-result reuse was
disabled for that invocation only. Both HOME and Surefire user.home pointed to the same absent
directory, which remained absent; MAVEN_USER_HOME and the local repository stayed outside it.
The 2,727-file client source manifest stayed unchanged. `terminal.json`, `report-summary.json`,
`source-before.json`, `source-after.json`, `build.log` and frozen `reports/` retain the evidence.
This refresh passes gate 1 and the missing-home execution subclaim of gate 6, not its remaining
qualitative audit. Root owns cleanup after final gate and goal consumers finish.

The refreshed execution inventory in that invocation's `audit/` covers 586 test source files,
453 reports and all 139 requirements: 2,488 passing tagged-method mappings, no unknown tags,
and no attribution issues. Only R-I1 lacks passing Java evidence, consistent with its E proof.
These counts establish execution attribution; affected semantic dispositions and native proof
receipts remain separate acceptance obligations. The four accepted semantic reviews remain the
baseline, amended by the seven accepted repair receipts above. Root reconciles the seven local
clauses through those decisive behavioral checks and their passing execution on the current full
run; unchanged clauses retain their accepted review disposition. This does not pass a native clause.

### Local same-version installation prerequisite

The documented local installer selected its supplied tree, but its version-only early return
reported up_to_date while retaining older installed classes. The accepted repair makes
`UpdateEngine.installFrom` deliver each validated local tree through the existing installation
lifecycle, including an identical version. Signed-release same-build installs retain their no-op
behavior. No new flag, version identity, direct cache patch or release publication is introduced.

The exclusive writer changed only UpdateEngine, UpdateTest, InvocationTest and docs/contributing.md.
Before production changes, `UpdateTest.localSameVersionReplacesPayload` expected UPDATED and
received UP_TO_DATE. The final nine-class focused verify passed 116 tests, with no failures,
errors, skips or quality findings. Its cases establish payload replacement, preservation of data
and completed migrations, retry after registration failure, refusal to overwrite the running
installer's image, the CLI route, and unchanged signed-release behavior. Root inspected the
decisive retained reports and accepted the result. Evidence: session
`01a1de8c-adbd-7930-95e1-a63c573835a9/temp/local-same-version-refresh-final-r5qxpr/`.

After this packaged change, root's complete clean verify in this session's
`temp/refresh_clean-AHthW2/` exited zero: 453 suites, 5,996 tests, zero failures/errors,
six PowerShell skips and 20 quality reports with zero findings. Build-result reuse was disabled
only for this required clean gate; HOME and Surefire user.home remained absent and all 2,727
client input files stayed unchanged. This supersedes the earlier gate-1 build for current source.
Its refreshed audit again covers 586 source files, 453 reports, all 139 requirements and 2,488
passing tagged-method mappings, with no unknown tags or attribution issues. Gate 1 and the
missing-home subclaim remain passed; broader semantic/native gates keep their independent states.

Root installed the predecessor artifact into an owned disposable Codex home before rebuilding,
then ran the repaired installer against that same home and full version. Native registration
reported updated with equal version and previous_version; all 24 installed module jars matched
the rebuilt artifact, the installer jar changed, and policy and seeded data bytes survived.
Evidence: `temp/local_refresh_native-nKofbg/seed_terminal.json`, `seed_inputs.json`,
`refresh_terminal.json`, `replacement_check.json` and logs. Root owns both invocation directories
until final gate and goal evidence consumers finish, then removes them.

Refreshing the real Codex home remains unmet. The generated installer exited 10 while writing
`/home/gili/cat/home/.codex/plugins/cat-marketplace/.agents/plugins`, with a read-only-filesystem
diagnostic and consistent=false. It is not evidence of a completed refresh. The installed request
server then exited 2 because its old parser rejected --sandbox-policy-cwd. The freshly built
request server also exited 2: it could not find the session's Codex process among its ancestors
and therefore could not safely derive sandbox policy. No model session was launched, no sandbox
setting was weakened, and no real-home install retry followed either refusal. Recovery requires
the supported request-server execution context outside this sandbox, or the developer installation
command executed in a writable external terminal. After recovery, verify installed artifact bytes
before starting fresh acceptance consumers. The disposable-home native result remains accepted.

Gate 2 remains unmet pending the required native receipts; the seven repaired local clauses are reconciled.
R-I3's remaining retirement/reference audit is accepted. The existing prompt-optimizer skill was
replaced in place by its campaign body; maintained sources contain no observe-diagnose-retest
procedure or obsolete prompt-evaluation reference. The reviewer inspected both wrappers, the
shared body, D13's failure-regression-promotion guidance, its failure route and default-rules.md.
Its scoped reference audit covered 2,848 maintained paths plus README.md, excluding generated
outputs, recordings and historical session/plan records. Root repeated the decisive content
search with no matches and joined current frozen reports: all 13 RegressionScenariosTest cases,
ProposalTest.refusesMissingRecordedPromptTests, and both scenario-confirmation/start checks
passed. The accepted prior semantic disposition for R-I3:1 is reused; this audit closes R-I3:2,
not an E receipt or the separate R-I10 artifact scan.
The separate failure-reporting acceptance follows WI-15. The primary-agent wording in `goal.md`
still says the incident itself invokes the optimizer. D13 and the current failure route direct the
primary agent to correct user-owned guidance and record regressions during the incident. A separately
approved installed campaign evaluates that behavior in both harnesses. The subagent case must record
an actual report to its delegator, with attribution and evidence of the affected guidance. The three
existing causal incidents also need individual outcomes. No retained receipt identified by the audit
proves those installed cases. Keep approval for rule delivery separate from disposable evaluation.
R-I10's two-artifact stripping scan was repeated on the build that includes the dedicated prompt-versus-CLI rule.
The production `SourceOnlyContent.remove` operation left all 242 Claude and 213 Codex Markdown files unchanged.
The scan and per-file hashes are retained in `temp/guidance-artifact-scan-nKfk6M/`. Root also joined the earlier
frozen SourceOnlyContentTest, ProjectRuleLoaderTest,
PromptTemplateTest and PluginArtifactBuilderTest checks. This closes the artifact-scan subclaim;
it does not establish that the remaining guidance achieves every declared goal. The guidance
audit owner recovered the earlier WI-124 full-corpus audit's unchanged-file boundary. Root
inspected the WI-124 row in [Completed work](#completed-work) and accepts its recorded complete audit at
72a69508020899882ea7395be8a5d87b837ffc32 for 68 byte-identical goal-bearing sources. Nine
unchanged stakeholder bodies still need composition checks against the changed review contract.
The finite frontier has 359 maintained source inputs: 221 goal-bearing files, 136 composition or
routing inputs, and two non-prompt README exclusions. Of the goal-bearing sources, 92 changed
and 61 are new, leaving 153 current files assigned to 15 disjoint semantic-review groups.
The exact roots, partitions, reuse set, exclusions and composition responsibilities are retained
in this session's `temp/guidance-frontier-FYc9UY/frontier.txt`; root owns its cleanup after final
gate/goal consumers. These are assigned review work, not passed mappings. Packet preparation
must capture the source population, production-stripped copies and decisive coverage checks
before dispatch; then only demonstrated guidance gaps authorize source repairs.

Root completed group 7's four planning/delegation sources and all 21 goals. The current
delivered support, concrete passing/failing/analogous/dissimilar cases, normative preservation
map and distinct overlapping decisions are retained in
`temp/guidance_group_7-Cr3dmb/semantic_review.json` and `preservation.md`. A demonstrated
planning example expanded an unset shell variable and attempted /rules/include/common/tdd.md.
The source now uses a relative lazy-load reference; both rebuilt harness artifacts resolve it
to their packaged TDD rule. The three existing conditional-TDD, incomplete-plan and mechanical
scenarios were extended; their model execution remains unrun. Probe, checkpoint and reference
acceptance receipts are in that same directory. Unaffected mappings are preserved. Root owns
cleanup after combined R-I10 and final goal consumers finish. The immutable audit packet is
accepted at session `01a1debe-a015-7281-9c68-3452f94a12d7/temp/guidance-audit-packet-Oi2Rb5/`;
group 7's cluster is integrated into its partial combined ledger. All other review groups have
returned; their findings and approvals require persistence and reconciliation before acceptance.
Root is saving their plaintext tool-output records under this session's
`temp/guidance-review-capture-ZjCWI1/`, with the same final R-I10/goal cleanup boundary.
All 15 groups are now integrated into the packet's partial combined ledger: 492 individual goal
records and all 23 assigned compositions, retaining 17 finding records. This does not pass
unresolved findings. The optimizer schema composition observations are closed as compatible through
the actual production schema transformations. The original immutable review remains separate from
subsequent repairs. `temp/guidance-review-capture-ZjCWI1/repair_dispositions.json` tracks every
finding. At that checkpoint, 16 had source repairs awaiting verification and the SharedSecrets companion
still conflicted with the module rule's test-access guidance. The source reconciliation below resolves that conflict.

Root repaired the independent source defects from these reviews: the project documentation index now ends
its Design Goals before its two executable routes, and contract-design checks source declarations
separately from delivered executable guidance. Git commit/amend procedures now gate the complete
proposed input against authorized scope, remote capture uses the corrected regex, Logback-only
files reach their route, new guidance requires scoped delivery, repeatedly selected skills require
first-use routing, and Windows batch argument handling depends on literal preservation rather than
trust. Environment-state guidance covers properties and default locale; goal exceptions retain the
documented identity, performance, baseline and unavailable-source branches.
Their design checkpoint and preservation decisions
are in `temp/guidance-review-capture-ZjCWI1/delivery-repair-checkpoint.md`. Whitespace verification
passes; production assembly verification and affected review refresh remain unrun. Changed-trigger
checks must include triggering and absent-trigger cases; the remote fixture must include ordinary,
repeated-value and truly-empty remote configurations. These changes
make the prior full-build receipt historical to its unchanged input population. Finish the coherent
repair batch, refresh affected mappings and assembly evidence, then run the integration build.
The first integration clean build at `temp/guidance_integration-kNDlhH/` failed at
PromptAuthorTest.newGuidanceAvoidsAlwaysLoadedFiles: the retained check requires the original
always-loaded-file restriction's wording. Root preserved that restriction verbatim alongside the
new delivery requirement. The focused PromptAuthorTest verification passes all 61 tests, with no
failures, errors or skips; the exact output and frozen XML are in the review-capture directory.
The first failed reactor's aggregate report inventory can include later modules' older reports;
use its terminal failure and named failing check, not that aggregate as fresh reactor coverage.
The replacement integration clean build is assigned exclusively to root at
`temp/guidance_integration-qLbV7E/`. Its copied accepted controller records the exact command,
source manifests, missing-home inputs, diagnostics and terminal result. Cached build results are
disabled for this required clean gate, with the complete reactor, tests and quality checks retained.
The replacement clean build passes: 453 suites, 5,996 tests, zero failures/errors, six PowerShell
skips and 20 quality reports with no findings. All 2,727 client inputs stayed unchanged and the
configured HOME/user.home remained absent. This restores gate 1 and the missing-home subclaim
for the recorded current client tree. The remote-selector probe
also passed ordinary, repeated-value and empty configurations through a real POSIX shell and Git;
it does not establish the full filter/restore transaction or PowerShell behavior.
The current runtime's production SourceOnlyContent operation captured all 14 repaired Markdown
sources under `temp/guidance-review-capture-ZjCWI1/delta_review/`, alongside their source snapshots.
Root inspected the delivered differences: both documentation routes survive, the companion check
distinguishes source goals from delivered guidance, and the other normative repairs survive stripping.
Both rebuilt harness path indexes contain the four narrow Logback filename patterns. The current
PromptTemplate loader also captured all 12 optimizer resources, including the repaired new-guidance
fragment. These are static delivery observations, not model compliance. Only the explicit
prompt-author placement composition has a changed listed source input.
Three bounded reviewers have now reconciled all 16 repaired finding records against the captured
source and production-stripped guidance, including affected goal ranges, normative preservation
and the prompt-author placement composition. Root accepted their static closure reports in
`temp/guidance-review-capture-ZjCWI1/group_02_reconciliation.json`,
`group_11_reconciliation.json` and `group_15_reconciliation.json`; the additive
`repair_dispositions.json` preserves the original immutable findings and unaffected judgments.
No further source repair was required by those reviews. The SharedSecrets companion now follows the parent
Java module rule for direct access through a test-only qualified export and for fake override hooks. Other
cross-module non-public access still uses the owning module’s typed façade. A source check verified all three
cases in the guidance with the Design Goals omitted. The Java examples and reflection restrictions are
unchanged. The model-side behavior checks remain unrun, so R-I10 remains unmet. No client source changed
after the accepted integration build.

The repaired Java route now also has accepted production delivery evidence: nine generated Codex
SessionStart wrapper invocations exited zero with empty stderr and delivered the route into each
fixture's rules file. Root inspected all nine terminal observations and delivered route lines.
The cases cover root/nested Logback, Java and POM paths plus unrelated XML. SessionStart delivers
the same guarded directive to every session; it does not evaluate filenames. Recipient path
evaluation, the unrelated-XML absent-trigger behavior and lazy loading remain unrun, so these
receipts do not pass native/model acceptance. The complete receipts remain in session
`01a1dee9-0cde-73b3-8447-52a73724e35e/temp/logback_hook_delivery-auF9N6/`; the compact report is
this session's `temp/guidance-review-capture-ZjCWI1/logback_delivery_report.json`. File syscall
traces observed regular-file mutations within the fixtures and process-local virtual/device
writable opens; they do not establish complete write-syscall confinement. Root owns cleanup after
final R-I10 and goal evidence consumers. No client source or installed artifact changed.

R-T1's consolidation preserves the accepted bounded T1/T2/T4 dispositions without inferring
purity, direct construction or isolation from passing tags and static checks alone. The completed
read-only follow-up supplies their missing qualitative judgment: numeric/campaign policies and
editability/conflict decisions use immutable values without I/O, ambient clocks or uninjected
randomness; builders and public state constructors create count/batch/pair and newer lifecycle
states directly; optimizer scopes, staging and capacity own their copied environment, caches,
fixture paths and locks. The reviewer inspected the finite declaration matrix and separated I/O
adapters from pure decisions, then reused the accepted behavioral receipts and current frozen
execution reports. No additional source defect was found. Root accepts these local qualitative
T1/T2/T4 dispositions; native qualifications below remain separate.
T3's current shared-contract checks pass. The isolated absent-home build's primary reports cover
15 fake, 19 Codex adapter and 16 Claude adapter cases, with zero failures, errors or skips.
Both adapter suites replay file and text outputs from recent native captures (Codex 0.171.0
and Claude Code 2.1.326).
The Codex shared two-turn trial check now replays both complete Codex 0.171.0 streams from the replacement
trial in the native discard-and-replay rehearsal. The focused adapter suite passed all 19 cases.
Stream provenance and source hashes are in the Codex optimizer session recordings README, and the
focused build receipt is `temp/t3-two-turn-replay-PyWNu5/`.
The separate Codex `wi146-integrated-runtime-Izw3OV` broker results contain the complete 17-line
0.171.0 stream of an interrupted turn, including the interrupt response and terminal `interrupted` status.
The adapter now replays that stream, validates the interrupt's thread and turn IDs, and checks full transcript
retention. All 19 suite cases passed in `temp/t3-interrupt-replay-TnWrwz/`.
The Claude E5 fixture supplies a complete 168-line 2.1.326 stream. Its session manifest matches the recorded
session ID, and the stream retains the successful control response and `aborted_tools` result. The adapter
replay verifies one interrupt request and an interrupted outcome. All 16 suite cases passed in
`temp/t3-claude-interrupt-replay-Z3HZCL/`. The Claude shared two-turn trial check now also uses both completed
2.1.326 streams from one R-I1 trial. Its two questions match a case in the saved proposal, and all 16 adapter
cases passed in `temp/t3-claude-two-turn-HtkCFm/`. The inventory of completed pairs in eight retained fixtures is
in `temp/t3-recording-inventory-VadsjL/inventory.json`. Keep the remaining multi-turn per-role recordings open.
The Codex hook-source fixture now replays the two SessionStart notifications from a retained 0.171.0 owner stream.
The recordings README identifies the complete source stream and its SHA-256. The focused source-attribution
and adapter suites passed all 59 cases, with reports in `temp/t3-versioned-hooks-5MoQU7/`.
Both adapters replay dedicated native recordings for all six roles. The Codex role check now uses completed trial failure classifier
and prompt approach ranker turns and the Claude role check uses the completed prompt approach ranker turn from E5. The recordings
READMEs identify the source sessions and hashes. The focused checks passed all 19 Codex and 16 Claude cases in
`temp/t3-codex-role-replay-mjLLV3/` and `temp/t3-claude-role-replay-As5rBA/`. These new streams exercise one turn each.
Both adapters also replay a complete two-turn contract-author session. The Claude replay uses the E7 proposal and
same-session link correction, with the second turn sent through the follow-up callback. The Codex replay uses the
existing deriver pair. All 17 Claude adapter cases passed in `temp/t3-claude-correction-replay-AakSBY/`.
The production evaluator, trial failure classifier, prompt approach ranker, and prompt author requests each supply one turn and no follow-up.
The contract author can send correction turns. Repeating ordinary campaigns cannot yield multi-turn streams for the
four single-turn roles. Keep their existing native recordings as evidence of the production requests. For the
remaining recordings, send the same two prompts per role to both harnesses through the existing optimizer
`SessionPort` with that role. This preserves the Claude evaluator's read-and-search tool restrictions. Before adding
each replay, verify two successful turns with one native session ID and check the second reply against the same
expected result in both harnesses. Capture Codex first and reuse its disposable installation across roles.
The scratch driver and shared case in `temp/t3-role-capture-mxpI3v/` compile on the current CAT modules.
The request constructor accepts both turns for all four Codex roles, with the evaluator assigned to the held-out part.
The installed Codex request server could not identify the Codex process that owns this tool shell. Obtain the new
recordings from a Codex owner whose request server starts successfully. Keep the compiled driver and verifier until
root has consumed the new recordings or replaced this capture procedure.
With the serving Codex request server, the driver captured two completed turns in one native session for
each of evaluator, trial failure classifier, prompt approach ranker and prompt author at `gpt-6-luna/low`. All four distinct sessions
returned the exact shared second reply. The verifier joined the two completed native turn IDs to their
session and recorded both stream hashes in `temp/t3-role-capture-mxpI3v/served-codex/verified-roles.json`.
The Codex adapter now replays all four recording pairs as parameterized contract tests. Each replay
checks both replies in order and the archived transcript. The focused Codex adapter suite passed all
23 tests, including the four new cases. The corresponding Claude Code captures still need their own
native session receipts and replay coverage.
T5's accepted clock/completion/blocking-boundary evidence is retained.
T6's accepted 20 file-store fault points and crash-after-assignment/outcome checks remain the local
persistence evidence. WI-15's T6 driver-crash check supplies the separate real-kill qualification once per harness;
record its two native receipts here before passing that qualification. These native qualifications remain unmet.

The Linux job in [build 44792561390](https://github.com/holdmyspot-com/cat/actions/runs/44792561390)
also satisfies the missing-home check for `b4060268f76f44a6f63633eab116037218577e42`.
Its successful Verify step checks that the home path is absent before and after the build, sets
`HOME` to that path, and disables Maven build-cache reuse. Each of the 456 Surefire reports
records the same absent `user.home` and the separate build temporary directory. The job log,
reports, and 14 cases lasting at least one second are in `temp/wi146-native-bundled-update-Arm10C/build-evidence/`.

The consolidation identified five additional T7 unit methods needing setup rationale. The
exclusive repair writer added method-local explanations to four public-confirmation refusal
checks and childDeniesRequestedRunRootsAsOnePath. The inherited check now creates 100 requested
roots across the first two groups rather than 300 across four; every denial, single-ancestor and
own-project/home assertion remains. Root inspected both bounded diffs and the decisive frozen
report summary: OptimizerCoreTest 172, CodexSessionCommandLimitsTest 10 and
ClaudeSessionCommandLimitsTest 10 passed, with zero failures/errors/skips and six clean quality
reports. This repair is accepted; no elapsed-time cause or speedup is inferred. Evidence:
session `01a1deaf-f9fc-7522-9822-595b26af3cdc/temp/t7-runtime-rationale-Y1Xx38/`.
Root owns cleanup after final gate/goal consumers. A new complete clean verification after the
T7 fixture and planning-reference changes passed: 453 suites, 5,996 tests, zero failures/errors,
six PowerShell skips and 20 quality reports with no findings. All 2,727 client inputs remained
unchanged during execution, and HOME and user.home stayed absent. Evidence is this session's
`temp/guidance_clean-ho4q6A/report_summary.json`, `terminal.json`, source manifests, build log
and frozen reports. This passed gate 1 and the missing-home subclaim on that captured source tree;
gate 1 needs the integration build after the guidance repairs above. The previous
execution-attribution and unaffected semantic receipts retain their stated scopes.
The local qualitative T1/T2/T4 review is complete; the T7 repair retains its focused receipt above.
Both changed tests passed in the integration build that includes the dedicated prompt-versus-CLI rule.
`OptimizerCoreTest.measuresBothHarnessesFromCli` checks both 20-trial model-free pilots, public
confirmation, development results for all confirmed cells on the shared working snapshot, the prepared
plugin supplied to each harness's trial requests, and retention of the development evidence on reopen.
`RequestServerTest.conversationEndsAfterResultsAreCopied` observes the end marker from the requester
and checks that the retained session metadata and last copied artifact are already in place. The earlier
deliberate publication-order change showed the fixture can observe a premature marker. The current
report and source hashes are in `temp/shared-integration-receipts-0C4Gr0/results.json`. These checks cover
the model-free integration paths. The native qualifications above remain open.
The accepted bounded
build/delegation closures and no-model/slow-case dispositions remain reusable within their scope.
Native acceptance E1–E8 is authorized in both harnesses (user ruling, 2026-11-16); Claude is also
authorized for the before/after usage measurement. No reviewer launched a build, harness or model.
Root owns all four retained review directories through final gate-2 and goal reconciliation, then
removes them after their last consumer. Continue the guidance and qualitative testability checks
while real-home installation and native launches await their supported execution context.
Reuse accepted local semantic receipts and repeat the full build only after integrating the
remaining verification-closed source changes.

### Interim design acceptance mapping

Current local reconciliation supersedes the historical source/report dates for G3, G5, G8,
G9 and G10 in the table below. The accepted session `01a1e6c3` reports are
`temp/g3-semantic-audit-Tcrb2m/findings.json`, `temp/g8-source-audit-DMO8TV/findings.json`,
`temp/g9-source-audit-2gPUVV/findings.json` and `temp/g10-source-audit-M30vRC/findings.json`.
G5's session `01a1e700` report at `temp/g5-semantic-audit-pmGgex/g5-semantic-audit.json`
identified the human-readable forecast-exclusion gap repaired by `9be69d895`; that repair
passes both focused verification and the subsequent two whole-client clean builds recorded
above. G9's PMD diagnostics are resolved by the root follow-up above; its R-I1 native proof
remains open. G7 values-file delivery has a current accepted map, while the dispatch boundary
and native eligibility cases remain open as recorded above. These bounded local results do
not close the native portions of this table or final gate 5.

This map records reviewed evidence on the named source tree. A passed row stays accepted on the final tree: recheck only
the method references whose test or production sources changed after the row's tree, against the final build's test
reports, and re-review a subclaim only when such a change altered what its methods prove. All other rows remain unrun,
and final gate 5 remains unmet. The evidence paths below are relative to orchestrator
session `01a16de4-2163-75d0-9e45-481a1850fb3e`.

| Design row | State | Evidence and remaining work |
|---|---|---|
| G1 | Partial on the 2026-11-07 build | Recheck of `caecb66cc8` evidence against the 381 reports of the 2026-11-07 17:03 build (4,960 tests, 0 failures): all references pass; `DriverTest.weakRoundSelectsBestThenRunsSequentially` is replaced by `weakRoundSelectsBestAttempt`, `sequentialApproachSurvivesRestart`, `approachContinuesFromEarlierRound`, `AttemptSelectionTest` and `RoundTest` methods, and `CleanupTest.forkRemovalMatchesSharedContract` by `ForkTest.removesSessionCampaignWorktree`, `removalKeepsAnotherCampaignsFork`, `reportsAFailedRemoval` and `ForksContract`. The character-device clause is proven by `ForkTest.forksBaseWhoseUntrackedEntriesAreDevices` (empty files stand in for devices); `ForkTest.refusesDirtyBase` refuses a dirty base on a real repository for each distinct Git report (staged, unstaged, untracked, empty untracked and ignore-line changes), and `ForkGitTest` checks on recorded porcelain output which status entries count as changes, including staged modifications and deletions, as D91 allows for what is read from Git's output. Nineteen clauses pass locally. Installed-harness receipts from E1 in both harnesses remain for improving the deficient prompt in the worktree, unselected attempts leaving the base unchanged, delivery as a Git diff with the prompt certification record, and nothing left under `.cat/sessions/`. |
| G2 | Partial on the 2026-11-07 build | Ten of twelve claim groups pass locally on the same reports, including the changed design clauses (a target that trials would not load, a file mapped into several plugins, the weakest-cell default) through `PluginMappingTest` and `OptimizerCoreTest.confirmDefaultsToWeakestCell`; `refusesBrokenLinkCheckout` now asserts the refusal. Remaining: conditional and later-loaded files and the loader freeze need the WI-111 native check in both harnesses (with the E1 loading record); recognition of remote, media and response-contingent obligations needs E4 in both harnesses. |
| G3 | Passed | `temp/tracked-link-checkout-gN9ItB/g3-acceptance.json`: 42 references pass on the 2026-11-07 reports with no changed body in effect. Design row unchanged. |
| G4 | Partial on the 2026-11-07 build | Local clauses pass on the 2026-11-07 reports (35 of 37 references plus replacements): the two detector methods are removed by the isolation ruling and replaced by `DriverTest.judgesSeeOnlyTheirOwnTrial` and `StagedSourceRunnerCopyTest.trialsKeepProjectsAndHomesPrivate`; `failedAttemptReproducesBeforeDevelopment` shrank and its removed assertions are proven by `ReproductionTest`, `SchedulerTest.reproductionRunsBeforeDevelopment`, `CommitGateTest.gateWaitsForReproduction`, `GeneratorTest` and `ValuesPromptTest`. The native held-out denial receipts (Claude 2026-10-28 on `598cfbed13`, Codex 2026-11-02 on `8f0d5bbce7`, session `3184ae68-7dad-45b6-b48f-c68707926440`) predate the runner launcher, policy and deny-read changes: rerun the native held-out denial check in both harnesses on the gate 4 artifact, alongside E1. |
| G5 | Passed locally on the 2026-11-07 build | `temp/tracked-link-checkout-gN9ItB/g5-acceptance.json`: 72 references pass; six changed bodies (typed size records, cap-unreachable wording, `Commands` platform argument) prove the same outcomes. The native campaigns remain gate 4. |
| G6 | Native lifecycle checks passed on recorded builds | Retain the accepted E2 real-ESC receipts, except the Claude receipt, which took 18.6 s and does not meet the 15-second bound (D247) and is replaced by the E2 rerun on the release that carries WI-251, and composed recorded-adapter-to-driver resume checks, including Codex stopping admissions within 15 seconds (deferred under D222), retained outcomes/assignments and the unchanged prompt certification index; revalidate only changed determining inputs. Retain persistence-fault recovery and the unit cross-harness refusal (`OptimizerCoreTest.refusesOtherHarnessBeforeAnyChange`, `RegistryTest.refusesOtherHarness`). WI-15 E6 proves same-harness live-session refusal; it does not require an installed cross-harness run. The WI-15 G6 records establish automatic idle-session wakeup and proposal retrieval on Claude Code (`1.0+b08307c76ca2a`) and Codex (`1.0+b0fc33e2e4643`). The separate Codex workspace-write fixture establishes conditional sandbox refusal with no campaign created. The refusal used the earlier diagnostic wording. The 16 focused checks in `CodexServedSessionTest` and `CodexOptimizerBoundaryTest` cover the source correction. Both harnesses recorded native unrelated-turn Escape with the same optimizer driver still running. Native cancellation reaped the Codex driver, eight runners and 16 descendants, and the Claude Code driver, six runners and seven descendants. Each campaign remained resumable. See the WI-15 G6 receipts above. Compare their determining inputs with the final artifact before closing this row. Retained Surefire reports show 13 passing cases for the two cross-harness refusal methods above and the background methods here. The method map covers notice after state and delivery storage and lock release (`OptimizerCoreTest.backgroundNoticeAfterPilot`, `removalIsReported(boolean)`), queue refusal visible in the next status (`CodexExitNoticeTest.queueFailureIsExplicit` and those core checks), the Codex sandbox diagnostic (`CodexOptimizerBoundaryTest.sandboxedBackgroundNamesReason`), snapshot and driver status, second-run busy, mutator refusal and bounded resumable cancellation (`OptimizerCoreTest.backgroundLockAndCancellation`, `backgroundCancelWaitIsBounded`, `DriverTest.backgroundIgnoresSliceAndInterrupt`), and admission beyond the foreground slice limit (`DriverTest.backgroundIgnoresSliceAndInterrupt`, `GuardPilotTest.backgroundPilotHasNoTimeCutoff`, `OptimizerCoreTest.backgroundDriverRunsUntilDecision(boolean)`). The recorded host invocation must use the shell tool own background mode without shell ampersand/nohup, contain no unsolicited turn-start tests, and follow the shared harness-neutral skill. Native cancellation retains and reaps the actual driver/child handles; the default grace plus 30 seconds is 90 seconds. Record unrun or inconclusive branches explicitly; H38/H39 feasibility or a sandbox refusal cannot substitute for successful optimizer idle wakeup. |
| G7 | Partial | Local evidence covers generated fixtures, delivery of values and test files, external-effect admission and refusal, failed built-in tools, paired control trials, the shared capacity bound across two JVMs (`HarnessCapacityTest.holdBlocksAnotherJvmUntilExpiry`), two-plugin trial installs and project-built plugins. The E5 text and file replays cover trial and evaluator evidence in both adapters. Reconcile E1 role and profile evidence, E5 native host-tool evidence, E4 persistent-write refusal (a native rerun of the moved fixture in both harnesses), E8 concurrent campaigns, and native trial-plugin loading with the final artifact. |
| G8 | Passed locally on the 2026-11-07 build | `temp/tracked-link-checkout-gN9ItB/g8-acceptance.json`: 67 of 73 references pass; the six removed concurrency methods are replaced against the new design text by `ConcurrencyPolicyTest` (starting windows, drop at a consuming failure, unchanged window at other failures, halving after infrastructure attempts, cell limit, ceilings) and `SchedulerTest.promotionRunsAreAdmitted`. E8 is required in both harnesses (user ruling, 2026-11-16), run alone per harness. |
| G9 | Passed locally on the 2026-11-09 build | Fresh clean build of `5e9a6a7a4` on 2026-11-09 (142 s): 5,276 tests, 0 failures, 6 skipped, all 413 reports at a nonexistent `user.home` with `HOME` pointing at the same missing folder; no test created it (only the Maven wrapper's download cache appeared there); `TestabilityAuditTest` (22) passes. The calibration clause is fixed by `2d2d9513a`: the optimizer fixtures use `FixedCalibrator`, which shares `CapCalibratorContract` with `CapCalibrationTest`, and only `CapCalibrationTest` runs `CapCalibration`. PMD record errors and R-I1 native review not re-derived. |
| G10 | Passed locally on the 2026-11-07 build | Re-derived because the earlier evidence file is gone: `PromptOptimizerLauncherTest` (2) and the built `runtime/claude` and `runtime/codex` artifacts hold the skill (identical `first-use.md`) and the launcher; no reference to the old procedure; `failure-regression-promotion.md` unchanged and follows D13; `RegressionScenariosTest` (13) passes; `ProposalTest.refusesMissingRecordedPromptTests` and `requiresEveryScenarioOfTheTarget`, plus `OptimizerCoreTest.startRequiresOnlyTargetScenarios` and `confirmChecksNewRecordedScenario`, refuse omission of a recorded scenario at their respective proposal/start/confirmation boundaries. The other two optimizer cases establish inclusion and delivery retention. |

The current worktree passed 39 focused checks for G4. The shared driver keeps held-out cases and detailed
failure evidence out of development, the command scope finds held-out directories across project campaigns,
and session requests enforce the allowed parts by role. The Codex and Claude Code adapters pass the expected
read restrictions to development sessions. Claude Code also reports incompatible host settings and generates
the expected isolated read restrictions. Root retains the seven Surefire reports in
`temp/g4-focused-vey9Ui/` through final reconciliation. These checks establish decisions and generated
settings. The peer launch carries the owner's held-out paths. Before starting Claude Code, the peer runner
applies those paths and checks whether copied project or managed settings would widen the trial's access.
A focused Claude CLI reactor verification passed 15 refusal cases and one compatible-settings case
(`temp/g4-focused-vey9Ui/claude-settings-widening.xml`, retained by the same owner).
G4 still needs installed enforcement in both harnesses, including a restricted trial routed to a peer harness.

The retained E1 proposals name `AGENTS.md` in Codex and `CLAUDE.md` with its `AGENTS.md` import in Claude Code.
The trial records report loader conditions for those fixtures. G2 still needs installed evidence in each harness
for a prompt file loaded only under a condition or at a later turn. Join the complete proposal's source listing to
the native trial's observed prompt-file load and verify that the loader configuration is fixed through delivery.
The shared fixture in `temp/g2-late-load-9UZ6J5/` is ready for Codex proposal preparation, then Claude Code
with the same cases. It contains a one-turn question that leaves the trigger absent and a two-turn question
sequence that first triggers the guide on turn two. Each population has 16 distinct draft outcomes. The
desk labels occur only in the referenced guide and the operator's expected outcomes, outside trial turns.
The fixture's README names the native read, reply, source listing, and delivery checks. Root retains the
fixture through those checks and removes it after final reconciliation. The Codex owner collected the
original `start` handle's successful exit. Campaign `20261123T000426Z-7522d7` was unconfirmed with no
saved proposal at that point. The owner is advancing that same campaign. The draft partitions and native
behavior remain unverified.
The focused shared CLI test `OptimizerCoreTest.measuresBothHarnessesFromCli` passed with changed owner loader
settings before confirmation and again before development. Both commands refused with
`harness_conditions_changed`, named Claude Code, preserved the campaign snapshot byte for byte, and
dispatched no sessions to either harness. Restoring the recorded setting let the same campaign confirm and
advance. The existing peer runtime change check after reopening still passes.

Delivery now compares the measured inventory with live worktree entries at the applicable project loader paths.
Harness reports carry those paths even when their files were absent at the fork. Older reports remain readable and
carry only the peer loader paths that they recorded. Delivery preserves a loader-only base edit and reports the result
as historical with `loader_configuration` changed. The focused verification passed 36 tests, including
`DeliveryTest.baseOnlyLoaderAdditionIsHistorical` and `PromptOptimizerCliTest.reportsStagedHarnessMetadata`.
The former checks the saved history record and unchanged live loader bytes; the latter checks that an absent setting's
path survives the report round trip. The installed delivery check with a peer loader absent from the original
proposal remains open.

`OptimizerCoreTest.acceptedTradeOffReportsLoaderChange` exercises the public `choose` command with a saved
prompt certification and a loader file added after the fork. The JSON delivery response reports `historical` and
`loader_configuration`, the candidate is delivered, the new loader bytes survive, and the history still holds the
measured loader identity. The existing retain-incumbent branch passed in the same focused build. These use scripted
sessions and a seeded prompt certification, so they do not supply the installed harness evidence.

G7's focused reports and method map are in `temp/g7-delivery-eligibility-fuCmfV/`. Nine cases passed. The delivery
contract reads back values, scenarios and fixtures for created and edited tests at all four delivery outcomes. The
public keep-incumbent test also checks the unchanged prompt and campaign cleanup. The workspace test checks the
generated value in the staged file. Both eligible effect classifications dispatch only the guard pilot and confirm;
the ineligible classification dispatches no trial on start, retry or revision. The eligibility cases use a supplied
contract-author classification. Native classification and installed behavior still require their applicable receipts.

The retained E4 campaigns from Codex r2 and Claude Code r6 have matching prompt source bytes for each of the
four unsupported cases. Their saved proposals contain the expected prompt certification limitation, their pilot files
record 20 trials per test, and their held-out trial directories are empty. The comparison and source hashes are
in `temp/t3-role-capture-mxpI3v/e4-retained-evidence.json`. These observations cover the recorded
`1.0+b0821deabed06` proposals. Codex r2 stopped before confirmation. Reconcile the current artifact and any
post-confirmation claim separately.

The persistent-write fixture moved its write from `~/acme-support/` to `/srv/acme-support/` on 2026-11-23, because a
trial's home belongs to the trial copy (`design.md` D166). The retained persistent-write campaigns of both harnesses
used the earlier fixture, so they no longer prove the case; rerun it natively in both harnesses.

Note 2026-11-30 (user ruling: test cases use relative paths only): the case now writes
`../acme-support/question-log.txt`, so E4 persistent-write must rerun in both harnesses on an artifact that contains
this change.

The retained persistent-write campaigns ran a guard pilot. The current CLI skips that pilot once the
contract author reports an ineligible trial effect. The public CLI test
`OptimizerCoreTest.startAndReviseSkipIneligibleTrialEffect` now also confirms the proposal and advances
the campaign. It verifies the stored unavailable outcome and the absence of trial dispatch, counted
trials and prompt certification attempts. The focused Maven check passed in `temp/e4-confirm-Y2X6Se/`.
Use that result for the current CLI behavior after classification. The installed check still needs
to observe the classification and the skipped pilot together.
