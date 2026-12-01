# Prompt Optimizer Design

This is the product and technical design of CAT's prompt optimizer. It is written for the AI agents that implement and
maintain the feature; a user should still be able to audit every promise in it. `plan.md` is the implementation plan
that turns this design into code and acceptance evidence. [§1.2](#12-terms) defines the project terms that the goals and
later sections use.

## Design Goals

- **G1 — Improve and deliver for review:** Given a prompt system in a clean Git worktree, produce a stronger candidate.
	Merge it into that worktree as uncommitted changes only after it satisfies G3. For every other outcome, leave the
	worktree unchanged unless the user explicitly chooses one of two alternatives. They can keep a candidate proven better
	than the incumbent under the conditions of [§2.10](#210-keeping-a-proven-improvement), labelled
	`improved, not certified`, or accept an uncertified candidate, labelled `not certified`.
- **G2 — Let the user define compliance:** Derive a complete compliance contract proposal from the user's goal and the
	prompt system. The proposal covers requirements, prompt tests and their test cases, trial profiles, the judge rubric
	and the minimum pass rate. For shared optimization, show the requested harnesses, the files each loads and the
	test cells each can run. Each requirement states an outcome that the goal asks for, or, without a goal, an obligation
	of the target prompt file, and each prompt test proves requirements with the least
	work that can still fail them, without telling the agent that it is tested. Run no trial until the user confirms it.
	Use the weakest-cell certification scope unless the user, after seeing what each choice costs and claims, chooses every cell
	of each model family's latest version or a scope the user describes. The one exception is the guard pilot, which
	runs control trials of development test cases before confirmation so that the proposal can show how often each guard
	assertion passes without the prompt.
- **G3 — Certify a joint claim:** Report a candidate `certified` only when both claims hold for one frozen candidate
	across all requested harnesses under [§7.1](#71-shared-optimization-across-harnesses), with at most a 5%
	probability that any certification, deficiency or improvement claim in the campaign is false:
	- **(a)** for every prompt test, under each trial profile of the certification scope, the candidate's future pass
		rate on the test's held-out test cases under the frozen decision procedure exceeds the campaign's minimum pass
		rate, and on each of the test's assertions the candidate's pass rate is no more than 5 percentage points below that
		of the same agent with the target prompt removed;
	- **(b)** for every prompt test whose incumbent is proven to pass less often than the minimum pass rate, the
		candidate is proven better than the incumbent.
	A prompt test on which the candidate is proven worse than the incumbent blocks default delivery.
- **G4 — Keep evidence valid:** Development outcomes never count as certification evidence. Every prompt test varies,
	and its test cases are split by expected outcome, before any trial, into a development part and a held-out part. Formal outcomes come only
	from fresh draws of held-out test cases, assigned after the candidate is frozen, and no session that shapes a
	candidate ever sees a held-out test case. A retry cannot discard an outcome. The order in which parallel trials
	finish cannot change a decision.
- **G5 — Report what was measured:** Show the four outputs, the measurement identity, current or historical
	applicability and limitations. Report the deterministic minimum number of trials still required, and never present
	a forecast as a bound.
- **G6 — Preserve user control and progress:** An interruption or crash loses at most the trials in flight, which
	rerun under the same logical-trial identity. Resuming continues without repeating completed work and never resets
	the campaign's error budget.
- **G7 — Use existing infrastructure in both harnesses:** Start every nested session (trial, judge, prompt author,
	contract author) through the existing Claude or Codex runner. Trials may use the user's host tools and need
	no Docker. Total nested sessions per harness stay within one cap shared by all CAT processes.
- **G8 — Minimize work and wall time at a responsible volume:** Develop the same candidate in each requested harness's
	weakest applicable cells and bring forward cells that fail during certification. Test the riskiest cells first.
	In a certification attempt, do the cheapest work first: decide what
	CAT's built-in tools can decide before starting a judge, and run control trials only for cells that already
	certified. Keep parallelism low while failures are likely and raise it as passes accumulate. Stay within conservative session limits, slow down
	when the provider reports rate-limit pressure, and never use techniques that disguise automated use.
- **G9 — Keep tests concurrent and cheap:** Every unit test runs under TestNG's parallel-methods mode without shared
	locks, files or static state. A test reaches any campaign state without executing the expensive operations that
	would precede it in production. Each expensive operation is verified once.
- **G10 — Replace the existing skill:** `prompt-optimizer` invokes this feature in both harnesses. The old
	observe-diagnose-retest skill and every reference to it are retired.

[Acceptance evidence](#14-acceptance-evidence) maps each goal to the evidence that proves it.

## 1. Product outcome

The user names a prompt file or prompt system in a Git worktree. CAT:

1. refuses to start unless that worktree has no staged, unstaged or untracked changes;
2. records the prompt system and forks the worktree into an optimization worktree;
3. proposes a compliance contract, plus warnings about symbolic links and expected session volume, runs the guard pilot
	([§6.1](#61-derivation-and-confirmation)), and waits for the user to confirm or revise the contract, certifying the
	weakest cell only unless the user chooses another certification scope;
4. measures the incumbent and develops shared candidates across the requested harnesses, screening each in
	their weakest applicable cells and testing the riskiest cells first ([§7.1](#71-shared-optimization-across-harnesses));
5. commits a candidate to formal certification once it passes the commit gate;
6. certifies it under the joint claim or reports why it could not. If an uncertified attempt meets the
	keep-improvement conditions of [§2.10](#210-keeping-a-proven-improvement), CAT pauses and asks the user whether to
	keep the best proven candidate so far and stop optimizing, continue optimizing, or stop without delivering; and
7. merges the selected candidate into the user's worktree for Git review. That is either a certified candidate proven
	worse than the incumbent on no prompt test, or a candidate the user explicitly chose to keep. The delivery also
	writes each prompt test's test cases beside its scenario ([§4.7](#47-delivery)).

The user commits, reverts or asks for another revision. CAT never commits delivered changes on the user's behalf; the
only commit it makes is the prompt test configuration that the skill writes from the user's answers
([§4.4](#44-trial-staging)).

CAT reports each of these outcomes with its evidence and available next actions. A campaign closes with `certified`,
`improved, not certified` or `not certified`; every other outcome leaves it open:

| Outcome | Meaning |
|---|---|
| `certified` | G3 holds; delivery follows the decision table in [§2.8](#28-decision-table). |
| `improved, not certified` | The user kept a candidate proven better than the incumbent on at least one prompt test, proven worse on none, and checked for regression on every other prompt test ([§2.10](#210-keeping-a-proven-improvement)). |
| `not certified` | The user accepted an uncertified candidate ([§2.8](#28-decision-table)). |
| `not certified: below minimum` | A cell is proven below the minimum pass rate in the current certification attempt. |
| `not certified: below control` | On some assertion of a cell, the candidate is proven to pass more than 5 percentage points less often than the agent with the target prompt removed ([§2.3](#23-sequential-tests)). |
| `not certified: below incumbent` | On some assertion of a cell, the candidate is proven to pass more than 5 percentage points less often than the incumbent ([§2.3](#23-sequential-tests)). |
| `not certified: inconclusive` | A cell reached its trial cap, or can no longer certify within it ([§2.3](#23-sequential-tests)), with its minimum-pass-rate test, a control comparison or an incumbent comparison undecided. |
| `not certified: stopped for contract revision` | The user stopped a certification attempt to revise the contract. |
| `not certified: testing environment changed` | The user started a new measurement identity during a certification attempt ([§5](#5-measurement-identity-and-applicability)). |
| `not certified: stopped for test revision` | A test revision changed a prompt test during a certification attempt ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| `certification unavailable: unsupported instruction source` | A remote or MCP response supplies governing instructions. |
| `certification unavailable: ineligible trial effect` | A required trial path writes persistent state outside the trial copy, which holds its project copy and its own home ([§6.5](#65-certifiable-scope)), or lacks read-only credentials or a disposable fixture. |
| `certification unavailable: unsupported output` | A requirement produces image, audio or video output. |
| `certification unavailable: unsupported test interaction` | An obligation needs a follow-up turn chosen from the agent's reply. |
| `certification unavailable: invalid statistical assumptions` | A detected dependence between trials invalidates the formal procedure ([§2.6](#26-validity-conditions-and-assumption-review)). |
| `interrupted` | Work stopped and can resume. |
| infrastructure failure | A precise failure that is not a pass or fail outcome. |

What follows an open outcome depends on the outcome:

- `not certified: below minimum`, `not certified: below control`, `not certified: below incumbent` and
	`not certified: inconclusive` end one certification attempt and return to development automatically, unless the
	attempt's evidence offers `keep improvement` ([§2.8](#28-decision-table)).
- `not certified: stopped for contract revision`, `not certified: stopped for test revision` and
	`not certified: testing environment changed` end the running certification attempt.
- Each `certification unavailable` outcome pauses for the user's choice ([§2.8](#28-decision-table)).
- `interrupted` and an infrastructure failure pause until the user resumes. A slice that stops on an infrastructure
	failure returns `awaiting_user` with the failure as its pending text and no choices, never `running`, because
	`running` sends the host agent to call `continue` again at once and meet the same failure (end-to-end finding,
	2026-11-16: in E7, E3 and E1 three prompt author failures left the status `running`, with no process running). The
	pending text names the way forward: `continue` retries, `stop` ends the campaign.

### 1.1 Scope

The feature covers prompt optimization and certification in both installed harnesses, Claude and Codex, with the same
behaviour for every user. It runs locally against the user's configured provider account. The existing runner, Git and
prompt-loading capabilities are dependencies to reuse, not functionality to reimplement.

Out of scope: licensing, billing, cost prediction, usage analytics, telemetry, product releases, new harnesses or
platforms, Docker or another packaged runtime, and product feedback submission.

### 1.2 Terms

| Term | Meaning |
|---|---|
| Target prompt file | The one prompt file that a campaign optimizes and certifies, which the host agent passes to `start`. `start` refuses a directory ([§8](#8-skill-and-command-interface)). |
| Prompt system | The target prompt file together with the files, rules, configuration and loading relationships that shape its behaviour. |
| Compliance contract | The confirmed requirements, prompt tests with their test cases, trial profiles, judge and minimum pass rate. |
| Goal | What the user wants the target prompt to achieve, in the user's own words, which the host agent passes to `start` ([§6.1](#61-derivation-and-confirmation)). |
| Requirement | An observable outcome that the prompt system must produce, or an operation that it must not harm, with its source: the user's goal, or the target prompt file when no goal was given. Other prompt files are context: a prompt test may check another file's obligation only where a requirement depends on it (user ruling, 2026-11-02, D124). Every requirement has a prompt test that proves it, and every prompt test proves at least one requirement ([§6.1](#61-derivation-and-confirmation)). Every assertion names the requirement that it checks, and CAT refuses one that names none: a result that no requirement asks for is no fault of the prompt, and no edit of the prompt can fix it (user ruling, 2026-11-23; [§6.3](#63-prompt-tests-and-test-cases), assertion examples). |
| Test revision | A contract author session that rewrites a prompt test whose failures come from the test rather than the prompt, keeping the requirements that the test proves ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Trial profile | One model and reasoning-effort combination that a trial session runs under ([§6.6](#66-trial-profiles)). |
| Pass rate | The fraction of a candidate's trials of one prompt test that pass. A trial passes when every assertion of its prompt test passes. It measures compliance only as far as the prompt tests cover the requirements ([§2.1](#21-claims)). |
| Minimum pass rate | The pass probability that claim (a) requires every certified cell to exceed. The contract author proposes it once per campaign, 0.95 unless the user's feedback asks for another value, and the user confirms it with the contract. It lies between 0.80 and 0.99 ([§2.1](#21-claims)). |
| Cell | One prompt test under one trial profile in one harness. Every certified cell needs its own claim, because averaging cells could hide a weak one. |
| Weakest cell | For a prompt test in a harness, the cell of the least capable eligible model by advertised capability at its lowest eligible effort. No trial runs to find it ([§6.6](#66-trial-profiles)). |
| Development cell | A cell where development samples and edits candidates. It includes each requested harness's applicable weakest cells and every cell where a certification attempt adopted a failure ([§6.6](#66-trial-profiles)). |
| Certification scope | The cells that certification tests and the claim covers. The default is the weakest cell for each applicable test and harness. The user may choose every cell of each model family's latest version or describe another scope ([§6.6](#66-trial-profiles)). |
| Prompt test | A test in the contract, written as a `scenario.md` file in its own directory: its variables, its turns and its assertions. Its test cases supply the variables' values ([§6.3](#63-prompt-tests-and-test-cases)). |
| Assertion | One statement about a trial that a prompt test checks, under its own heading in the scenario's `## Assertions` section. It is a guard or an effect assertion, and a built-in tool or the judge decides it ([§6.3](#63-prompt-tests-and-test-cases), [§6.4](#64-judge)). |
| Guard assertion | An assertion that an agent passes almost always even without the target prompt, such as answering a question from the one line that a search finds. It protects an operation that the prompt must not harm. An assertion that checks the user's own task, such as the arrival time that a reply states, is usually a guard that names such an operation as its requirement (user ruling, 2026-11-23). |
| Effect assertion | An assertion that the target prompt exists to make true, such as reading a long file whole. Any assertion that is not a guard is an effect assertion. |
| Variable | A named input of a prompt test, declared in its `## Variables` section and written `{{name}}` in its turns, assertions and workspace files ([§6.3](#63-prompt-tests-and-test-cases)). |
| Test case | A prompt test with one value for each of its variables, together with its expected outcome. The contract author writes the test cases. Every trial of the same values is a trial of the same test case ([§6.3](#63-prompt-tests-and-test-cases)). |
| Expected outcome | The result that a compliant reply gives for a test case, such as the date that the turn asks for. CAT splits test cases into the development and held-out parts by it, and `{{expected_outcome}}` inserts it into a tool's arguments, an assertion's statement or an example ([§6.3](#63-prompt-tests-and-test-cases)). "Expected outcome" never means a trial's pass or fail result. |
| Example | A trial that the contract author writes for one assertion, as a directory of the prompt test's `examples/`: a passing example for each boundary class, which meets what the assertion checks and nothing more, or a failing example, which misses it. CAT checks each assertion that a reply tool, a check program or the judge decides against its examples before it accepts the contract ([§6.3](#63-prompt-tests-and-test-cases), assertion examples). |
| Boundary class | A snake_case label that the contract author gives each test case of a prompt test for the kind of input boundary it exercises, such as `same_day`, `crosses_midnight` or `arrives_exactly_at_midnight`. Every class has test cases in both parts, and a formal failure tells development its test case's class, never its values ([§6.3](#63-prompt-tests-and-test-cases)). |
| Held-out part | The test cases of each prompt test that only formal trials, control trials of an attempt and the incumbent's baseline trials draw. No session that shapes a candidate sees them ([§6.3](#63-prompt-tests-and-test-cases)). |
| Workspace file | A file in a prompt test's `workspace/` directory, or the copy of the file or directory that a symbolic link there reaches. CAT copies it into each trial's workspace at its path below `workspace/`, replacing each variable in its name, and in the content of a file from a test root, with the test case's value ([§6.3](#63-prompt-tests-and-test-cases)). |
| Value generator | A function built into CAT that expands a seed and parameters, such as a line count, into the text of a workspace file, giving the same bytes on every machine ([§6.3](#63-prompt-tests-and-test-cases)). |
| Values file | The committed `values.json` beside a scenario, which holds its test cases' values and expected outcomes. Delivery writes it at the end of a campaign ([§4.7](#47-delivery)). In a draft directory it also holds the contract author's new test cases. |
| Draft directory | A new directory that CAT creates for each contract author session, holding a copy of every recorded prompt test of the target. The session edits those copies and creates its new prompt tests there, and delivery writes the confirmed ones ([§6.1](#61-derivation-and-confirmation)). |
| Contract tools | The commands that CAT gives a contract author session for work that needs no judgment, such as validating its draft or measuring a test case's workspace files ([§6.1](#61-derivation-and-confirmation)). |
| Reply | Every assistant message the trial agent sends during one turn, in order: its interim messages, such as a progress note before a tool call, and its final response (D29). |
| Built-in tool | A tool that ships with CAT and decides one assertion from the trial record without a model. An assertion names it in its `tool` key, and its `on_tool_failure` key says whether a failure of the tool fails its assertion or leaves the assertion to the judge ([§6.4](#64-judge)). |
| Check program | A program that a prompt test supplies in its own `checks/` directory and that the built-in tool `check-program` runs once the trial has ended, in a sandbox, on the trial's final project, its activity and its replies; its exit status decides the assertion. The trial and its judges never see it ([§6.4](#64-judge), check programs). |
| Trial record | The normalized record of one trial that CAT builds from the harness events and the trial's file changes. Built-in tools read it, and the judge receives it as its evidence section ([§6.4](#64-judge)). |
| Evidence scope | What a judged assertion's judge reads: `response`, what the agent said (the test case's turns and the trial's replies only), or `actions`, what the agent did (its tool activity, tool results and file changes as well as its replies). The contract author declares it for every judged assertion; a built-in tool's assertion has none ([§6.4](#64-judge)). |
| Verdict record | The stored verdict of one response-scope judged assertion under one key: the test case, the assertion, the judge's identity and the replies that the judge read. A later trial with the same key takes the verdict and starts no judge session for it. An actions-scope assertion is judged afresh in every trial and has no record ([§6.4](#64-judge)). |
| Decision procedure | The built-in tools plus the frozen judge, which together give each assertion of a trial its pass label ([§2.1](#21-claims), [§6.4](#64-judge)). |
| Control trial | A trial of the incumbent with the target prompt file emptied, its dependents removed and the rest of the prompt system unchanged, which measures each assertion without the prompt ([§2.3](#23-sequential-tests), [§4.4](#44-trial-staging)). |
| Incumbent trial | A trial of the incumbent, paired with a candidate formal trial and running its test case, which measures each assertion with the prompt system that the candidate would replace ([§2.3](#23-sequential-tests)). Baseline trials also run the incumbent, but they draw their own test cases and measure the whole trial. |
| Guard pilot | The control trials of development test cases that CAT runs before confirmation, so the proposal shows how often each assertion passes without the prompt ([§6.1](#61-derivation-and-confirmation)). |
| Incumbent | The prompt system snapshot recorded at the fork, before any optimization. It never changes, and every candidate is compared with it. |
| Candidate | One exact snapshot: the incumbent plus an overlay of edits. The incumbent is the first candidate, with no edits. |
| Working candidate | The candidate that development currently samples and improves. It starts as the incumbent, and each promotion replaces it. The optimization worktree holds it. |
| Prompt author attempt | One prompt author session's edits. It becomes a candidate only after validation and promotion. |
| Promotion | Making a validated candidate the working candidate. It never consumes allowance. |
| Development | The phase that samples and edits the working candidate before a commit ([§2.7](#27-development-commit-gate-and-edit-or-continue)). Development outcomes never count as certification evidence. |
| Failure impact | Whether a failed development trial is *blocking*, leaving the user without the turn's correct and complete result, or *self-recovering*, delivering that result anyway at the cost of extra work. A blocking failure makes development edit at once ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Commit gate | The development conditions that a candidate must meet in every development cell before it can be committed ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Allowance | A certification attempt's shares `α_i` and `β_i` of the campaign's error budget ([§2.2](#22-joint-error-budget)). |
| Commit | Freezing the working candidate into a certification attempt, which permanently consumes that attempt's allowance ([§2.2](#22-joint-error-budget)). |
| Certification attempt | One frozen candidate, committed after the commit gate, tested on fresh formal trials under one frozen procedure and cap. Its trials test the joint claim and measure improvement over the incumbent. Its certification index `i` numbers it within the campaign. |
| Formal trial | A trial of a certification attempt, drawn from the held-out part after the commit ([§6.3](#63-prompt-tests-and-test-cases)). |
| Logical trial | One assigned test case for one snapshot, judged once. Retries keep its identity. |
| Adoption | Counting a recorded outcome into its cell's passes `S` and failures `F`, strictly in assignment order ([§3.4](#34-adoption-order-and-draining)). |
| Representative trial | A trial drawn from the confirmed distribution and counted in rates. |
| Targeted trial | A trial for a chosen test case, such as a diagnostic replay or promotion replay. CAT marks it before execution and excludes it from representative and formal counts ([§6.3](#63-prompt-tests-and-test-cases)). |
| Baseline trials | The incumbent's representative trials of held-out test cases in the certification scope, used for the deficiency claim and comparisons. |
| Four outputs | The estimated pass rate, the improvement over the incumbent, the comparison with the minimum pass rate and the error bars, shown in both phases ([§2.9](#29-four-outputs)). |
| Measurement identity | The recorded conditions that a result was measured under. A result is current while CAT knows of no material change to them, and historical after one ([§5](#5-measurement-identity-and-applicability)). |
| Campaign | One explicitly started effort with its own 5% joint budget, one owning host session, a fixed starting harness, and a fixed selection of evaluation harnesses ([§7](#7-campaign-lifecycle)). |
| Lineage | The evidence history under one confirmed contract within a campaign. |
| Base worktree | The user's Git worktree. Apart from the CAT session directories in its Git-ignored `.cat/sessions/` directory, which hold campaign storage ([§4.1](#41-storage)), only delivery writes to it. |
| CAT session directory | `.cat/sessions/<session-id>/` in the project, owned by one host session: its `temp/` is the session's `CAT_TEMP`, and it holds the campaigns that the session runs ([§4.1](#41-storage), D79, D81). |
| Optimization worktree | CAT's fork of the base, holding the working candidate. |
| Staged source | A symbolic-link-free directory for one snapshot, which the runner copies for each trial. |
| Prompt test configuration | The committed `prompt.json` in the target's test directory, which lists for each harness the trial plugins, and how the project builds each one that it builds ([§4.4](#44-trial-staging)). |
| Certification history | The committed `certifications.json` beside `prompt.json` in the target's test directory, holding an entry for each delivery of the target: the certification record of a certified delivery, and a labelled delivery entry for every other delivery ([§4.7](#47-delivery), [§5](#5-measurement-identity-and-applicability)). |
| Trial plugin | A harness plugin that the prompt test configuration lists, which every trial installs. A plugin that the project builds is installed from a build of the fork commit, with the snapshot's prompt files in place of the build's copies ([§4.4](#44-trial-staging)). |
| Runner | CAT's existing component that runs one nested Claude or Codex session in a fresh isolated session folder (`ClaudeRunner`, `CodexRunner`); inside a nested session that may request sessions, its launchers forward a launch to the nested session's runner. |
| Driver | The Java process that each `prompt-optimizer continue` command starts. It makes every deterministic decision ([§3.1](#31-nested-sessions), [§3.7](#37-process-model)). |
| Slice | One time-bounded run of the driver inside a foreground command ([§3.7](#37-process-model)). |
| Background driver | A driver that `--background` starts as a command that the host's shell tool keeps running after the agent's turn ends. It has no slice budget, and ends only when the campaign needs the user, reaches an outcome or is stopped ([§3.7](#37-process-model)). |
| Exit notice | How the agent learns that a background driver ended without being asked: the host's notice that its background command exited, or, where the host gives none, a message that the driver queues to its own session just before it exits ([§3.7](#37-process-model)). |
| Race | A development round whose accepted prompt author attempts all receive representative development trials in parallel, instead of one attempt winning from its targeted trials alone ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Racer | An attempt that promotion accepted and that a race is running. It leaves the race when it is dropped, or becomes the working candidate when it wins ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Settled assertion | An assertion of a running trial whose outcome no later turn can change. A trial ends early when every assertion is settled ([§3.2](#32-logical-trials)). |

## 2. Statistical design

### 2.1 Claims

All claims concern the pass labels of one frozen decision procedure, meaning CAT's built-in tools plus the frozen
judge ([§6.4](#64-judge)), under a prompt test's confirmed test cases restricted to its held-out part
([§6.3](#63-prompt-tests-and-test-cases)). They are not claims about actual requirement compliance, judge calibration
or unrepresented situations.

The statistical unit is the cell: one prompt test under one trial profile in one harness ([§6.6](#66-trial-profiles)). `K` counts the
cells of the certification scope. A prompt test whose prompt files bind one profile has one cell. Every other prompt
test has one cell per profile in the confirmed profile set. A prompt test's formal and baseline trial counts are
multiplied by the number of its cells in the certification scope; when the user certifies only the weakest cell, `K` is
the number of prompt tests. A trial passes when every assertion of its prompt test passes, so a weak assertion cannot
hide behind strong ones. `p_min` is the campaign's minimum pass rate.

- **Certification claim (a):** For every cell `k` of the certification scope, both parts hold:
	- **minimum pass rate:** the candidate's pass probability `pC(k)` exceeds `p_min`;
	- **control comparison:** for every assertion `a` of the prompt test, `pC(k, a) > pN(k, a) − 0.05`. Here `pC(k, a)`
		is the probability that a candidate trial passes assertion `a`, and `pN(k, a)` is the probability that a control
		trial, which runs without the target prompt, passes it. The comparison is per assertion, not per trial: without the
		prompt, an effect assertion such as reading a long file whole usually fails, so the control's whole-trial rate is
		low and a candidate would beat it even if the prompt harmed a guard such as searching. The 5-point margin is fixed:
		proving that the candidate is no worse at all would need unbounded trials when both pass almost always.
	- **incumbent comparison:** for every assertion `a` of the prompt test, `pC(k, a) > pI(k, a) − 0.05`, where
		`pI(k, a)` is the probability that an incumbent trial passes assertion `a`. The whole-trial comparisons with the
		incumbent below cannot show that a candidate traded one assertion for another; this part can. It holds trivially,
		and CAT runs no incumbent trial, when the candidate is the incumbent.
	- **implied comparisons:** when `p_min ≥ 0.95`, the minimum-pass-rate part implies both comparisons, so CAT runs no
		control or incumbent trial and a cell certifies on its minimum-pass-rate part alone (user ruling, 2026-10-14). A
		trial passes only when every assertion passes, and no reference passes an assertion more than always, so
		`pC(k, a) ≥ pC(k) > p_min ≥ 0.95 ≥ pN(k, a) − 0.05`, and likewise for `pI(k, a)`. The certification record says
		that the comparisons follow from the minimum pass rate. Below `p_min = 0.95` the comparisons run as described.
- **Deficiency claim:** The incumbent's pass probability `pI(k)` is below `p_min`. CAT makes this claim only for cells
	where its baseline evidence proves it.
- **Improvement claim (b):** In every cell with a deficiency claim, `pC(k) − pI(k) > 0`.
- **Proven improvement:** In cell `k`, `pC(k) > pI(k)` is proven when one certification attempt's evidence puts the
	candidate's lower confidence bound, at the attempt's per-cell improvement level `β_i / K`, above `UI(k)`, whether or
	not (a) holds. `UI(k)` is the incumbent's upper confidence bound at its baseline's per-cell level `γ_b / K`
	([§2.2](#22-joint-error-budget)). This claim supports the keep-improvement option
	([§2.10](#210-keeping-a-proven-improvement)).
- **Worse finding:** `pC(k) − pI(k) < 0` is proven at the same per-cell level. This finding is not a guarantee; it
	blocks default delivery.

If (a) and the deficiency claim both hold for a cell, then, with `p_min` the minimum pass rate, `pC(k) > p_min > pI(k)`,
so (b) follows without additional trials: the certification test's lower bound `LC(k)` at `α_i` exceeds `p_min` and
`UI(k)` is below `p_min`, so the displayed difference bound `LC(k) − UI(k)` is positive. (b) therefore costs only the
incumbent's baseline measurement, which the four outputs need anyway.

**Minimum pass rate.** The contract author proposes the minimum pass rate `p_min` once per campaign, 0.95 unless the
user's feedback asks for another value, and the user confirms it with the contract
([§6.1](#61-derivation-and-confirmation)). CAT refuses a value outside 0.80 to 0.99 or with more than two decimal
places. Below 0.80, a claim this weak rarely justifies a certification, and the below-minimum test's bets lose power
([§2.3](#23-sequential-tests)); above 0.99, the first attempt needs at least 474 all-pass trials per cell, against 93 at
0.95. A different `p_min` is a revision of the contract ([§7](#7-campaign-lifecycle)). Every threshold that this section
and [§2.7](#27-development-commit-gate-and-edit-or-continue) state for 0.95 scales with `1 − p_min`, and each states its
value at 0.95.

### 2.2 Joint error budget

The campaign's total probability of making any false certification, deficiency or improvement claim is at most 0.05.
The budget is split three ways. Each part is spent by a series `x / (n·(n + 1))`, which sums to `x` over an unlimited
number of terms. A campaign can therefore commit any number of attempts, for any number of candidates, within the same
5%. Each later attempt receives a smaller share and needs more trials ([§2.4](#24-caps)).

- **Certification budget, 0.04:** Certification attempt `i`, numbered from 1 across the whole campaign, receives
	`α_i = 0.04 / (i·(i + 1))`: 2%, 0.667%, 0.333%, and so on.
- **Improvement budget, 0.005:** Certification attempt `i` also receives `β_i = 0.005 / (i·(i + 1))` for the
	improvement claims made from its trials. It is split equally across the attempt's `K` cells, so each cell's
	proven-better decision uses `β_i / K`.
- **Incumbent budget, 0.005:** Incumbent baseline `b`, numbered from 1 across the whole campaign, receives
	`γ_b = 0.005 / (b·(b + 1))`. A campaign starts a new baseline whenever it measures the incumbent again: for a new
	contract lineage or a new measurement identity ([§2.5](#25-incumbent-baseline)). The share is split equally across
	the contract's `K` cells, so each cell's incumbent bounds `UI(k)` and `LI(k)` use `γ_b / K`. Both the deficiency
	claim and the improvement claim rely on `UI(k)`.

An attempt receives its certification index when it is committed and keeps it permanently. Only a commit to a
certification attempt spends allowance. Development trials, promotions and candidates that are never committed consume
none, so development can try any number of candidates.

Claim (a) needs no division of `α_i` among cells or among its parts. It is a conjunction: it is false only if some
cell's true rate is at most the minimum pass rate `p_min`, or some assertion's control or incumbent comparison is false,
and a false
certification then requires that one part's level-`α_i` test to pass incorrectly. Per-cell claims are different. "Proven
better in cells B and D" is false if either part is false, and each cell's test can fail independently, so the
improvement budget and the incumbent budget are divided by `K`. A union bound across attempts, baselines and the three
budgets gives a joint error of at most 0.05. This guarantee requires every attempt to remain valid given the history
that selected it ([§2.6](#26-validity-conditions-and-assumption-review)).

Candidate upper bounds, incumbent lower bounds and the below-control test serve only the worse finding or the end of
an attempt, which can block delivery but never support a claim, so they consume no budget.

The budget is per campaign. An explicit new campaign receives a fresh budget, and the interface says so. Candidate
edits, failed attempts, contract revisions, restarts and cancel-then-resume never reset it.

### 2.3 Sequential tests

Each cell in a certification attempt uses anytime-valid betting tests on the outcomes adopted in assignment order
([§3.4](#34-adoption-order-and-draining)). Let `S` be the number of adopted passes and `F` the number of adopted
failures, and `p_min` the campaign's minimum pass rate.

**Certification test (null: the pass probability is at most the minimum pass rate `p_min`).** The e-value is

```
E↑(S, F) = Σ_m w_m · (1 − c_m + c_m / p_min)^S · (1 − c_m)^F
```

with bets and weights `(c, w) = (0.4, 0.1), (0.6, 0.2), (0.8, 0.5), (1.0, 0.2)`. Each bet `c` is the growth-optimal bet
against the alternative pass rate `r = p_min + (1 − p_min)·c`, which at `p_min = 0.95` is 97%, 98%, 99% and 100%. The
weights favour `p_min + 0.8·(1 − p_min)`, 99% at 0.95. The term with `c = 1.0` vanishes after the first failure, because
`0^0 = 1` and `0^F = 0` for `F ≥ 1`.

**Below-minimum test (null: the pass probability is at least the minimum pass rate `p_min`).** The test bets against
three alternative pass rates below `p_min`. Let `n_short` be the number of shortfalls `1 − p_min` that an alternative
lies below `p_min`, for `n_short = 9, 3, 1`. The alternative is then `p_min − n_short·(1 − p_min)`, and the
growth-optimal bet against it is `λ = min(1, n_short·(1 − p_min) / p_min)`. The e-value weighs the three bets equally:

```
E↓(S, F) = Σ_{n_short = 9, 3, 1} (1/3) · (1 − λ)^S · (1 + λ · p_min / (1 − p_min))^F
```

At `p_min = 0.95` the alternatives are 50%, 80% and 90%, and `λ = 9/19, 3/19, 1/19`. Below `p_min = 0.90` the bet for
`n_short = 9` reaches 1 and stops growing.

**Control comparison (per assertion; null: `pC(k, a) ≤ pN(k, a) − 0.05`).** Control trials run only when `p_min` is
below 0.95 ([§2.1](#21-claims)), and in a cell only after its minimum-pass-rate test certified it
([§3.3](#33-allocation-and-concurrency)). The `j`-th control trial of a cell
pairs with the cell's `j`-th candidate formal trial in assignment order and runs that trial's test case. For assertion
`a`, let `X_j` and `Y_j` be 1 when the candidate trial and the control trial of pair `j` pass `a`, and 0 otherwise, and
let `Z_j = (X_j − Y_j + 1) / 2`, which is 0, ½ or 1. A trial passes `a` unless it failed `a`; a failed trial whose
failure names no assertion passes none. Under the null, the mean of `Z_j` is at most `m = 0.475`. The
e-values are

```
E_ctl↑ = Σ_m (1/4) · Π_j (1 + (f_m / m) · (Z_j − m))
E_ctl↓ = Σ_m (1/4) · Π_j (1 + (f_m / (1 − m)) · (m − Z_j))
```

with `f = 0.25, 0.5, 0.75, 0.9`. `E_ctl↑` tests the null above, and `E_ctl↓` tests the opposite null, that `pC(k, a)` is
at least `pN(k, a) − 0.05`. Each factor is positive, and both e-values depend only on how many pairs gave each value of
`Z`. When both trials pass, as they nearly always do on a guard assertion, `Z = ½` and `E_ctl↑` grows slowly; a pair
that only the control passes shrinks it, and a pair that only the candidate passes grows it fastest.

**Incumbent comparison (per assertion; null: `pC(k, a) ≤ pI(k, a) − 0.05`).** Incumbent trials run the incumbent, the
snapshot recorded at the fork, and follow every rule of control trials: they run in a cell only after its
minimum-pass-rate test certified it, the `j`-th pairs with the cell's `j`-th candidate formal trial in assignment order
and runs that trial's test case, and `E_inc↑` and `E_inc↓` are `E_ctl↑` and `E_ctl↓` computed over the incumbent pairs.
The two comparisons share the candidate formal trials but not their pairs: pair `j` of each comparison holds the same
candidate trial and its own control or incumbent trial. When the candidate is the incumbent, the cell has no incumbent
comparison.

Decisions:

- A cell's minimum-pass-rate part **certifies** in certification attempt `i` when `E↑ > 1/α_i`.
- A cell is **clearly below** in certification attempt `i` when `E↓ > 1/α_i`.
- An assertion's control comparison **passes** in certification attempt `i` when its `E_ctl↑ > 1/α_i`, and its
	incumbent comparison passes when its `E_inc↑ > 1/α_i`. A cell **certifies** when its minimum-pass-rate part certified
	and every assertion's control and incumbent comparisons passed, or, when `p_min ≥ 0.95`, as soon as its
	minimum-pass-rate part certifies, because that part implies both comparisons ([§2.1](#21-claims)).
- An assertion is **below control** in certification attempt `i` when its `E_ctl↓ > 1/α_i`. This ends the attempt
	`not certified: below control`.
- An assertion is **below incumbent** in certification attempt `i` when its `E_inc↓ > 1/α_i`. This ends the attempt
	`not certified: below incumbent`. When one assertion is below control and another below incumbent at the same
	adoption, the attempt ends `not certified: below control`.
- A cell is **out of reach** in certification attempt `i` when no continuation within its cap can certify it: its
	minimum-pass-rate part is undecided and no state `(S + s, F)` with `S + s + F` at most the cap certifies, or an
	assertion's control or incumbent comparison is undecided and does not pass within the cap's remaining pairs even
	if only the candidate trial of every further pair passes. More failures, and pairs less favourable to the
	candidate, only lower an e-value, so these continuations are the best ones. This ends the attempt `not certified: inconclusive` at once instead of when
	the cell reaches its cap (D113). Stopping without certifying never certifies a candidate, so it leaves every error
	rate and the cap calibration of [§2.4](#24-caps) unchanged. A cell that is clearly below, below control or below
	incumbent at the same adoption gives that outcome instead.
- An incumbent cell is **proven deficient** when `E↓ > K/γ_b`, using its baseline's per-cell level `γ_b / K` from
	[§2.2](#22-joint-error-budget).
- A candidate cell is **proven better** in certification attempt `i` when `E↑`, with the null rate `UI(k)` in place of
	`p_min`, exceeds `K/β_i`. `UI(k)` is rounded up to 4 decimal places and frozen when the attempt is committed. The
	incumbent's baseline is complete by then.
- A candidate cell is **proven worse** in certification attempt `i` when `E↓`, with the null rate `LI(k)` in place of
	`p_min`, exceeds `K/β_i`. `LI(k)` is the incumbent's lower bound at `γ_b / K`, rounded down to 4 decimal places and
	frozen at commit. Using the proven-better level makes "proven better" and "proven worse" equally strong statements.
- Equality never decides. Every decision compares exact rationals. An implementation may decide from floating-point
	logarithms only when the margin exceeds a tolerance proven safe, and must use exact arithmetic otherwise.
- Because `E↑` and `E↓` depend only on `(S, F)`, and each control e-value only on its counts of the three values of
	`Z`, a cell's statistical state is fully described by those counts.

Confidence bounds invert `E↑` and `E↓` over the null rate at the stated level. A displayed bound is a display value
and may use floating-point arithmetic; a decision against a frozen null rate uses the exact rules above.

### 2.4 Caps

Before a certification attempt's first draw, CAT freezes `α_i`, `β_i`, `UI(k)` and `LI(k)`, the bets and weights, the
allocation policy, and a per-cell cap. The cap is the smallest number of adopted outcomes at which the probability of
certifying the minimum-pass-rate part reaches 90% for a cell whose true pass rate lies one fifth of the way from 1 down
to the minimum pass rate `p_min`, which is `1 − (1 − p_min)/5`, 99% at `p_min = 0.95`, counting the attempts that stop
early because the cell certifies or is clearly below. CAT computes it with an exact absorbing-state calculation over
`(S, F)`. Calibration that fails or is unavailable blocks admission; CAT never runs an attempt without a cap. The same
cap bounds each control and incumbent comparison's number of pairs.

At `p_min = 0.95`:

| Certification attempt `i` | `α_i` | Minimum all-pass trials per cell | Cap per cell | P(certify within 600) if true rate 98% |
|---:|---:|---:|---:|---:|
| 1 | 2.000% | 93 | 262 | 0.854 |
| 2 | 0.667% | 117 | 328 | 0.759 |
| 3 | 0.333% | 132 | 384 | 0.677 |
| 4 | 0.200% | 143 | 398 | 0.601 |
| 5 | 0.133% | 152 | 409 | 0.568 |
| 10 | 0.0364% | 179 | 481 | 0.433 |
| 50 | 0.00157% | 244 | 638 | 0.183 |
| 100 | 0.000396% | 271 | 712 | 0.108 |

The cost grows slowly with the attempt count: a candidate that passes every trial needs 93 trials per cell in attempt
1 and 271 in attempt 100. These values are regression fixtures for the calibration code. When a cell reaches its cap
with its minimum-pass-rate part, a control comparison or an incumbent comparison undecided, the attempt ends
`not certified: inconclusive`; it ends so earlier once a cell is out of reach ([§2.3](#23-sequential-tests)), because
no outcome before the cap can change that result. CAT never raises a frozen cap or reopens an attempt.

A control or incumbent comparison can need more pairs than the cell needed formal trials. CAT then assigns more
candidate formal trials to the cell, each paired with a control trial and an incumbent trial, up to the cap. Those
trials count in `(S, F)` like any other, but cannot undo a certified minimum-pass-rate part, because an anytime-valid
test that has crossed its threshold has decided. A guard assertion sets this cost. In a simulation of attempt 1, when
the candidate and the control each pass a guard 99% of the time, the comparison passed within the cap of 262 pairs 93%
of the time, after a median of 123 pairs; at 98% each, 74% of the time. Even a candidate and a reference that both pass
every trial need 105 pairs, more than the 93 formal trials of the minimum-pass-rate part. An effect assertion that the
control passes 10% of the time passed after a median of 8 pairs. At `p_min ≥ 0.95` no comparison runs, so none of this
cost arises ([§2.1](#21-claims)).

### 2.5 Incumbent baseline

The incumbent is the immutable prompt-system snapshot recorded at the fork. Its baseline is a separate set of
representative trials that draw held-out test cases, like formal trials ([§6.3](#63-prompt-tests-and-test-cases)), so
the incumbent's bounds and the candidate's claims describe the same test cases. These baseline trials run on spare
capacity ([§3.3](#33-allocation-and-concurrency)) until it reaches these targets:

- 50 representative trials in every cell of the certification scope ([§6.6](#66-trial-profiles));
- 50 more trials in a cell of the certification scope whose observed incumbent rate is below the minimum pass rate
	`p_min` but not yet proven deficient, ending at 100.

The incumbent is also the first working candidate. Its development trials draw development test cases and never count
toward the baseline. Control trials are not baseline trials: they run the incumbent with its target prompt file
emptied ([§4.4](#44-trial-staging)), only within a certification attempt and only when `p_min` is below 0.95
([§2.1](#21-claims)). Incumbent trials are not baseline trials either: they run the test cases of the candidate formal
trials they pair with, under the same conditions, and count only toward the incumbent comparisons.

A commit requires these targets to be met. The baseline is reused across candidates while measurement identities stay
comparable ([§5](#5-measurement-identity-and-applicability)). Otherwise the incumbent is measured again as a new
baseline with its own share of the incumbent budget ([§2.2](#22-joint-error-budget)). A new baseline never reuses an
earlier baseline's share, because both could then make a false claim.

At `p_min = 0.95`, for 1 to 8 cells in the first baseline, 50 trials prove deficiency at 10–12 failures (80% observed or
lower), and 100 trials prove it at 16–17 failures (84% observed or lower). An incumbent cell near 90% therefore usually
remains "deficiency unproven". In that case (b) is not required for that cell, and the report shows the descriptive
difference interval instead.

### 2.6 Validity conditions and assumption review

Ville's inequality makes each test valid under every stopping rule and every adaptive choice of the next cell. It
holds provided that, for each cell, every trial's pass probability given all earlier adopted outcomes and
scheduling decisions is at most the null value. The design meets or monitors each threat to that condition:

| Threat | Why it matters | Design response |
|---|---|---|
| Faster trials finishing first | If failures take longer, deciding on completion order biases toward passes. | Adopt outcomes strictly in assignment order ([§3.4](#34-adoption-order-and-draining)). |
| Adaptive cell choice and concurrency | Scheduling depends on past outcomes. | The cell is chosen and persisted before the draw, and the draw within the cell is independent of outcomes. Concurrency changes timing only. Both are allowed by the supermartingale argument. |
| Shared state between concurrent trials | Trials that read each other's files, judge results or assignments are no longer conditionally independent. | Each trial runs in a fresh session with its own isolated project copy and harness home; a resumed trial continues its own session in its own slot ([§3.2](#32-logical-trials)). Trial staging excludes all optimizer state ([§4.4](#44-trial-staging)). |
| Judge memory | A judge that sees earlier trials links outcomes. | One fresh judge session per trial and evidence scope, and the judge receives only that trial's evidence. A response-scope verdict record returns the verdict of identical replies to the same test case, which carries no other trial's evidence into the judgement ([§6.4](#64-judge)). |
| Provider prompt caching | Shared prefixes are cached across sessions. | Caching changes latency and cost, not sampling given the prompt. This is an assumption, recorded as a limitation. |
| Throttling and load under parallelism | Load could change model behaviour, or turn errors into failures. | Provider errors and rate-limit rejections are infrastructure failures that rerun the same logical trial. Every trial records its concurrency level and throttle state. |
| Parallel conditions differing from real use | Real use is usually one session at a time. | The test stays valid under the weaker null "every trial's conditional rate is at most the minimum pass rate", even when conditions vary. The only risk is that parallel conditions are better than serial ones. The report runs a descriptive comparison of pass rates by concurrency level, and the claim names the measured conditions. |
| Discarding unfavourable outcomes | A retry could hide a failure. | A valid pass or fail outcome is recorded once. An interrupted trial never counts as an outcome: it is resumed in its own session, or its nested session is discarded as corrupt and it reruns ([§3.2](#32-logical-trials)). Only an attempt with no outcome reruns, as the same logical trial with the same test case. A trial that exceeds its declared time limit is judged on its behaviour, not retried, unless the provider produced no output in the turn that reached it ([§3.2](#32-logical-trials)). A logical trial with 3 infrastructure failures, not counting rate-limit rejections or provider refusals, pauses the campaign; it is never skipped. A blocking development failure discards every unadopted development trial of the working candidate, finished or not, so the discard depends only on adopted outcomes ([§2.7](#27-development-commit-gate-and-edit-or-continue)). |
| Formal outcomes tuning the same candidate | Editing a candidate in response to its formal results. | A formal outcome may inform development, but any edit creates a new candidate and needs a new attempt. |
| Certifying on the test cases that shaped the candidate | A candidate tuned on the test cases that then certify it is measured on its own training data, so the claim overstates how it does on cases it was not tuned for. | CAT splits every prompt test's test cases by expected outcome before any trial. Development, prompt authors and diagnosis see only development test cases; formal trials and baseline trials draw only held-out test cases, and a formal failure reaches development without its test case ([§6.3](#63-prompt-tests-and-test-cases)). |
| Control trials chosen by the candidate's outcomes | A control or incumbent comparison that paired its trials with chosen candidate trials, or stopped on the candidate's outcomes, could favour the candidate. | Each control or incumbent trial runs the test case of the candidate formal trial it pairs with, pairs follow assignment order, and the comparison decides only from its own pairs, up to the frozen cap ([§2.3](#23-sequential-tests)). Running the comparison only in certified cells cannot raise the false-certification probability, because a false certification still needs a false part to pass. |
| Ending a trial early | A trial that stops once its outcome looks settled could stop on a guess, and a stop that depends on the trial's own results could bias what is counted. | A trial ends early only when every assertion is settled, meaning no later turn can change its verdict, and the verdicts it records are the ones the whole trial would have recorded, so the pass probability given earlier outcomes is unchanged. The decision reads only the trial's own record, never another trial's outcome, and applies alike to candidate, control, incumbent and baseline trials ([§3.2](#32-logical-trials)). |
| Generated workspace-file text deciding the outcome | Filler that happened to contain the answer would make two answers correct. | Only values that the contract author writes decide a test case's expected outcome, and the contract author's instructions list each value generator's words and date range ([§6.3](#63-prompt-tests-and-test-cases)). |

CAT rules dependence out through the isolation mechanisms in the table rather than by inspecting what trials
accessed. The outcome `certification unavailable: invalid statistical assumptions` is reserved for dependence
that a future check detects and cannot rule out; CAT does not currently implement such a check.

### 2.7 Development: commit gate and edit-or-continue

All development numbers apply to one candidate snapshot, one cell and comparable measurement conditions. An edit
creates a new candidate with new counts. Earlier outcomes remain available for diagnosis.

**Commit gate (commit condition).** Every development cell ([§6.6](#66-trial-profiles)) needs all of the
following, where `p_min` is the minimum pass rate:

- at least 100 representative development trials;
- an observed failure rate of at most `(1 − p_min)/5`, which at `p_min = 0.95` is at least 99% observed passes;
- latest two completed batches of 50 each with a failure rate of at most `2·(1 − p_min)/5`, 98% or more passes at 0.95;
- no unresolved reproducible defect or known regression. A defect is unresolved while its diagnosis, round or prompt
	author attempts are in progress; a round that ends without a promotable attempt leaves the working candidate's later
	trials to decide.

The first three are the gate's **count conditions**. The incumbent's baseline targets must also be met
([§2.5](#25-incumbent-baseline)). The gate is a cost control, not evidence. It keeps weak candidates from spending
allowance on a commit they will probably fail. At `p_min = 0.95`, within the first attempt's cap of 262 trials, a
candidate certifies with probability 0.90 if its true rate is 99%, 0.49 if it is 98%, and only 0.17 if it is 97%.

The gate precedes every certification of a candidate, including one in an experiment that runs trials outside CAT,
such as a premise test ([§12](#12-premise-gates)). No short screen replaces it: a candidate passes 30 trials in a row
with probability 0.74 if its true rate is 99% and 0.21 if it is 95%, so a clean screen cannot tell them apart. A
candidate whose development shows a failure rate above the gate's limit, `(1 − p_min)/5` for the minimum pass rate
`p_min`, 1% at 0.95, returns to development, whatever its
latest screen showed (user ruling, 2026-10-04).

**Failure impact.** Each failed representative development trial has an impact, which a triage session decides before
CAT records the outcome (user ruling, 2026-10-03):

- *blocking*: the reply leaves the user without the turn's correct and complete result unless the user acts. The agent
	ended the turn without doing the work, asked for something it could have found or done itself, answered wrongly or
	incompletely, or left an effect that must be undone.
- *self-recovering*: the trial broke a requirement along the way, but the reply still delivers the turn's correct and
	complete result and leaves nothing to undo, so the failure cost only extra work, such as reading more than needed, a
	repeated read or a needless call, or a mistake the agent corrected within the turn.

A failure that the triage cannot place, or whose triage fails 3 times, is blocking. The impact steers development only:
both kinds are failures in every count, estimate and claim, and the decision procedure ([§6.4](#64-judge)) does not
change. A blocking failure in a certification attempt does not end the attempt (user ruling, 2026-10-03).

**Edit-or-continue.** An adopted blocking failure **fails fast** (user ruling, 2026-10-03). CAT discards the working
candidate's development trials that have no adopted outcome, interrupting those that run, and edits at once without
diagnostic reruns, so the round's prompt authors do not wait for those trials. A self-recovering failure's reruns still
in progress end too. The discard depends only on adopted outcomes, never on a discarded trial's own outcome, so adoption
order stays unbiased ([§2.6](#26-validity-conditions-and-assumption-review)). After an adopted self-recovering failure,
CAT:

1. pauses new representative admissions for that candidate; in-flight trials finish;
2. reruns the failing test case up to 3 times as a targeted diagnostic, outside the representative counts;
3. **edits** if the defect is reproducible, meaning a rerun fails or another adopted trial of the same test case in
	the same cell fails before the reruns end, or if the candidate can no longer meet the gate by the 200-trial review
	checkpoint, which means, for the minimum pass rate `p_min`, more than `200·(1 − p_min)/5` failures, 2 at 0.95, in any
	development cell;
4. otherwise **continues** sampling at the current window: a self-recovering failure never lowers concurrency
	([§3.3](#33-allocation-and-concurrency)).

The failure's diagnosis and impact are retained either way.

**Candidate generation and promotion.** A prompt author session edits a copy of the working candidate inside the
confirmed editable files ([§4.3](#43-candidates-and-editable-files)). It receives the failing test cases, each failing
trial's evidence section ([§6.4](#64-judge)) with its tool calls, their exit statuses and outputs, the judge rationales
and built-in tool results, the diagnoses and the contract (D56). It also receives a compact table of the lineage's
earlier attempts with their kinds and results, so it can tell which kinds of failure an earlier correction already
targeted (D58). The prompt author works as follows:

1. **Group and classify the failures** before editing. Failures whose evidence first departs from the contract at the
	same action, such as the same mistyped path, the same skipped part of a file or the same answer given without a
	required read, form one *kind*. The prompt author names each kind, lists its failing test cases and classifies it:
	- *routing*: an existing instruction was not loaded or not applied, so the prompt author fixes how the prompt system
		reaches or triggers it;
	- *guidance*: an instruction is missing, ambiguous or contradicts another, so the prompt author amends it;
	- *test defect*: the prompt test breaks a test design rule of [§6.3](#63-prompt-tests-and-test-cases), such as
		needing more work than its requirements need or telling the agent that it is tested, or its expected outcome is
		wrong. The prompt author names the rule or the outcome at fault and makes no prompt edit for it, and a test
		revision corrects the test (below);
	- *not guidance*: an infrastructure fault, which neither a prompt edit nor a test revision can correct, so the prompt
		author makes no edit for it;
	- *conflict*: two requirements of the contract cannot both be satisfied, and the prompt system confirmed with the
		contract already held the text that causes it. The prompt author quotes that text, offers at least two resolutions
		and recommends one, and makes no edit for it. CAT checks each quotation against the confirmed snapshot and rejects
		the report if one is absent, because a conflict that a campaign edit introduced is a *guidance* failure that the
		prompt author resolves (D32).

	A kind that looks like a model limitation, such as a mistyped command, an action that nothing in the prompt
	asked for, or a step that the model skipped although the prompt states it, is *routing* or *guidance*, never *not
	guidance*: what the model sees where it makes that decision can still make the failure less likely (D58). It is a
	*test defect* only when the step lies outside the least work that the test's requirements need.

	An interim message belongs to the reply (D29). Whether a prompt can stop a harness from posting one is not yet
	known, but the prompt can shape its wording, so a failure in an interim message is *routing* or *guidance*, and the
	prompt author corrects the prompt so that every message of the reply complies.
2. **Make the smallest correction** that the evidence supports, in the prompt file that owns the decision (D30):
	- an instruction that a prompt file already states is corrected in that file, `AGENTS.md` and `CLAUDE.md` included;
	- a target that ships with CAT, such as CAT's own rules, skills and optimizer prompts, is corrected at its source
		location in its module, which mappings carry into trials ([§4.4](#44-trial-staging));
	- new guidance for any other target goes into a project rule when CAT is a trial plugin of the campaign's harness,
		meaning a trial plugin whose manifest states CAT's repository ([§4.4](#44-trial-staging)):
		an existing rule under `.cat/rules/` on the same topic first, otherwise a new rule in `.cat/rules/common/`, or in
		`.cat/rules/claude/` or `.cat/rules/codex/` when it depends on that harness. A rule whose guidance applies only
		while the agent works on some files has `paths` frontmatter that matches them, so it loads only for that work;
	- without CAT as a trial plugin, no project rule loads in trials or for the prompt's users, so new guidance goes into
		a prompt file other than `AGENTS.md` or `CLAUDE.md`, which load into every session, and into one of those only
		when it cannot otherwise reach the sessions that need it, such as the reference that loads a new file.

	Removing a contradiction or an ambiguity comes before adding
	emphasis. An edit must not contradict another instruction of the prompt system; the prompt author resolves any
	contradiction that its own edit or an earlier candidate's edit introduced. Capitals, "important" markers and repeated
	instructions are not corrections.
3. **Address every kind.** Each attempt corrects every *routing* and *guidance* kind it receives. No kind waits for a
	later round because it is rare, looks random or looks like a model limitation (D58). When the earlier attempts table
	shows that an attempt already targeted a kind, and the kind failed again, the attempt does not restate or
	strengthen that instruction: it explains why the instruction must be followed, by stating, where the model makes
	the decision, the consequence that violating it has for the result.
4. **Generalize deliberately.** For each change, name one analogous case that must take the same path and one
	dissimilar case, and word the change for the shared invariant. The dissimilar case is a contract test, so the
	trials measure it: an edit that broadens a requirement's trigger passes every test where the trigger is present and
	fails only where it is absent (D40). The prompt author prefers a test whose turns must not receive the new guidance.
	When every test of the contract applies the guidance, as in a contract of one test or of requirements that always
	apply, it names the test whose other assertions the edit is most likely to disturb, which may be the failing test
	itself. A contract with no test that must not receive the guidance is complete, so the lack of one never stops an
	edit, and CAT accepts any test of the contract (D40; end-to-end finding, 2026-11-16: in E7, E3 and E1 the prompt
	author withheld every edit because the single test of the contract could not be a "dissimilar" test, so each kind
	had no hunk and CAT rejected the attempt three times).
5. **Cite evidence.** The attempt carries a manifest:
	- every changed hunk lists the failing test cases that motivate it, together with its analogous case and the contract
		test that is its dissimilar case;
	- every kind lists its failing test cases, its classification and, when it is *routing* or *guidance*, the hunks that
		address it, or when it is a *test defect*, the test design rule or expected outcome at fault.

CAT rejects an attempt whose manifest omits a changed hunk, leaves a received failure out of every kind, leaves a
*routing* or *guidance* kind without a hunk or a *test defect* kind without the rule or outcome at fault, cites a test
case that is not among the failures it received, or names a dissimilar case that is not a test of the contract. A
rejected attempt contributes no candidate. Its evidence is retained, as for an inventory violation
([§4.6](#46-inventory-validation)). An attempt that classifies every kind as *test defect* or *not guidance* makes no
edit and produces no candidate. Its classifications appear in the round's diagnosis and in the report at a review
checkpoint.

**Test revision (user rulings, 2026-10-13).** For each prompt test with a *test defect* kind, CAT starts a test
revision: a contract author session that receives the confirmed contract, the user's goal, the prompt test, the kind
with its failing test cases and their evidence, and the prompt author's reasons. The session rewrites the prompt test's
directory in a draft directory that holds a copy of it, with the contract tools
([§6.1](#61-derivation-and-confirmation)), so that it keeps every test design rule of
[§6.3](#63-prompt-tests-and-test-cases) and proves the same requirements, or reports that the test is sound, with its
reasons. The user confirmed the requirements, and choosing how to test them is the contract author's work, so a revision
that keeps them needs no confirmation. CAT validates the revised contract as it validates a proposal
([§6.1](#61-derivation-and-confirmation)), refuses one whose requirements differ from the confirmed ones, gives the
revised prompt test new test cases in both parts, and reruns the guard pilot for it. The revised contract starts a new
lineage ([§7](#7-campaign-lifecycle)); a certification attempt that is running ends `not certified: stopped for test
revision`, and the certification index and the spent allowance carry on. The progress summary and the report show each
revision as a difference from the earlier scenario, with its reasons. A report that the test is sound returns the kind
to the next round, which classifies it as *routing* or *guidance*.

The workflow tunes the prompt system by itself and asks the user only when it cannot make progress. CAT pauses the
campaign for the user's choice, as for a conflict, when a test revision reports that no prompt test within the test
design rules can prove a requirement, or that correcting the failure needs a requirement to change. The choices are the
session's proposed requirement change, another change that the user describes, and stop; a chosen change becomes
revision feedback that needs confirmation like any other.

**Stalled development (user ruling, 2026-11-11).** CAT also pauses the campaign for the user's choice when development
stalls: 5 consecutive completed development rounds of a prompt test raise neither the working candidate's development
estimate in any of that test's development cells above the best value it had before those rounds, nor the number of
its development cells that meet the commit gate's count conditions. Stopping development spends no error budget, so
the pause cannot cause a wrong certification; it trades rounds that are unlikely to succeed for the user's decision. Unlike the plateau outcome that D53 removed, the pause ends nothing: development continues when the user chooses to, because later rounds can still fix failures with new evidence.
Before it pauses, CAT runs one race round (Racing candidates, below); the pause starts only if that race
ends with no winner, and a winner that raises an estimate or a count ends the stall. The pause schedules no new rounds
and lets in-flight work finish. The status shows, for each stalled test, each
cell's development estimate after each of those rounds. The choices are: continue for 5 more rounds before CAT asks
again; revise the contract with a change that the user describes, which becomes revision feedback; keep the best
proven candidate when the keep-improvement conditions hold ([§2.10](#210-keeping-a-proven-improvement)); and stop
without delivering. Rounds count again from the choice to continue.

A *conflict* report pauses the campaign for the user's choice: CAT schedules no new trials, and in-flight work
finishes. The choices are each offered resolution, with the recommended one marked, another resolution that the user
describes, and stop. A resolution becomes revision feedback; the revised proposal needs confirmation like any other,
and a confirmed revision starts a new lineage ([§7](#7-campaign-lifecycle)). A certification attempt that is running
when the user chooses a resolution ends `not certified: stopped for contract revision`. If the contract author cannot
derive the revision, the campaign keeps the resolution as the revision's feedback and pauses for the user's choice to
retry or stop ([§7](#7-campaign-lifecycle)).

CAT validates the attempt's file inventory, then runs the attempt on the triggering test cases twice each. Once one
triggering test case has an unfailed streak of 2 passes, CAT also runs the attempt on the lineage's regression set once
each (user ruling, 2026-10-27), so an attempt that fails every triggering test case is rejected without any regression
replay. The regression set is every development test case that failed in a representative development trial of any
earlier candidate. These **promotion replays** are targeted and never counted. An attempt **fixes** a triggering test
case when every one of its replays there passes and so long a streak would be unlikely for the working candidate (user
ruling, 2026-10-02). The working candidate's record on the test case is its representative failure there, its diagnostic
reruns and any other outcome it has on the same test case; with `s` passes in `n` such outcomes, its smoothed pass rate
is `p = (s + 1) / (n + 2)`. A streak of `k` passes is unlikely when `p^k < 0.10`. Each triggering test case starts with
2 replays; while every replay so far passes and the streak is not yet unlikely, CAT adds one replay, with no upper limit
(user ruling, 2026-10-20). Since `p` is below 1, a streak that keeps passing always becomes unlikely; a failing replay
means the test case is not fixed. For example, a working candidate that passed 0 of 4 outcomes on a test case (`p` ≈
0.17) needs 2 passes, one that passed 1 of 4 (`p` ≈ 0.33) needs 3, one that passed 2 of 4 (`p` = 0.5) needs 4, one that
passed 3 of 4 (`p` ≈ 0.67) needs 6, and one that passed 39 of 41 (`p` ≈ 0.93) needs 32. CAT **promotes** the attempt to
working candidate when it fixes at least one triggering test case and passes the regression check below (user ruling,
2026-10-02; regression check revised 2026-10-27). An attempt that fixes some triggering test cases but not others is
therefore promoted, and the test cases it leaves failing return through the next round. Promotion makes the attempt the
next working candidate only; certification still requires the commit gate. The new working candidate's outcome on each
regression test case is the attempt's latest replay there.

**Regression check (user ruling, 2026-10-27).** CAT groups an attempt's regression replays by prompt test and judges
each group on its own. In a group, `f` is the attempt's failed regression replays and `m` its judged regression replays;
`s` and `n` are the working candidate's passes and outcomes on the same test cases, counting its latest recorded outcome
on each, its reference replays and its paired replays, and `p = (s + 1) / (n + 2)` as above. The group **regresses**
when the probability of at least `f` failures in `m` replays at failure rate `1 − p` is below 5%, computed exactly with
integers. The check looks at the end of the first pass and then after every 5 paired replays in the group, up to 15: at
most 4 looks. A group with no failed replay after the first pass passes at once. When a look neither passes the group
nor finds a regression, CAT plans 5 more **paired replays**: 5 replays of the attempt in that group, cycling through the
group's regression test cases in regression replay order starting with those the attempt failed, each paired with one
replay of the working candidate on the same test case. A group that has not regressed at the look after 15 paired
replays passes. The attempt is rejected as soon as any group regresses and passes the check once every group has passed.
Paired replays are targeted and never counted, and the working candidate's paired replays are recorded with their own
role so that they are never taken for representative evidence. In simulation at a 93% working pass rate, the check
rejects an equally good edit about 2.4% of the time per prompt test and an edit at 80% about 38% of the time. The former
rule, which rejected an attempt on any failed regression replay where the working candidate's single outcome passed,
rejected an equally good edit about 59% of the time over the 21 regression replays of a live Codex campaign, where 258
of 398 rejected attempts had fixed a triggering test case.

**Revert.** A promoted candidate that does clearly worse than its predecessor is withdrawn (user ruling, 2026-10-02).
While a promoted candidate has not been edited, CAT checks each cell that the promoting round addressed after every
adopted representative outcome there. When the candidate's development 95% Wilson upper bound in that cell falls below
the predecessor's development 95% Wilson lower bound in the same cell, so that the two intervals do not overlap, CAT
reverts (user ruling, 2026-10-14): the predecessor becomes the working candidate again with its retained counts, the
withdrawn candidate's outcomes stay available for diagnosis, and the round that promoted it counts as having produced no
promotable attempt. The check runs before edit-or-continue, so a revert replaces an edit. Comparing with the
predecessor's observed pass rate instead withdrew a candidate as good as its predecessor 25–36% of the time, because
that rate carries the predecessor's own sampling error; with non-overlapping intervals and a predecessor of 50 trials,
2–6% of the time. A candidate at 70% against a predecessor at 90% is then withdrawn within 50 trials 58% of the time
rather than 99%. A predecessor with no representative outcome in the cell gives no basis and is never reverted to there.
A revert makes the next round a race round (Racing candidates, below). A revert goes back one promotion: the restored predecessor is not checked against its own predecessor, because its check
ended when it was edited (user ruling, 2026-10-02). The working candidate's result on a test case is its latest outcome
there. When it has none, the promotion replays also run the working candidate on that test case once, at the same time
as the attempt's regression replays.

**Several attempts while the candidate is weak.** While the working candidate is weak, a round's prompt author attempts
run independently and at the same time (user ruling, 2026-10-01). The candidate is weak when, in any development cell of
a prompt test the round addresses, its development estimate (the exploratory 95% Wilson lower bound) is below 80%, or it
has no development outcome there. A weak round makes 3 attempts for each failing prompt test; otherwise it makes each
prompt test's attempts one at a time. Each attempt receives the same evidence and runs through the same promotion
replays. An attempt is retained as soon as its decision is a rejection (user ruling, 2026-10-27): CAT plans no more
replays for it and cancels its queued replays that have not started. Replays already running finish and are recorded,
but cannot change the decision. A working-candidate reference replay that another attempt of the round still needs keeps
running. The round selects its winner only after every attempt is decided. Among the attempts that the promotion rule
accepts, the winner has the most passing triggering replays and first-pass regression replays; its paired replays are
excluded (user ruling, 2026-10-27) because only an attempt that failed a regression replay receives them, starting with
the test cases it failed, so counting them would favour that attempt. Accepted attempts that tie on that score for the
lead, or that classify one failing kind differently, race instead of being separated by size (see Racing candidates
below), whose last tie-break is the attempt that changes fewer lines, then the earlier attempt. Only the winner, or the
race's winner, goes through the minimality pass and can become the working candidate; the others are retained with their
evidence. The status records each attempt's promotion results, the replays it actually ran, paired replays included, and
whether it was rejected early, so the benefit of several attempts can be measured. All of these replays are targeted and
never counted.

**Approaches.** Each cell's attempts in one round follow different approaches. Before reserving any attempt for
that cell, CAT starts one short ranking session under the role profile. It receives the prompt authors' failure
records without their evidence sections, the compact earlier-attempt table, every approach's name and full instruction,
and each approach's promotion and attempt counts in this campaign and cell. It returns every approach exactly once,
from most to least likely to fix the failures, with a one-sentence reason and ascending fit groups that may tie
(user ruling, 2026-10-27).

CAT rejects incomplete, duplicate, unknown or otherwise schema-invalid rankings. Within each adjacent equal-fit group,
CAT sorts by the exact share of the cell's earlier attempts with that approach whose result was promoted, best first;
untried approaches follow positive shares and precede zero shares. Equal promotion records retain the session's order.
The round's attempts take the resulting order without repeats. Each new round ranks all approaches again from its own
evidence; it does not continue a successful ranking from an earlier round.

A failed ranking is retried with unchanged input up to three times, like triage. Rate limits and refusals wait for the
shared admission hold without consuming a retry. After three failures, CAT freezes declaration-order rotation for that
round and cell, continuing its earlier-attempt count and wrapping after the last approach. Ranking failures never
consume the prompt author failure allowance or stop the campaign. The round stores its frozen order and reasons before
reservation; each reservation also retains its approach and the order's origin for status after the round ends.
A resumed driver uses the saved order. Status names each attempt's approach and whether its round and cell used ranking,
fallback, or a saved declaration-order policy.

The available approaches are:

1. Correct the instruction where it is stated: edit the file that states the instruction the failing replies violated
	or misapplied, including `AGENTS.md` or `CLAUDE.md`.
2. Rewrite rather than add: reword, merge or remove existing instructions, adding new text only where no existing
	instruction covers the failing case.
3. Add the missing guidance where the failing sessions make the decision, in an existing or new file.
4. Remove what the failing replies copied: when they reproduce an example, a sample command or an action that a
	prohibition names, delete that text or make it general rather than adding an instruction against it.
5. Explain the consequence where the decision is made: beside the instruction the failing replies broke, state what the
	agent loses or breaks when it does not follow it, rather than repeating the instruction or adding emphasis.
6. Offer one form of each action: where the instructions show several ways to perform the action that the failing
	replies got wrong, keep the form that the passing replies follow and remove the others.
7. Put text to be copied last on its line: when the failing replies miscopy a command, path or value, place it at the
	end of its line with nothing after it.
8. Define before use and keep definitions in agreement: state each term, path or placeholder that the failing replies
	misread before its first use, and make every statement of it agree rather than removing the ones that already
	agree.
9. Give the exact text rather than how to build it: when the failing replies assemble a command, path or value
	wrongly, state the finished command, path or value instead of the parts or steps that produce it.

10. State how instructions combine: where two instructions that do not contradict each other apply in the same turn
	and the failing replies followed only one, state at the point where they meet which one wins, or in what order
	to apply both. An actual contradiction remains a `conflict` kind.
11. Fix the trigger rather than the instruction: when failing sessions never loaded or applied an instruction that
	would have been correct, reword its loading or selection condition to match what the agent sees. Editing the
	instruction's own content remains `CORRECT_INSTRUCTION`.

CAT counts each distinct earlier attempt with a retained manifest or promotion result once, including a rejected
manifest and an attempt that produced no candidate. Format 44 upgrades version-43 campaigns when read: their existing
rounds keep the original nine-approach declaration-order rotation, including its earlier-attempt count; their next new
round ranks all eleven approaches. Retained trial records also load from version 43. Format 45 upgrades version-44
campaigns when read: an attempt in progress is decided by the regression check from the outcomes it already has and
plans paired replays only where a group needs them, and completed attempts and rounds keep their recorded decisions.
Format 48 names an attempt's promotion replays `replays` and the minimality pass's last accepted ones
`accepted_replays`, and the roles of paired replays `paired_regression` and `paired_working` (user ruling, 2026-11-20);
it upgrades campaigns and trial records of versions 43 to 47 when read by renaming their `runs`, `accepted_runs`,
`regression_rerun` and `working_rerun`. No campaign restart is required.

**Minimality pass.** Before a promoted attempt becomes the working candidate, CAT removes the parts of it that the
evidence does not need. It divides the attempt's changed hunks into groups and reduces them by delta debugging:

1. Start with two groups.
2. For each group, revert that group's hunks to the working candidate's text.
3. Run the reduced attempt through the same promotion replays, extended as above, with its regression replays from the
	start rather than after a triggering streak. It passes when it fixes every triggering test case that the attempt
	it reduces fixed and passes the regression check, paired replays included.
4. When a reduced attempt passes, it replaces the attempt and the reduction continues from it. Otherwise, split the
	groups more finely, down to single hunks.

The pass ends when no single remaining hunk can be removed. These replays are targeted diagnostics: they never enter
representative or formal counts and never consume allowance. Removing a hunk can only drop text the prompt author added
or changed, so the result stays inside the attempt's editable files. The minimal attempt is the one CAT promotes. A promoted
working candidate then receives representative trials from zero.

For `h` hunks, the pass needs at most a number of reductions that grows with the square of `h`, and usually far
fewer. Each reduction repeats the promotion replays. Because the promotion rule samples each triggering test case at
most 4 times, a needed hunk can be removed by chance. The representative trials that follow catch that, as they catch
any other weak candidate.

**Racing candidates (user ruling, 2026-11-12: racing with confidence-bound dropping).** Choosing one attempt by a few
targeted replays is noisy exactly when the candidate is stuck: the promotion replays sample a triggering test case at
most a handful of times, so two attempts that both look fixed, or a promoted attempt that a revert withdraws, say little
about which edit is better. A **race** lets every accepted attempt of a round collect representative development trials
in parallel and drops attempts by confidence bounds until one is left, instead of letting the targeted replays choose.

**When a race runs.** A race runs in three cases. (1) The previous candidate was rejected against its parent: the round
after a revert is a race round. (2) The prompt authors cannot settle on one diagnosis: a round's promotion rule accepts 2
or more attempts and either they tie on the winner score above or they classify the same failing test case's kind
differently (one calls it *routing*, another *guidance*, step 1 of Candidate generation and promotion): the tied
attempts race, or all accepted attempts when they disagree, and no tie-break or targeted score picks one. (3) Development has stalled: the round that
precedes a stalled-development pause is a race round.

A race round makes 3 prompt author attempts for each failing prompt test, which is the ruling's 2 to 3 alternatives
with the third as margin, or up to 6 when every assertion of that test is decided by a built-in tool
([§6.4](#64-judge)), because such a trial starts no judge and, when its assertions settle before its last turn, ends
early ([§3.2](#32-logical-trials)), so it costs little. The ruling has the author write the alternatives, each from a
different diagnosis. CAT draws them instead from independent attempts, each following a different approach in
ranking order exactly as in a weak round, because an approach is a hypothesis about why the instruction failed and where
to correct it: the same promotion replays, regression check and early rejection apply, and no new author protocol
exists. One session that wrote several alternatives would share its own bias across them, while one attempt is one
overlay and one candidate. In the round after a revert, the accepted attempts of the withdrawn candidate's round that
did not win also race, since they edit the same predecessor and need no new authoring. An attempt that broadens a
requirement's trigger still has to pass its dissimilar-case check and the regression check before it races.

**Racers.** Each accepted attempt becomes a **racer**, a development series of its own snapshot with its own counts and
window ([§3.3](#33-allocation-and-concurrency)). The working candidate, the predecessor, stops sampling while the
race lasts and keeps its counts. A racer is not committed and cannot be certified, and neither can the working candidate
during the race, so the commit gate cannot pass. The racers' windows sum to at most the campaign ceiling; when there are
more racers than the ceiling allows at 1 each, the racer with the fewest outcomes is admitted first, which keeps the
prefixes level. A racer's trials are representative development trials of its own snapshot and use none of the
allowance, because development consumes none. In each development cell of the failing prompt tests, the k-th trial of
every racer runs the same draw from the cell's development stream, so racers meet the same test cases and variable
values at the same position and differ only in the prompt. Draws stay independent of candidate identity and outcomes
([§6.3](#63-prompt-tests-and-test-cases)). Edit-or-continue and fail-fast are suspended for racers: an adopted failure
changes a racer's counts and its window as in [§3.3](#33-allocation-and-concurrency) and edits nothing.

**Dropping rule.** The bounds are exploratory 95% Wilson bounds, as for the revert rule; they are labelled
`development estimate` and `not certified`. A comparison of two series uses the first `m` adopted outcomes of each in
the cell, where `m` is the smaller of the two adopted counts, so completion order cannot change a decision (G4). A
racer B is dropped when:

1. in some development cell of the failing prompt tests, another racer A's lower bound exceeds B's upper bound, and in
	no cell of those prompt tests B's lower bound exceeds A's upper bound; or
2. in some such cell, B's upper bound falls below the working candidate's retained lower bound. The comparison with the
	predecessor is the revert rule's, applied to a racer before it is ever promoted. A cell where the working candidate
	has no representative outcome gives no basis there, and neither does a cell where a racer has none.

A dropped racer samples no more and its evidence stays available for diagnosis. The race ends in one of three ways:

- one racer remains, and it wins;
- every racer is dropped, and the race ends with no winner: the working candidate stays, and the round counts as having
	produced no promotable attempt;
- every development cell of the failing prompt tests holds at least 100 representative outcomes for each remaining
	racer and no further racer can be dropped, and the winner is the racer with the fewest failed outcomes over those
	cells, then the one that changes fewer lines, then the earlier attempt. 100 is the commit gate's minimum count, so
	the winner's trials already count toward the gate.

**After the race.** The winner goes through the minimality pass and becomes the working candidate. It keeps its race
counts only when the pass leaves its snapshot unchanged; a pass that removes a hunk makes a new snapshot, which starts
from zero as any promoted candidate does. The revert check applies to the winner as to any promoted candidate, against
the predecessor's retained counts. The remaining attempts are retained with their evidence. Certification, the commit
gate and claims are unchanged, and no development outcome of a racer counts as evidence ([§2.10](#210-keeping-a-proven-improvement), Certification evidence only). The status shows each racer's attempt, approach, counts per cell, the bounds that dropped
it and the comparison's `m`.

**Review checkpoint.** At 200 representative trials in a development cell for an unchanged candidate with that cell
still unresolved, CAT stops scheduling that cell. When no test revision has examined the cell's prompt test since the
test last changed, CAT first starts one with the cell's failure kinds; if it revises the test, the cell continues under
the new lineage instead of stopping. Otherwise CAT shows the evidence and offers more evidence, targeted optimization,
or stopping. An authorized extension names its next review point.

**Rounds.** In a development round, every currently failing prompt test receives a bounded diagnosis and up to 2 prompt
author attempts made one at a time, or 3 concurrent attempts while the working candidate is weak, or the race round's
attempts in the cases above. A round that promotes
a stronger candidate still short of the commit gate starts the next round automatically. A complete round that produced
no promotable attempt keeps the working candidate and resumes its representative trials; a later failure makes it edit
again under edit-or-continue, so each new round has new failure evidence. Development ends only when the candidate
passes the commit gate and is committed, when a cell reaches its review checkpoint, or when the user stops (user
rulings, 2026-10-05 and 2026-10-06). Failing to prove an attempt better never ends it, and neither do elapsed time or
tokens.

Development estimates use exploratory 95% Wilson intervals. They are labelled `development estimate` and
`not certified`, and they are never presented as simultaneous guarantees.

### 2.8 Decision table

Formal decisions, per certification attempt:

| Formal evidence | Comparison with incumbent | Action |
|---|---|---|
| A cell is clearly below | Any | End the attempt `not certified: below minimum`, retain all evidence, and return to development automatically with each formal failure's cell, prompt test, failed assertions and behavior as diagnostic input, after reproducing each failure group in development ([§6.3](#63-prompt-tests-and-test-cases)). |
| An assertion is below control | Any | End the attempt `not certified: below control` and return to development automatically with the cell, the assertion and its candidate and control pass rates. |
| An assertion is below incumbent | Any | End the attempt `not certified: below incumbent` and return to development automatically with the cell, the assertion and its candidate and incumbent pass rates. |
| A cell reached its cap undecided, or is out of reach | Any | End the attempt `not certified: inconclusive` and return to development automatically, after reproducing each failure group in development ([§6.3](#63-prompt-tests-and-test-cases)). |
| Every cell certified | No cell proven worse | `certified`. Every deficient cell is improved by construction. Deliver automatically ([§4.7](#47-delivery)). |
| Every cell certified | Some cell proven worse | `certified`, but retain the incumbent by default. Delivery requires the user to explicitly accept the regression trade-off. |

When a certification attempt ends `not certified` and its evidence meets the keep-improvement conditions, CAT pauses
instead of returning to development automatically. [§2.10](#210-keeping-a-proven-improvement) states that pause and
every later offer of `keep improvement`.

The user can stop at any point. When the user stops, at a review checkpoint, or when certification is unavailable,
CAT offers `accept without certification` if the working candidate is not the incumbent. `keep improvement` and
`accept without certification` are separate explicit choices and never the default. CAT labels the merged result
`improved, not certified` or `not certified` respectively. Certification status and delivery status are always
reported separately.

### 2.9 Four outputs

Both phases display these outputs from the same observations, with unavailable values shown along with their reasons:

| Output | Presentation |
|---|---|
| Estimated pass rate | Candidate passes/trials and rate per cell, under the frozen decision procedure, and each assertion's rate. |
| Improvement over the incumbent | Candidate minus incumbent, in percentage points per cell, with the incumbent's identity, counts, deficiency status and the difference interval. A certification attempt also shows `proven better`, `proven worse` or `undecided` at `β_i / K`. |
| Comparison with the minimum pass rate | Certification attempt: for each cell, each part of claim (a) with its rate, bound and status: the minimum-pass-rate part `certified`, `clearly below` or `undecided`, and each assertion's control comparison `passed`, `below control`, `undecided`, `not run` or, when `p_min ≥ 0.95`, `implied by the minimum pass rate`, with the candidate's and the control's rates, and its incumbent comparison `passed`, `below incumbent`, `undecided`, `not run` or `implied by the minimum pass rate`, with the candidate's and the incumbent's rates; then the cell's `certified`, `clearly below`, `below control`, `below incumbent` or `inconclusive`, with `α_i`. Development phase: the commit-gate assessment and always `not certified`. |
| Error bars | Method, level or exploratory status, sample size and endpoints. The one-sided certification bound is kept visibly distinct from descriptive two-sided intervals. |

Allocation counts are shown apart from the benchmark weights. A pooled adaptive pass fraction is never presented as
the future pass rate. Error bars do not cover unknown usage frequencies or missing scenarios.

### 2.10 Keeping a proven improvement

When reaching the minimum pass rate proves too costly, the user can keep a candidate that is proven better than the
incumbent and stop optimizing. The result is labelled `improved, not certified`.

**Certification evidence only.** Only a certification attempt's trials can prove an improvement. Its trials answer two
questions at once: whether each cell exceeds the minimum pass rate, and whether it beats the incumbent. A candidate's
improvement is therefore known only after it passes the commit gate and is committed. Development results cannot be
reused for it: the candidate was selected because its development results looked best, so testing those same results
afterwards overstates it. The claim uses only the adopted outcomes of one certification attempt.

**Conditions.** One certification attempt under the current contract must show all of the following:

- at least one cell is proven better ([§2.3](#23-sequential-tests));
- no cell is proven worse;
- every other cell was certified or has at least 100 adopted outcomes in that attempt.

The last condition is the regression check: a cell is kept only after enough formal trials to reveal a large
regression. A cell that the attempt left with only a few outcomes, because another cell ended the attempt early, has
not had that check. Attempts under an earlier contract are historical ([§7](#7-campaign-lifecycle))
and do not qualify.

**Best candidate so far.** CAT retains every qualifying attempt, so a proven candidate stays available after the user
chooses `optimize further`, in case later candidates fail. CAT ranks qualifying attempts only against attempts under the
same measurement identity ([§5](#5-measurement-identity-and-applicability)). Within one identity, the best attempt is
the one whose weakest cell has the highest 95% Wilson lower bound on its formal pass rate. Ties go to more cells proven
better, then to the more recent attempt. The ranking is descriptive and does not prove the offered
candidate better than the other qualifying ones. Every qualifying candidate's own improvement claim remains valid,
because the joint budget covers the claims of all attempts at once ([§2.2](#22-joint-error-budget)).

**Earlier measurement identities.** An attempt under an earlier measurement identity of the current contract still
qualifies, but its claim describes the conditions it was measured under, so its result is historical. Results under
different identities are not comparable, so CAT never ranks them against each other or calls one better. CAT offers
the best attempt of each identity as its own choice: the current identity first, then each earlier one, labelled
historical and naming each condition that differs from the current identity.

**When CAT offers it.** When a certification attempt ends without certification and its evidence meets the conditions,
CAT pauses instead of returning to development ([§2.8](#28-decision-table)). It offers `keep improvement`,
`optimize further` or `stop`, so the user decides whether more optimization is worth its cost. At a later review
checkpoint, stop or other uncertified outcome, CAT offers `keep improvement` again whenever any attempt
qualifies. `keep improvement` delivers the candidate the user chose from those offers and ends optimization.

**Report.** Each cell shows its difference interval. A cell that is not proven better might still be slightly
worse within that interval, and the report says so. Keeping an improvement is always an explicit user choice. It never
happens automatically and never produces a `certified` label. Delivery follows [§4.7](#47-delivery) for the frozen
snapshot of the chosen attempt.

## 3. Execution

### 3.1 Nested sessions

CAT runs six kinds of work in nested sessions, each started through its assigned harness's existing runner
(`ClaudeRunner` or `CodexRunner`) in a fresh isolated session folder. Trial and judge sessions use the cell's harness.
The campaign's starting harness handles contract authoring, prompt authoring, triage and approach ranking.

| Role | Input | Output |
|---|---|---|
| Contract author | Read-only prompt system, the prompt tests already in it, user feedback and the latest guard pilot results; after a failed attempt, each failed prompt test with its development test cases only, its formal failures' cells, failed assertions and behaviors, and the reproduction counts of the test cases it tried | Complete contract proposal in a strict schema, including every prompt test it creates or edits and every test case's values and expected outcome; after a failed attempt, new development test cases for each failed test ([§6.3](#63-prompt-tests-and-test-cases)) |
| Trial agent | Staged candidate project or control source with the test case's workspace files, the assigned turn sequence and its cell's trial profile | Transcript, the reply to each turn, project effects |
| Judge | Frozen rubric, the test case, that trial's evidence section and the assertions it decides | `pass` or `fail` with rationale per assertion, in a strict schema |
| Assertion reviewer | Under the judge's role profile, one prompt test's assertions with their tools, and each judged assertion's evidence scope and requirement | For each judged assertion, whether its evidence scope or its split draws one of the three findings, with rationales, in a strict schema ([§6.3](#63-prompt-tests-and-test-cases), assertion examples) |
| Triage | A failed development trial's test case, reply, evidence section, built-in tool results and failure record | `blocking` or `self-recovering` with rationale, in a strict schema ([§2.7](#27-development-commit-gate-and-edit-or-continue)) |
| Approach ranker | The cell’s failure records without evidence sections, compact earlier-attempt table, every approach’s name and full instruction, and per-approach promotion counts | Every approach exactly once in fit order, with fit groups and one-sentence reasons, in a strict schema |
| Prompt author | Copy of the working candidate and the failure evidence, including each failing trial's evidence section | Edited prompt files in its copy, and the evidence manifest ([§2.7](#27-development-commit-gate-and-edit-or-continue)) |

When a nested Codex session supplies a parent thread, startup must reconstruct its required multi-agent state from
the included lineage before starting the child. Missing or unreadable required records, malformed included records,
unsupported present state and unfinished included records refuse startup with the affected thread and source
location. Standalone operation and a fully readable lineage that omits this optional state retain ordinary defaults.
Partial history retrieval remains a separate operation and does not establish successful required reconstruction.

CAT's preflight distinguishes absent optional configuration from present invalid configuration. Missing hook, MCP or
harness configuration may use defaults; present unreadable, nonregular or malformed configuration reports its path
and parser location when available and prevents session admission. This is CAT's preflight policy, including where
a native harness mode would skip an invalid file.

Each trial runs on its cell's harness under its trial profile ([§6.6](#66-trial-profiles)). The judge runs on that same
harness. The contract author, triage, approach ranker and prompt author run on the starting harness. Each of these
roles uses its harness's **role profile**, the model and effort bound by the `optimize-xhigh` agent definition. During
development, a judge may use a cheaper profile qualified against that harness's frozen judge. Every judgment that
enters a claim uses the frozen profile for its cell.

**Reusable session slots (user rulings, 2026-11-12):** every nested session that the optimizer starts, in every role,
runs in a **slot**: one of a fixed set of session folders, one per session that may run at once, at paths that stay the
same for the campaign's life. A slot holds the session's isolated home and harness configuration directory and its
project, exactly as a fresh session folder would. Before a session takes a slot, CAT empties it and builds the session's
folder in it from nothing, so no file of an earlier session remains; it does so only after every process of the slot's
previous session has ended, and a session holds its slot exclusively until then. Slots live where the harness runs,
never in the driver's results folders, which hold only results copies: in the request server's directory for a session
that the host session's request server serves, and in the requesting nested session's folder for the sessions that a
nested session requests, so a slot's home, which may hold copies of login files (D162, D163), stays out of the sandboxed
driver's reach. Each request names whether its session belongs to the held-out part; held-out sessions take slots of
their own, so the read denial between the parts is unchanged. A request waits for a free slot, and the slot count is the
server's or nested session's concurrency limit. A nested session's results are copied out of its slot to the driver's
results location before the slot is emptied, as today, and every record reads those copies (refinement after
implementation, 2026-11-12). Each copy is named by the ID that the harness gave its session, Claude's `session_id` from
its `init` event or Codex's thread ID from its `thread/start` response, since slot names repeat; the runner's records
carry no ID of their own, and a session whose harness reported no ID has no copy (user ruling, 2026-11-19). A slot is
not handed on while a process that its previous nested session recorded, the runner or the harness, is alive; the runner
already ends the rest of the nested session's process tree. A session folder without its `session.json` records no
process and does not keep its slot (user ruling, 2026-11-18). A slot whose nested session was interrupted is
**retained**: the session keeps its project copy, home, harness session and `session.json` for a resume, and slot reuse
passes it over until the session is resumed to its end, discarded, or deleted with the directory that holds the slot
("Resuming a nested session" in [§8](#8-skill-and-command-interface)). A retained slot runs no process and does not
count toward the concurrency limit, so a new session takes the lowest free slot number that holds no retained session,
which may exceed the limit (user rulings, 2026-11-19).

The reason is the harnesses' prompt caches. Both harnesses put paths of the session's home, configuration directory
and project into the instructions they send before the conversation. In a Claude session the memory path sits in the
system prompt behind the shared prefix (11,663 tokens in an E1 campaign), so a fresh home per session made every
session write that block again; in a slot the path repeats, and a session reads about 2,000 more tokens from what the
slot's previous session of the same model cached (measured per model request, 2026-11-12). The larger per-session
block that follows the request (sandbox lists, environment, deferred tools, skills) cannot be shared between sessions,
because the request comes before it. Codex sessions reused about 10,000 of 15,000 to 19,000 tokens before slots and
have not been measured in slots. For trials the content that the harness sends is otherwise unchanged: CAT adds no
option that moves or removes parts of the system prompt and appends nothing to it. Claude judge sessions, which are
not measured, are offered only Read, Grep and Glob and run without a sandbox: they have no command or writing tool to
confine. Their permission rules retain the session's read denials and deny every MCP tool. Claude trials remain
sandboxed; both roles use a 5-minute prompt cache (user rulings, 2026-11-12). Codex judges retain the runner's sandbox
and read-only evidence profile. Paths are not part of any measurement identity, and every trial, of the
baseline, the control and every candidate, runs in a slot, so comparisons stay fair. The slots work the same on every platform;
they need no mount namespace or other facility of one operating system.

Trial sessions run as the prompt system's users run it: a trial installs the trial plugins that the campaign
configuration lists for the campaign's harness, and no other plugin, together with the project's own files
([§4.4](#44-trial-staging)). A trial runs with CAT only when the configuration lists CAT. The contract author,
judge, triage, approach ranker and prompt author sessions run without CAT's plugin, so no CAT session rules, hooks or path triggers reach
them, and neither do the user's or the project's rules. Each one's brief carries the complete text of the rules its role
applies instead, read from the installed CAT artifact: the prompt author receives the clear-writing, failure-prevention,
contract-design, rule-organization, prompt-file-dependencies and prompt-file-references rules; the contract author
receives the contract-design rule; the judge, triage and approach ranker receive none, because their prompts and schemas define their
decisions. A delivered rule's lazy-load directives name the installed artifact's files. Delivering the rules in the
brief removes the role's lazy reads, which Codex truncates and the model then repeats (H33).

A trial needs a judge session only for the assertions that no built-in tool decides, and one for each evidence scope
that such an assertion declares, so a test with judged assertions of both scopes needs two. When a built-in tool decides
every assertion, CAT records the outcome without starting a judge ([§6.4](#64-judge)). A built-in tool that fails under
`on_tool_failure: fail` fails its own assertion and no other: the judge still decides every assertion that no tool
decided, in every trial of every purpose (user ruling, 2026-11-16). Every
trial runs as one invocation of the harness for its whole turn sequence.

A judge or contract author output that does not match its schema is an infrastructure failure, after the contract
author's one correction turn ([§6.1](#61-derivation-and-confirmation)). A contract author, judge, triage or prompt author
session that reaches its time limit is stopped and is an infrastructure failure whose message names the session and
the limit; a trial's time limit is behaviour unless the provider produced no output ([§3.2](#32-logical-trials)).
A triage output that does not match its schema reruns the triage, and a third failure makes the failure blocking
([§2.7](#27-development-commit-gate-and-edit-or-continue)). The output is the final response when that response is
exactly one JSON object, either bare or alone inside one Markdown code fence; any other response is invalid (Claude
fences its JSON, H23). Candidate and trial content cannot change the judge's rubric, schema or
authority. Every nested session is counted against the campaign ceiling and the shared harness capacity
([§3.6](#36-shared-harness-capacity)).

Prompt authors may see development test cases and outcomes, and the formal outcomes of attempts that have ended. They
never see the test cases of a certification attempt in progress.

The host agent that runs the `prompt-optimizer` skill does not prompt author, judge or derive. It presents proposals,
choices and progress, and relays the user's answers. Deterministic decisions stay in the Java driver.

### 3.2 Logical trials

A **logical trial** is one assigned test case for one snapshot: a cell, a prompt test, a test case and a complete
prewritten turn sequence. It has one sequence number per cell, purpose and snapshot. Its record moves
through `assigned → running → judged`, and adopted or reconciled states, as follows:

- The assignment record is persisted before any session starts. It holds:
	- the cell, the prompt test and the test case: its values, with each generated value's generator, version, seed and
		parameters, and its expected outcome;
	- the draw stream and position;
	- the complete turn sequence;
	- the snapshot and its purpose (development, targeted, baseline, pilot, certification attempt `i`, or control trial
		of attempt `i` with the candidate formal trial it pairs with);
	- the allocation decision with the evidence revision it used (the number of the campaign's adopted outcomes when CAT
		decided), and the assignment time.
	The judged outcome, the judge identity and every infrastructure attempt are added later. The record establishes
	ordering and guards against selecting favourable test cases; it does not claim the execution is reproducible.
- Each logical trial starts one fresh root session, and every turn of a multi-turn test runs in that session. A turn
	ends when the root session has replied and none of its background child tasks is still running. In Claude, the reply
	to a turn can arrive before background children finish; their completion notices and the follow-up reply belong to
	the same turn (H17). A child can also finish during the root's last model call: the task list is then empty when the
	root replies, yet the CLI still starts a follow-up. Claude reports when its main loop has nothing left to do, and that
	report already accounts for completion notices the root has not read (H25). So a Claude turn ends when Claude reports
	itself idle while its latest task list is empty. Neither a root reply nor a task-list change ends a turn by itself:
	Claude can be idle while a child's own background command runs, and a finished child can restart to handle it. The
	runner sets no time limit of its own on that wait; the test's time limit or an interrupt bounds it. A Claude that
	does not report its state fails the turn at its first `init`, naming its version, because the stream alone cannot
	tell when a completion notice reaches the root (H24). While a turn produces no output, the runner tells its caller
	every 30 seconds that the turn is still running.
	**Exception: a runner conversation (user ruling, 2026-11-16).** In a runner conversation, where the asking session
	plays the user ([§8](#8-skill-and-command-interface): `--conversation`), a Claude turn ends as soon as the turn has
	replied to the user message and Claude reports `idle`, whatever background work is still listed: the root's own
	commands, its child agents and their commands. A user message written while Claude works is queued by Claude and
	answered once the work that is running allows it (H41), nothing in a conversation is scored per turn, and a real
	user can type at idle, so waiting for the task list to empty only holds the turn open: in the end-to-end runs of E2,
	E3 and E5 on Claude, the second turn stayed open 40 to 50 minutes because `run --background` kept its driver listed.
	A follow-up reply that a completion notice starts after the turn has ended is reported as a late follow-up of the
	earlier turn, as in a trial. A trial, and any other use of a runner that is not a conversation, keeps the rule
	above, because each turn's reply is judged and must be whole. Codex needs no exception: its turn already ends while a
	background command runs.
- **Early end (user ruling, 2026-11-12).** After each completed turn, CAT evaluates every assertion on the record so far.
	An assertion is **settled** when no later turn can change its verdict. A trial ends early, and CAT stops its session
	between turns, when every assertion is settled and turns remain. The unit is the turn: CAT does not end a turn that is
	running, because a partial turn would need a partial record and the Codex runner refused a mid-turn interrupt (H19). An
	assertion is settled as follows, where "examined" means the replies the tool examines ([§6.4](#64-judge)):
	- a reply tool, `exact-text`, `forbidden-text`, `pattern` or `count`, with `turn=<n>` is settled when turn `n` is
		complete, with either verdict. Without `turn=` it examines every turn: a completed turn's reply that violates the
		tool settles a failure (for `count`, matches above the maximum), and a pass settles only when the last turn is
		complete;
	- `tool-used` is settled as passed at the first matching call, and as failed only at the trial's end; `tool-unused` and
		`no-tool-call` are settled as failed at the first matching call, and as passed only at the end;
	- `read-in-full` is settled as passed when every line has appeared, and `read-at-most` as failed when the percentage
		is exceeded, each other verdict only at the end;
	- `file-exists`, `file-absent`, `file-content`, `exit-status` and `changed-only` read the end state and are settled
		only at the trial's end, since a later turn can create, change or remove a file or run another command;
	- `check-program` runs only after the trial has ended, so it is settled only at the end;
	- an assertion the judge decides, whether it has no tool or its tool failed under `on_tool_failure: judge`, is settled
		only at the end, because the judge reads the whole record. A contract author who wants early end therefore gives
		every assertion a tool and scopes reply tools to a turn where the requirement is about one turn.
	A settled verdict is the one the finished trial would record, so no verdict changes, and a trial with a failed
	assertion keeps running while any other assertion is unsettled, because the per-assertion rates that the control and
	incumbent comparisons use need every verdict. Early end applies equally to development, formal, control, incumbent,
	baseline and pilot trials. The trial record lists each turn that did not run as "not run" and notes "ended after turn
	`k` of `n`, every assertion settled" with the turn at which each assertion settled; a prompt author's or triage's
	evidence shows that note, so nobody reads a missing turn as a failure. CAT's own stop is not an infrastructure attempt
	and is not an interruption. The status shows the share of completed trials that ended early.
	Before a between-turn observer runs, Codex publishes retained transcript prefixes containing only records terminated
	by a newline, and both bridge and forwarded-session handoffs copy those prefixes before notifying the observer.
	An incomplete final record stays unavailable until complete; the snapshot covers records present when copied and
	does not promise that the native harness has flushed every event. Insufficient evidence keeps the trial running.
	Final retained copies preserve all bytes for strict parsing, including an unterminated final record.
- Malformed retained trial evidence reports its filename and physical line as an infrastructure failure. It cannot
	be omitted from the normalized record, converted into a correctness verdict or sent to a judge through
	`on_tool_failure: judge`. Well-formed unrelated events remain ignorable; arbitrary tool-output text remains content.
- **Interrupted trials (user rulings, 2026-11-19).** A trial whose nested session was interrupted, because its driver,
	the request server or the host session ended before the nested session did ("Resuming a nested session" in
	[§8](#8-skill-and-command-interface)), never counts as a result. When the campaign runs again, reconciliation
	resumes the trial in its own slot only when it was interrupted between turns, with no turn in progress: the same
	root session continues with the next turn, so every turn still runs in that one root session and the resumption
	belongs to the same attempt. A trial interrupted during a turn is not resumed, so that no judged turn runs after a
	lost turn's prompt, partial work and file changes (user ruling, 2026-11-19, Q7). Such a trial, and one that cannot
	be resumed because no harness session ID was recorded for it, its nested session ended or is gone, or its harness
	session cannot continue, has its nested session discarded as corrupt and runs again as the same logical trial with
	the same test case; the discarded session is an infrastructure attempt.
	The campaign records the launch request before publishing it, and the server associates that request with its slot
	before starting the runner. This lets reconciliation recover the harness session ID when the runner recorded it
	and the driver stopped before it received the notification. A restart settles the original launch before reusing
	its slot, so a delayed runner cannot start after recovery has reported the launch absent. The runner records the
	start of a turn before sending it to the harness. It records the reply and evidence of a successful turn before
	reporting completion to the driver. The server checks the completed turn prefix while claiming the slot for
	resumption. The driver uses that prefix to judge the whole trial and sends only the remaining turns. It saves
	the early-ending observer's decisions before sending another turn, preserving the first turn on which each
	assertion settled. If the observer had yet to record its decision for the last completed turn, the driver checks
	that turn using the retained evidence. If no turns remain or the observer ended the trial, it completes the session.
	Reconciliation spends an infrastructure attempt and retries only after the server confirms discard or that the
	previous launch is settled and has no retained slot.
- A run that ends without a pass or fail outcome (provider error, rate-limit rejection, an interrupted turn, crash) is an
	infrastructure attempt. The same logical trial runs again with the same test case. After 3 infrastructure failures
	of the same logical trial, the campaign pauses with a precise infrastructure failure. Rate-limit rejections and
	provider refusals do not count toward that limit; they follow the hold in [§3.5](#35-volume-safeguards).
- A turn that completes after the harness reconnected to the provider has a pass or fail outcome and is judged
	like any other turn.
- A trial agent may use the harness's own subagents, recursive delegation and child Git worktrees. All of it belongs to
	one logical trial and yields one judged outcome. Child disposition and merges are reconciled before judging. If they
	cannot be determined, the trial records an observation limit and receives no invented label. On Windows, Codex
	trials cannot create child worktrees under the runner's sandbox (H18); the judge sees that failure as part of the
	evidence.
- Exceeding the prompt test's time limit is behaviour: CAT judges the trial on its evidence and does not retry it.
	The exception is a turn that reaches the limit with no model output (no reasoning, reply or tool call, and no
	reported token usage) while none of its hooks is still running. The provider never answered, so the run is an
	infrastructure attempt (user ruling, 2026-10-06). A hook still running at the limit belongs to the prompt system,
	so that turn stays behaviour.

### 3.3 Allocation and concurrency

**Allocation (which cell gets the next trial).** CAT decides each admission from the persisted state, highest
priority first:

1. pending targeted work, which is reruns and promotion replays;
2. development only: representative assignments go only to development cells ([§6.6](#66-trial-profiles)). Among a
	prompt test's development cells the **coverage floor** applies: no cell may be more than 50 representative
	assignments ahead of the least-sampled one;
3. development: the lowest exploratory Wilson 95% lower bound for the current candidate. An empty cell counts as 0.
	Ties are broken by fewer outcomes, then the contract's risk rank, then prompt test order;
4. formal: candidate trials go only to **open cells** (user ruling, 2026-10-04). Of the cells of one prompt test, its
	development cells are open, and each other scope cell opens once every development cell and every scope cell below
	it in that prompt test and harness are certified. A cell is below another in its harness when its model ranks no
	higher by that harness's capability ranking and its effort is no higher, and the two differ. Each prompt test in a
	harness offers its open cell with the fewest
	formal outcomes. Among the offered cells: one trial per cell first, then the cell furthest from certifying, the
	lowest current lower bound at `α_i`; ties are broken by fewer outcomes, then prompt test order. A failure is
	likeliest in the weakest cells, so an attempt that ends not certified most likely ends there, with a cell clearly
	below or at its cap, and a stronger cell spends no trial on a candidate that a weaker cell has not yet certified;
5. formal control trials and incumbent trials, then the further candidate trials that a control or incumbent
	comparison needs ([§2.4](#24-caps)), only in cells whose minimum-pass-rate part has certified and only when `p_min`
	is below 0.95 ([§2.1](#21-claims));
6. baseline trials for the incumbent. The concurrency window below limits only the active candidate's trials. A
	failure never wastes a baseline trial, so these trials may use any capacity left under the campaign ceiling.

Rule 3 sends the first, low-concurrency trials to the riskiest prompt tests, so their failures surface and are fixed
before parallelism rises. Rule 4 does the same across cells within an attempt: with the latest model versions of
`gpt-6-luna`, `gpt-6.1-sol` and `gpt-6-astra` at 5 efforts each, `gpt-6-luna` at `low` certifies first, then
`gpt-6-luna` at `medium` and `gpt-6.1-sol` at `low` together, and so on, in 7 waves rather than 15 steps. Baseline
trials are not ordered: they measure the incumbent, whose trials a candidate's failure never wastes.

**Cheap work first (formal phase).** A certification attempt orders its work so that a failing attempt ends before it
spends the expensive work:

1. CAT runs the built-in tools on each finished trial at once. The failure of a built-in tool whose `on_tool_failure`
	is `fail` is a definitive failure of that tool's assertion, and so of the trial, but it decides no other assertion:
	step 2 still judges the assertions that no tool decided, so each assertion has its own verdict in every trial and
	the control and incumbent comparisons ([§2.3](#23-sequential-tests)) read them as they stand. A trial that every
	tool decides starts no judge ([§6.4](#64-judge)), and a trial whose assertions are all settled before its last
	turn ends there ([§3.2](#32-logical-trials));
2. a judge decides the remaining assertions of every trial that has any, while the attempt is alive, including a trial
	that failed a built-in tool;
3. control and incumbent trials run only in cells that steps 1 and 2 certified (rule 5), because a cell below the
	minimum pass rate ends the attempt whatever those comparisons would show, and not at all when `p_min ≥ 0.95`;
4. the whole-trial comparison with the incumbent reads the baseline, which is already complete at commit, and runs no
	trial.

**Concurrency (how many trials run at once).** Concurrency limits the trials that a failure wastes. A trial is
**wasted** when its outcome is discarded or cancelled, or can no longer change any decision: a formal trial that
finishes after its cell is decided, or a further promotion replay of a test case that has already failed. Each **unit of
work** has its own window `w`: a working candidate's development series, a racer's development series, a failure group's reproduction round, a formal
cell's minimum-pass-rate part, the same cell's paired comparisons, and a prompt author attempt under validation. A
**consuming failure** is an adopted failure that moves its unit toward the point where one more failure ends the work,
and so wastes the trials in flight. A unit's **spare failures** are the further consuming failures it absorbs before
the next one does that:

| Unit | Consuming failures | Spare failures |
|---|---|---|
| Development | Blocking failures only ([§2.7](#27-development-commit-gate-and-edit-or-continue)); a self-recovering failure never lowers concurrency | 0: the first blocking failure fails fast |
| Racer | Blocking failures only, as in development; fail-fast is suspended during a race, so a failure changes the racer's window and nothing else ([§2.7](#27-development-commit-gate-and-edit-or-continue)) | 0 |
| Reproduction round | Failures that match the group's assertion and behavior ([§6.3](#63-prompt-tests-and-test-cases)) | 1 at 0 matched failures, 0 at 1 |
| Formal, minimum pass rate | Candidate failures of the cell | One less than the fewest further failures that make the cell clearly below, put certification out of reach, or reach the cap |
| Formal, paired comparisons | Pairs that only the control or incumbent trial passes | One less than the fewest further such pairs that put a comparison below its reference, beyond passing within the cap, or at the cap, the smallest over the cell's comparisons |
| Promotion | A failing triggering replay, regression replay or paired regression replay; the working candidate's replays decide nothing | 0 for a minimality reduction, whose first failing replay rejects it; otherwise the smaller of one less than the triggering test cases that can still be fixed, and, for each regression prompt test, one less than the further failing replays among its pending ones that make its failures unlikely for the working candidate |
| Baseline | None: a baseline failure ends no work, so its trials are never wasted | Not applicable; baseline trials run up to the campaign ceiling |
| Diagnostic | Every rerun failure, which makes the defect reproducible | 0: reruns run one at a time |

The window follows these rules:

1. **Start:** a new unit starts at `w = min(ceiling, spare + 1)`.
2. **Consuming failure:** `w = min(w, spare + 1)`, with `spare` recomputed after the failure.
3. **Growth:** `w` doubles after each full window of trials that all passed, up to the campaign ceiling.
4. **Other failures** leave `w` unchanged; they restart the count of passes toward growth.
5. **Infrastructure attempts:** a provider error, crash, rate-limit rejection or refusal halves every window, to at
	least 1, and `w` doubles back after a full window of trials that completed with an outcome (D122). A trial that
	CAT itself interrupts is not an infrastructure attempt. The rejection hold of [§3.5](#35-volume-safeguards) still
	holds the window at 1 while it lasts.

So development starts each working candidate at 1 and reaches 8 after 7 straight passes (1 + 2 + 4); a reproduction
round starts at 2, reaches 8 after 6 straight passes (2 + 4) and drops to 1 at its first matched failure; and a round
with no matched failure is never held at 1 by earlier failures of other units (D8).

On top of each window:

- **Cell limit (formal):** in-flight candidate trials in cell `k` never exceed the passes still required to certify it
	if all of them pass, and are at least 1; in-flight control trials never exceed the pairs still required for its
	slowest undecided control comparison if every pair favours the candidate, and in-flight incumbent trials likewise for
	its incumbent comparisons. This bounds the trials wasted after a decision.
- **Combination:** a formal cell's candidate, control and incumbent trials in flight together stay within that cell's
	window; the campaign window is the sum of the windows of the units that admit trials now, such as every undecided
	open cell of the running attempt or every reproducing group's round.
- **Campaign ceiling:** default 8, configurable from 1 to 16. It bounds every window and the campaign window.
- **Throttle limit and capacity:** see [§3.5](#35-volume-safeguards) and [§3.6](#36-shared-harness-capacity).

Concurrency is a deterministic function of persisted counts and windows, the clock and the reported throttle state. It
never needs a forecast model.

### 3.4 Adoption order and draining

Within a cell and purpose, CAT adopts an outcome into `(S, F)` only after every earlier-assigned outcome is adopted. A
control or incumbent comparison adopts pair `j` only after pairs 1 to `j − 1` and after both trials of pair `j` have
outcomes. Every statistical decision uses that contiguous prefix only. When a cell reaches a decision that stops it, or
the attempt ends, CAT stops admitting new trials for it. Certified, clearly below, below control and below incumbent
stop a cell. Trials already in flight finish and are recorded as post-decision observations that never change the
decision. A cancelled post-decision trial records no outcome.

### 3.5 Volume safeguards

CAT cannot know the threshold at which a provider flags automated volume, so it keeps volume conservative and honest:

- **Authentication warning:** if the harness authenticates through a consumer subscription login rather than an API key,
	the contract proposal warns about it, states the minimum session count ([§3.9](#39-progress-and-remaining-work)),
	and recommends an API key for campaign-scale use. CAT takes a session's login class from the authentication that its
	launch's source home holds and the gateway class that the launch declares, never from a value: the runner states it
	to every session that it starts, requested ones included, in `CAT_HOST_LOGIN` (`subscription`, `api_key` or
	`unknown`), and the prompt optimizer reads that variable first and ignores any other value (D162, D163).
- **Ceilings:** the campaign ceiling ([§3.3](#33-allocation-and-concurrency)) and the per-harness capacity shared by
	every CAT process ([§3.6](#36-shared-harness-capacity)). Each counts every nested session, including judges and
	prompt authors.
- **Gradual ramp:** each unit of work starts at its spare failures plus one, and its window only grows by doubling
	after a full window of passes ([§3.3](#33-allocation-and-concurrency)).
- **Rate-limit response:** when a harness reports utilization at 80% or more of any window, `w` stops growing. It does
	not drop or hold admissions, even at 100%: a harness can draw on several accounts, such as through a load balancer,
	and report the exhausted window of one while another still serves sessions. Only a rejection shows that the harness
	cannot start one (D84).
- **Rejection hold:** a rate-limit rejection or a provider refusal, an HTTP 403 from the provider or its network edge,
	sets the harness's hold ([§3.6](#36-shared-harness-capacity)) and drops `w` to 1. While the hold lasts, no CAT
	process starts a session of that harness. The hold ends at the reported reset time. Without one, it lasts 1 minute,
	and each rejection that follows the end of a hold doubles the next one, up to 30 minutes; a turn that completes
	resets it to 1 minute. The rejected session runs again after the hold, a trial as the same logical trial. A refusal
	that follows a 30-minute hold pauses the campaign with an infrastructure failure: a refusal that outlasts the longest
	hold is an account or access fault that waiting does not fix (D57).
- **No evasion:** CAT presents its real client identity and never adds randomized human-like pacing, rotates accounts,
	credentials or network addresses, or works around a harness's own limits.
- **Records:** every trial records its concurrency, the campaign's throttle state, the rate-limit windows that its
	session reported, its start and end times, its reported token usage, the class of the user's login, `subscription`,
	`api_key` or `unknown`, as the authentication warning describes, and how its shell commands ran: the duration of its longest command, and the
	number of results that its agents received from a command that was still running and that held none of the
	command's output. A value that the harness's records do not show is recorded as unknown, never as 0 (D121).

### 3.6 Shared harness capacity

`HarnessCapacity` bounds the total number of nested sessions per harness across independent CAT processes. The
optimizer starts many nested sessions, and this bound is the only limit on their total across processes
([§13](#13-decision-records), D7):

- `main` creates the capacity instance from `HOME` and passes it to whatever needs it. Each harness has its own
	file-lock slots under `$HOME/.cat/locks/harness-capacity/<harness>/`, so Claude and Codex sessions do not compete.
- Both `ClaudeRunnerCli` and `CodexRunnerCli` acquire it. The optimizer acquires one permit per nested session from the
	same instance type.
- Acquisition waits through an injected pause, not `Thread.sleep`. A non-blocking `tryAcquire` lets the driver keep
	scheduling while it waits.
- Each harness's directory also holds its **hold**: the time it ends and the length of the next one. Acquisition by
	the optimizer and by both runner CLIs waits while a hold lasts, so the hold paces every CAT process and every nested
	runner of that harness. A process that records a rejection can extend the hold but never shortens it; a completed
	turn resets the next length to 1 minute ([§3.5](#35-volume-safeguards)).
- Tests construct an unlimited instance or one under a test-owned directory, so no test contends with another test or
	with real sessions.
- One process-owned `FileLocks` coordinator is shared explicitly by the process scope and its child scopes,
	capacity pools, campaign locks and nested-session locks. It reserves a file before opening its channel and releases
	the reservation after the channel closes. Coordination uses no mutable static registry; independent process scopes
	and tests own independent coordinators. This prevents another consumer in the same JVM from opening and closing a
	held lock file, which would release the process's POSIX lock.

### 3.7 Process model

The probes in [§11](#11-harness-evidence) rule out a **detached** background worker: the sandboxed Claude host kills every
descendant of a tool command when the command ends or the user presses ESC, including `setsid` and `nohup` children.
A command that the host's own shell tool runs in the background is different: the host tracks it and keeps it alive
after the agent's turn ends (H36, H37). The driver therefore runs in one of two modes, and the first command of every
campaign step chooses the mode.

**Foreground slices (the fallback).** The driver runs as a foreground command in time-bounded **slices**:

- Each `prompt-optimizer continue` reconciles state, advances the campaign, and returns a status within its slice. The
	default slice budget is 8 minutes, and the skill invokes it with a tool timeout longer than the slice (10 minutes in
	Claude; a Codex host command ran 662 seconds with no limit, premise P10 and H22).
- Admission stops when the current time plus the 90th-percentile trial duration in this campaign would pass the slice
	deadline. Before 5 trials have completed, CAT uses the prompt test's time limit instead. A test whose time limit
	exceeds the slice budget is never admitted in a foreground slice, so a campaign holding such a test cannot advance
	there. Its status says that the test needs a background driver.
- In-flight trials may finish within a 1-minute grace period. CAT then cancels the remainder, which rerun later as the
	same logical trials, and exits.
- Statuses are `running` (call again), `awaiting-user` (a decision with concrete choices), `busy` (another driver holds
	the campaign) or a terminal outcome. The skill loops on `running` and shows progress after each slice.
- One driver writes to a campaign at a time. A second `continue` returns `busy` immediately instead of waiting.

**Background driver.** `continue`, `start`, `request-changes` and `decide` accept `--background`. The option removes the
slice: no slice budget, no grace period and no admission stop on time, so the time-limit gap above does not exist.
Everything else about the driver is unchanged: no time cap applies to the run, and the campaign's own limits do (the
caps, the review checkpoint, the allowance and the failure pauses); the same reconciliation, admission, adoption and
write-ahead order. The command ends only when the campaign reaches a terminal outcome, needs the user (`awaiting-user`),
pauses for a stated reason, fails, or is ended by `stop` or by the session's end. It never returns `running`. `start`
and `request-changes` run their guard pilot ([§6.1](#61-derivation-and-confirmation)) in the same command and write
their status object when the pilot ends, so the skill does not repeat them.

- **The skill chooses the mode without naming a harness.** If the shell tool can keep a command running after the
	agent's turn ends, the skill runs the `--background` form through the shell tool's own background mode, never a
	shell `&` or `nohup` (a Codex host kills those when the tool call returns, H38), tells the user that the run is in
	the background and continues other work. If it cannot, or the launcher refuses `--background` (below), the skill
	uses the foreground form and its loop.
- **Exit notice.** The agent learns that the run ended without testing anything at turn starts. Claude notifies the
	agent when a command that its shell tool ran in the background exits, waking an idle session (H37, H38). Codex does
	not (H36), so on Codex the driver, just before it exits, queues one message to its own session with
	`codex queue --thread <session> --message <text>`, the session being `CODEX_THREAD_ID` from its environment; an
	idle session starts a turn on it within one poll interval of about 10 seconds, and one queued during a turn starts a
	turn as that turn ends (H39). The message is a plain note naming the campaign and saying that its run ended and
	`status` reports the result. A queue write is refused inside Codex's sandbox (H39), so on Codex the `prompt-optimizer`
	launcher runs outside the session's sandbox through a sandbox exception (D142). The
	driver queues the message after it has released the lock and after the final state and any delivery are stored, so
	the turn it starts finds a campaign that `status` and any other command can act on. A queue failure is recorded in
	the campaign's state and reported by the next `status`; it never changes the run's outcome. On either notice the
	skill calls `status` and acts on its status object as it would on a foreground return. A driver that dies abnormally
	sends no Codex message; the skill finds a lock with no live holder through `status`, which it consults when the user
	asks how the run is going and when a session resumes. A heartbeat would protect only that case, which no
	requirement names.
- **Where the exception does not apply,** the launcher refuses `--background`. A Codex session whose permissions deny
	any read keeps an allowed command inside its sandbox (openai/codex#38318), and there the driver could neither stay
	running nor queue its message. The launcher already confirms that it runs outside the sandbox (D133); when it does
	not, `--background` returns a status that names the reason, and the skill falls back to foreground slices.
- **Driver lock.** The background driver holds the campaign lock for the whole run.
	- The lock alone says whether a driver is alive. A process that reads the driver's identity file
		(`background-driver.json`: the driver's start time and its cancellation address) tries the lock without
		waiting. If it cannot take the lock, a driver holds it and is alive; if it can, it releases it at once and the
		driver is gone. The file records no process identifier: a driver in another sandbox has its own process
		namespace, so a number that it records cannot be resolved by the process that reads it, and that process would
		judge a live driver dead. A command that takes the lock discards any identity left by an earlier driver before
		it works, so a stale file never passes for the new holder's. Only a lock with no holder is reported as "no
		longer alive".
	- `status` stays read-only. It reports from the latest snapshot and says that a driver holds the campaign, with the
		driver's start time.
	- A second `continue` returns `busy` immediately, as in a foreground slice.
	- `stop` writes a stop request file in the campaign directory and waits. The driver sees it within one poll
		interval, stops admitting, lets in-flight sessions finish for the grace period, applies the cancellation itself,
		releases the lock and ends. `stop` waits for that, at most the grace period plus 30 seconds, then reports the
		cancelled campaign. If the wait ends first, it says that the request stands and the driver has not yet ended. A
		cancelled campaign stays resumable ([§7](#7-campaign-lifecycle)).
	- `request-changes`, `decide` and `approve` meanwhile are refused with a message that names `status` and `stop`. The
		refusal replaces the foreground message "Wait for its slice to end", which is wrong for a run with no slice.
- A background driver ignores host interrupts ([§3.8](#38-interruption-and-crash-consistency)). The user stops it with
	`stop`, which the skill offers whenever it reports a background driver, or by ending the session.
- **Delivery** ([§4.7](#47-delivery)) is part of the run. A finished campaign whose delivery is refused leaves the
	flag with the refusal, the campaign finished and the delivery pending, as in a foreground run.

### 3.8 Interruption and crash consistency

These rules apply to a foreground slice. A background driver starts no host-interrupt watcher on either host: its
command outlives the turn, so a later ESC or `turn_aborted` belongs to some other turn and must not stop it
([§3.7](#37-process-model)). Its stop paths are `stop`, a crash, and the session's end, and all three leave the state
that the write-ahead order below describes.

- **Claude:** ESC kills the command and every descendant (observed in the sandbox). The next `continue` reconciles. As a
	backstop for hosts that let the command survive (premise P2), the driver tails the host session transcript for a
	user-interrupt record written after it started.
- **Codex:** ESC leaves the command running (observed). The driver tails
	`$CODEX_HOME/sessions/**/rollout-*-$CODEX_THREAD_ID.jsonl` and, after a `turn_aborted` event later than its start,
	stops admitting, interrupts in-flight sessions through the runner, persists, and exits within 15 seconds. The Codex
	runner interrupts a turn with the app-server's `turn/interrupt` request (H19).
- **Claude runner:** interrupts a turn by writing a stream-json `control_request` with subtype `interrupt` to
	Claude's standard input, not by a signal, so the interrupt works the same on every operating system (H29).
- **Write-ahead order:** CAT persists each assignment before starting its session, the session's harness session ID as
	soon as the runner publishes it, and each outcome before adopting it.
	The campaign snapshot is replaced atomically after adoption. A crash at any point leaves either a logical trial to
	rerun or an outcome to adopt; it never leaves a duplicate outcome or a lost failure.
- **Reconciliation** runs first in every `continue`. It adopts recorded outcomes that are not yet in the snapshot,
	resumes each session that started without an outcome, discards as corrupt and reruns each one that it cannot resume
	([§3.2](#32-logical-trials)), and verifies the optimization worktree inventory
	([§4.6](#46-inventory-validation)). It also terminates the processes recorded in the `session.json` (`ownerPid`,
	`harnessPid`) of every nested session left by an earlier driver, since Codex runner processes outlive a killed
	driver (H20). The runner's stale-session maintenance deletes orphaned session folders.
- **Process ownership during recovery:** A recorded PID is actionable only with its recorded process start identity.
	Confirmed exit or replacement permits reuse; unavailable identity for a live PID reports an `IOException` and
	preserves the affected nested session and slot. Malformed or unreadable lifecycle records likewise refuse
	destructive cleanup. A session folder in a session slot that has no `session.json` records no process: emptying the
	slot deletes it without signalling anything, while a `session.json` that exists but is malformed or unreadable still
	refuses (user ruling, 2026-11-18). Every deletion of a session folder removes its `session.json` last, so an
	interrupted deletion keeps the record. Each launch records that a child may exist before spawning it, then records
	its complete identity. Only a proven failed start or confirmed child exit can clear that uncertainty. A historical
	record without child identity does not prove that no child exists. A slot whose launch state stays uncertain with
	its owner gone is left untouched and reported, never emptied: the optimizer discards the attempt that the slot held
	and reruns it in another slot, so the campaign continues, and the user removes the slot by hand (user ruling,
	2026-11-25). Historical complete identities remain usable for
	the same identity checks. Validate every affected record before deleting slot contents, and never signal a PID whose
	identity is uncertain. A retained slot is never emptied to hand it on. Resuming or discarding its nested session
	first stops the processes that its `session.json` records, under these identity checks, and refuses while one stays
	alive (user ruling, 2026-11-19).

### 3.9 Progress and remaining work

Each status shows the phase, the current candidate, the per-cell four outputs, concurrency and throttle state, and
the **minimum remaining trials**: the number still required if every remaining trial passes.

- **Development:** the sum over development cells of the fewest further all-pass trials after which the cell meets the
	commit gate's count conditions ([§2.7](#27-development-commit-gate-and-edit-or-continue)), where `p_min` is the
	minimum pass rate: at least 100 trials, a failure rate of at most `(1 − p_min)/5`, and the latest two completed
	batches within `2·(1 − p_min)/5`. At `p_min = 0.95` this is at least `max(0, max(100, 100·f_k) − n_k)`, and more when
	a recent batch holds 2 or more failures. Add the incumbent's remaining baseline, and the next attempt's all-pass
	minimum for every cell of the certification scope.
- **Formal:** for each unresolved cell, the smallest `s` such that `E↑(S + s, F)` exceeds `1/α_i`, plus, for each
	undecided control or incumbent comparison, the fewest further pairs after which its `E_ctl↑` or `E_inc↑` exceeds
	`1/α_i` if every pair gives `Z = ½`, the result when both trials pass.

The status also shows, for each purpose of the reported phase, the share of completed trials whose longest command ran
for 10 seconds or more and the share whose agents received an empty result from a command that was still running,
each out of the trials whose records show it (D121). These are descriptive, like the pass rate by concurrency level.

While a driver holds the campaign in the background, `status` reports from the latest snapshot and names the driver's
start time ([§3.7](#37-process-model)). During a race it shows each racer's counts and why a dropped racer was dropped
([§2.7](#27-development-commit-gate-and-edit-or-continue)), and it shows the share of completed trials that ended early
([§3.2](#32-logical-trials)).

The status also shows each nested-session kind's observed token usage per session (median and 90th percentile) when
the harness reports it. CAT does not show a token total, a time estimate or a completion probability. Any of those
would be a forecast with no calibrated predictor, and a minimum observed token count is not a bound on future trials.
The minimum trial count is exact.

The status compares the working candidate with the incumbent on two observed sizes: the size in bytes and in words of
the target prompt file alone, and the median input tokens per trial session in each cell where both have outcomes. The
size does not count derived sources, project rules or any other member of the prompt system (user ruling, 2026-10-21).
The measurement checks the staged file's bytes against the snapshot. These are measurements of the snapshots and of
completed trials, not forecasts. A minimality pass reports the hunks it removed.

## 4. Workspaces and files

### 4.1 Storage

Each host session has a CAT session directory, `<base>/.cat/sessions/<session-id>/`, named by the harness's session ID.
One component creates it and writes its marker, which records the harness and that harness's configuration directory;
every part of CAT that writes into the directory obtains it from that component (D79). A campaign belongs to the host
session that starts it, and only a Claude Code or Codex session can start or resume one: an optimizer command that no
harness runs, such as one in a terminal, is refused and says to run it from a Claude Code or Codex session, so the
optimizer never starts its sessions in place (user ruling, 2026-11-07). Its data lives under
`<base>/.cat/sessions/<session-id>/optimizer/<campaign-id>/`:

- the held-out directory `held-out/` ([§6.3](#63-prompt-tests-and-test-cases)), holding:
	- `campaign.json`: a compact snapshot holding identities, the frozen contract and procedure, `(S, F)` per candidate
		and cell, each control and incumbent comparison's pair counts, allocation positions, and pending decisions;
	- the latest proposal, including its derived prompt sources, its draft directory with its prompt tests and every
		test case's values and expected outcome, and the salt of the split;
	- the guard pilot's trial records. Pilot format 5 writes `failed_trials` for trials that ended without a verdict.
		CAT also reads formats 3 and 4, which used `failed_runs`, and preserves the pending trials stored by format 4;
	- the verdict records of the campaign, for both parts ([§6.4](#64-judge));
	- one record file per logical trial;
- the base copy of each trial plugin ([§4.4](#44-trial-staging));
- candidate overlays, and staged sources, which are caches: CAT deletes a staged source once its snapshot is no longer
	scheduled and rebuilds it from the overlay when needed;
- the optimization worktree;
- the delivery journal.

The results copies of the nested sessions of formal and baseline trials and of judges go under a held-out results folder
beside the runner's own results folder, so that sessions whose output reaches development can be denied them as one
directory. Both results folders are in the owning session's CAT session directory, under
`optimizer-nested-sessions/`.

The user's home folder is never a project, and neither is any folder that contains it, such as `/home` or the
filesystem's root. The home folder holds CAT's user-level state in `~/.cat/`, such as the user rules, the installed
plugin records and the capacity locks, which a project's CAT session directories and Git work tree must not mix with;
a folder that contains the home folder would hold the home folder, and that state with it, inside the project. CAT therefore refuses a project folder that is the
home folder or contains it, comparing the native `HOME` (`USERPROFILE` on Windows) with the project folder after
resolving both real paths, at the first point that settles the folder:

- both harnesses' SessionStart and SubagentStart hooks inject no rules and create no CAT session directory. A Codex hook
	reports the refusal the way it reports any other failure to load CAT's rules, which stops the session. A Claude Code
	hook cannot stop the session, so it writes the refusal to its stderr, shows the user the reason through
	`systemMessage`, and tells the agent through `additionalContext` that CAT is not active in this session, why, and
	that the user should open a folder below the home folder;
- a runner launcher exits with status 2 before it starts or forwards a session;
- the optimizer refuses the command;
- a tool refuses to open its session's CAT session directory in a project that the harness's record of the session
	(below) names and that is the home folder or contains it.

The message names the folder and the home folder, says that the folder cannot be a CAT project, and tells the user to
open a folder below the home folder. Folders below the home folder, and folders that neither are the home folder nor
contain it, may be projects (D127).

A command's environment names no project folder (Claude Code gives `CLAUDE_PROJECT_DIR` to its hooks only), and a
shell's working directory follows each `cd`, so the session's project is the folder that the harness's own record of
the session names, which one component finds by the session's ID for every part of CAT that needs it: the tools, the
hooks, the optimizer, the request server and the runners (user ruling, 2026-11-28; D199). No part of CAT takes the
session's project from a working directory, a hook input's `cwd`, a nearest folder that holds `.cat` or `.git`, or a
CAT session directory's marker found by walking up from the working directory. The records are:

- Claude Code tool shells, the optimizer and the request server: `CLAUDE_CODE_SESSION_ID` names the transcript
	`<configuration directory>/projects/*/<session-id>.jsonl`, and the project is the `cwd` of its first record that has
	one (records before it, such as `custom-title`, `ai-title` and `mode`, have none);
- Codex tool shells, the optimizer and the request server: `CODEX_THREAD_ID` names the thread's rollout,
	`<CODEX_HOME>/sessions/**/rollout-*-<thread-id>.jsonl` or `archived_sessions/rollout-*-<thread-id>.jsonl`, and the
	project is `payload.cwd` of its first record, `session_meta`, which is the folder that the thread started in and never
	changes. Codex's SQLite state is not read: its `threads.cwd` column (`state_5.sqlite`, a versioned name) is rewritten
	by each `ThreadSettingsApplied` event, so it holds the folder of the latest turn, and CAT ships no SQLite reader;
- Claude Code hooks: `CLAUDE_PROJECT_DIR`, which Claude Code gives to hooks, because the transcript need not exist when
	the SessionStart hook runs;
- Codex hooks: the input's `session_id`, looked up in the rollout as a tool shell's thread ID is. Codex writes the
	rollout before it runs a SessionStart or SubagentStart hook, because building the hook's input asks for the rollout's
	path, which creates the file (`codex-rs/core/src/hook_runtime.rs`, `hook_transcript_path` in
	`codex-rs/core/src/session/mod.rs`). The input's `cwd` is the folder of the turn that started the hook, which can
	differ from the project, so it is never used, not even at SessionStart.

When the record is missing, unreadable, ambiguous (more than one file holds it) or names no project folder, CAT refuses,
and the message names the session's ID and the folder that CAT looked in. CAT does not fall back to the working directory.
The optimizer's Git root, the nearest folder at or above the working directory that holds `.git`, remains where the
campaign's optimization worktrees are created: it is the repository that the user asks to optimize, not the session's
project, and the two can differ when the shell has changed into a clone below the project.

Only the owning session runs, changes or delivers a campaign. Resuming that session keeps its ID and continues the
campaign; a Claude `/clear` starts a new session, so the campaign continues only once the earlier session is resumed.
Any other session, in either harness, can show the campaign and the session that owns it, and refuses every other
command for it and every start of a second campaign for its target, naming the session to resume; the refusal changes
no state ([§7](#7-campaign-lifecycle), D17). Once the harness has deleted the owning session, the next session start in
the project removes its CAT session directory (D79), first removing each of its campaigns' optimization worktrees
through Git, so the repository keeps no stale worktree entry. A campaign that does not clean up after itself therefore
keeps its files as long as its session exists. A campaign of a requested session whose nested session was interrupted
stays in that session's retained slot, under the requesting session's directory, and resuming the nested session
continues the same owning session (D17, D151); the slot goes when the nested session is resumed to its end or with the
directory that holds it. The campaign's worktree is registered in the slot's own project copy, so deleting the slot
leaves no stale registration.

Earlier versions of CAT kept these directories under `<base>/.cat/work/`. CAT no longer moves them: a session start
leaves every entry of `.cat/work/`, including its former shared `temp/`, where it is and never deletes it (D81).

No runner starts inside a Codex sandbox. When `bwrap` is on the `PATH`, the Codex runner starts the app-server under
bubblewrap only to hide the directories that its session is denied; the app-server sees the system's `/tmp`.

Loading a campaign reads only the snapshot, so its cost does not grow with the number of trials. Trial records are read
for diagnosis, reports and reconciliation of the in-flight tail. CAT never rebuilds state by replaying all trials.

When CAT first creates a project's session directories in a Git work tree that does not ignore `.cat/sessions/`, it
appends a comment naming the plugin and `/.cat/sessions/` to the `.gitignore` of the project's root directory, leaves
the change for the user to commit and tells the user (user rulings, 2026-11-01). A command creates the session
directory only after every check that can refuse it, so a refused command changes no project file, `.gitignore`
included. `start` checks the same before
creating anything, and its clean-base check accepts a base whose only change is those lines, so campaign files never
make the base worktree dirty.

A campaign whose certification attempt ends `certified` cleans up after itself once it no longer needs its files: when
the delivery of the certified candidate completes and is verified ([§4.7](#47-delivery)), or when the user keeps the
incumbent instead of accepting a regression ([§2.8](#28-decision-table)). CAT then removes the optimization worktree,
deletes the campaign's results copies from both results folders and deletes the campaign directory last, so nothing of
the campaign stays under `.cat/sessions/`. Removal is idempotent: if a fault interrupts it, the next command for the
target completes it. Every other campaign keeps its files for resuming, diagnosis and the best candidate so far (D51).

### 4.2 Fork and optimization worktree

A new campaign requires a base worktree with no staged, unstaged or untracked changes. Otherwise CAT stops before
creating anything and tells the user to commit, stash or remove the changes. An untracked or ignored entry that is a
character device counts as absent: it is no change, and CAT neither copies nor records it, so the fork never holds it.
Inside a sandboxed Claude Code session, Claude Code lays a `/dev/null` character device over each path that it protects,
such as `.bashrc`, `.gitconfig`, `.mcp.json` or `.vscode`, and Git lists each one as untracked. An empty regular file is
still an untracked change (user ruling, 2026-10-30). For the same reason, wherever CAT reads an optional configuration
file, such as a project's or a harness home's settings, hooks or MCP server file, the null device at that path counts as
an absent file; any other path that is not a regular file is refused. CAT records the prompt system's paths, bytes, modes and symbolic
links. It copies participating files that are ignored by Git, or that lie outside the project, into campaign storage.
It then adds a detached optimization worktree at the base `HEAD`, which always holds the current working candidate for
the user to inspect. Git's registration of that worktree is written outside the session's sandbox, as the paragraph
"Registration outside the session's sandbox" below says.

**Moved project (user ruling, 2026-11-12).** Git links a worktree to its repository by absolute paths, so moving or
copying the project during a campaign leaves the optimization worktree pointing at the old location, where Git reports
it prunable. At every campaign command, before the inventory check, CAT finds the optimization worktree at its
recorded place under campaign storage and, when its links name another location, rewrites the two links itself: the
worktree's `.git` file and its registration's `gitdir` in the project's repository. It does not run
`git worktree repair`, which in a copied project rewrites every registered worktree's links first, including the
original project's, and so points the original at the copy (Git 2.43). A registration that another worktree owns, or
that is missing, fails the repair; CAT then deletes the worktree, prunes Git's registrations and recreates it at the
working candidate's recorded content. Removal relinks the same way first, since Git refuses to remove a worktree whose
links name another place. The inventory check then runs as usual.

**Registration outside the session's sandbox (user ruling, 2026-11-16).** Claude Code 2.1.323 mounts the project's
`.git/worktrees` read-only in its sandbox, over any write grant and with or without `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB`
(probed 2026-11-16 against a worktree that a process outside the sandbox had created). A sandboxed command therefore
cannot add, remove or prune a worktree, or write a registration's `gitdir` link: `git worktree add` fails with a
read-only file system, and a prune prints a failure, reports success and leaves the registration, which makes a later
add fail with "missing but already registered worktree". Every other Git operation of the optimizer still works in the
sandbox, because each runs against the base with the project root as its working directory: reads, the temporary-index
diff, the `.gitignore` append, and writes of the index, refs and objects. Only the operations on the optimization
worktree's registration move to a process outside the sandbox, and the optimizer asks for each by naming the campaign:

- **add** prunes the registrations of worktrees that are gone, then adds the detached worktree at the project's `HEAD`,
	creating the registrations directory when the repository has none. A start that fails after adding is undone with
	remove.
- **remove** relinks the worktree as above when its `.git` file exists, force-removes it, deletes its directory and
	prunes. It serves every removal of a campaign's worktree ([§4.1](#41-storage)): a cancelled, delivered or
	incumbent-keeping campaign's, the cleanup of a finished one, and the undo of a failed start. A worktree that no longer
	exists leaves only the prune.
- **recreate** deletes the worktree's directory, prunes and adds as above. It serves a worktree whose links cannot be
	repaired and one that sandboxed code deleted, which leaves a stale registration that only a prune clears. The optimizer
	then writes the working candidate's files into the new worktree itself, inside the sandbox.
- **repair** writes the worktree's `.git` file and the registration's `gitdir` link, as above, and answers `repaired` or
	`unrepairable`; the optimizer asks for recreate after `unrepairable`.

The optimizer sends each request by the route that decides a session launch ([§8](#8-skill-and-command-interface),
"Worktree requests"): a command that a harness's session runs sends it to the session's request server, and a command
inside a nested session sends it to that nested session's runner, for either harness. A process that no harness's
command sandbox confines runs the operations itself, in place: the session-start sweep of the CAT session directories of
ended sessions ([§4.1](#41-storage)), which a hook runs, removes campaigns that belong to other sessions, which a
request could not name. The optimizer refuses a command that no harness runs ([§4.1](#41-storage)), so the sweep is the
only process that reaches the operations in place. The server, the runner and the sweep run one implementation of the
operations.

A command that has to send a request when no server serves the session refuses with status 2 before it changes
anything, and names the command that starts a server in the background, as a session launch does; when the file that
names the installed plugin cannot be read, the refusal is the same status and names that file and why it cannot be
read. This replaces the check that the optimizer's process can write `.git/worktrees`, which no session needs to pass
any more. A command whose worktree links are intact and that removes nothing sends no request and needs no server for the worktree. A command
that can end by removing the campaign checks for the server before its first change, so that a delivery never writes the
base and then cannot remove the campaign; if the server ends after that check, the removal fails, and the next command
completes it, as for any interrupted removal ([§4.1](#41-storage)).

**Known limit.** A command that runs in the optimization worktree and writes the worktree's own Git state, its index or
`HEAD`, fails in the sandbox with a read-only file system, because that state lies in the registration that the sandbox
protects. A trial plugin's `build.command` ([§4.4](#44-trial-staging)) that runs `git add`, `git commit` or `git
checkout` there is such a command. The optimizer's own Git operations never write that state. CAT does not work around
the limit: making the worktree the command's working directory would make the project root read-only and place
the sandbox's placeholder files in the worktree (probed 2026-11-16), which breaks more than it repairs. A prompt system
whose build needs such a command cannot be optimized in a sandboxed session.

When CAT presents a proposal, it records and copies the proposal's prompt tests, with their scenarios, `workspace/`
directories and the shared files that their links reach, and the derived prompt sources that the fork does not yet hold
in the same way, so neither the guard pilot nor the trials read a live workspace file, test or source. Before
confirmation, presenting a later proposal leaves out the files that only earlier proposals needed, together with the
files outside the project that only their links reach. Their copies stay in campaign storage, and a proposal that needs
such a file again gets the recorded copy back rather than the live file. A file that appears after the presentation is
refused at confirmation until CAT presents the proposal again. After confirmation the fork only grows: a file that a
revision no longer needs stays. Presenting a revision records the files it needs that the fork lacks, and its guard
pilot reads them, but the campaign stays on its current fork. Confirming the revision moves the campaign onto the larger
fork: the incumbent and the working candidate keep their edits under new snapshot identities, and the new lineage
measures them ([§7](#7-campaign-lifecycle)). Candidates of earlier lineages stay on the fork they ran on (user ruling,
2026-10-10).

Base-worktree edits after the fork do not invalidate the campaign; delivery handles them ([§4.7](#47-delivery)).

### 4.3 Candidates and editable files

A candidate is an exact snapshot: the fork's prompt system plus an **overlay** of content edits and ordinary-file
creates, renames and deletes. Its identity is a hash of the overlay and the fork identity. The editable files come from the
confirmed contract:

- In-project prompt files, which are the target prompt file and every in-project file that the prompt system loads:
	content edits and ordinary-file create, rename and delete. An in-project file that a link at or below a prompt
	source resolves to is a prompt file too, editable through the link or at its own path. When CAT is a trial plugin
	of the campaign's harness ([§4.4](#44-trial-staging), D93), the project rules directory `.cat/rules/` is an in-project prompt source, since CAT's
	rule loader loads it in trials as for the prompt's users, so a candidate may create a rule in it (D30).
- Existing symbolic-link entries, their destinations and existing file modes stay fixed.
- Loader configuration, meaning whatever decides which prompt files load, is fixed for the campaign. A needed loader
	change is prepared by the user before a new campaign.
- External files, whether reached through links or read directly from outside the project, are read-only. They may
	belong to the prompt family: CAT reads them, stages copies of them for trials and measures the candidate with them,
	but no candidate edits, creates, renames, deletes, re-modes or retargets one.
- An edit made at a link path applies to its resolved target. If an attempt makes different edits to the same target
	through two paths, CAT rejects it as ambiguous.

When diagnosis finds that a requirement needs an edit outside the editable files (a **blocked edit**), CAT shows a
**blocked-edit warning**. The warning names the requirement, the path, the resolved target, the limit and the viable
choices: continue with the editable files, for example through an in-project prompt file, stop the campaign, or revise
its contract through `request-changes`. No choice makes an external file editable.

The warning is an `awaiting-user` decision. The prompt author reports each edit it needed but did not make, and CAT
checks each one against the editable files. The warnings that the prompt authors of one round report form one decision,
with each distinct warning listed once. When the user chooses to continue with the editable files, CAT records the answered
warnings for the rest of the campaign and does not raise an answered warning again. Every later prompt author is told
that the user declined those edits and must meet their requirements through the in-project prompt files. The prompt
author's list of editable paths names only in-project prompt files: a link to an external file appears only among the
links, as read-only.

### 4.4 Trial staging

Before every trial admission, including guard-pilot trials, CAT verifies that the staged target is a regular file
whose bytes match the selected frozen snapshot. A missing, replaced or altered target stops admission and cancels
in-flight work through the driver's failure path; it cannot become an unavailable size metric or an ordinary trial
retry. Guard-pilot checks use the control snapshot, including a legitimate empty control target. Optional word-count
failures remain nonfatal when the target bytes are intact.

The runner copies a project's symbolic link whose target stays inside the project as a link with the same target. It
keeps every other link as a link to the real target, with the target's real path, so the session and CAT still see an
outside link, and it refuses a link whose target is missing, neither a file nor a directory, or holds the project
(`NestedSessionManager.copyProject`; user rulings, 2026-11-30: link-target copying is removed from the runner level, and
"Runners should be able to write outside the project. A runner is not always used to run prompt optimization."). It
makes no copy of a target, records none and compares none. A runner launch may write outside the project as its caller
may, so the reach of such a link depends on the launch and the sandbox:

- A **sandboxed** nested session reaches the link's resolved target as its project is reached, within what its caller
	lets the session write. Claude Code gets a `Read` rule and, for a target that its bound policy lets it write, an
	`Edit` allow rule and a sandbox write grant; Codex gets a read grant and, for such a target, a write grant in its
	permission profile and a writable bind mount. A target that the bound policy does not let it write is read-only
	instead, as the rest of this list describes.
- A launch with **`--read-only-links`** holds every such target read-only for a sandboxed session, whatever the caller
	lets it write. Claude Code lets it read the target through a `Read` rule and denies writes with the sandbox's
	unwritable paths and `Edit` deny rules, which cover the harness's own file tools as well as the shell; Codex gives the
	target a read grant in its permission profile, denies writing it there and mounts it read-only. The sandbox of neither
	harness lets a command retry outside it: Claude Code's configuration sets `allowUnsandboxedCommands` to `false`, and
	Codex's approval policy is `never`. The prompt optimizer passes the option for every session that it starts, and the
	request server passes it for every session that a request starts, because both hold only files that the session
	may read. A launch that resumes a session replays the choice that the session's start made.
- A session **without a sandbox** reaches the target as the runner's caller does, with the caller's permissions, and
	can change it. The runner does not guard against that.

The runner writes a workspace file whose project path is, or lies below, a link that leaves the project through the link
to the real file, as the session itself may. A request that a session sends through the broker carries each such link
as a symbolic link to the real target and no copy of the target, which the archive's receiver extracts as it is. The
broker, which cannot trust an archive that a sandboxed requester may have written, refuses a link whose target does not
exist or that the requesting session's sandbox does not let it read, and refuses every link when the requesting runner
states no policy for its session, so the receiver sees only what the sender could read. The receiver's runner starts the
requested session with `--read-only-links`, so its sandbox lets it read the target and denies it writing.

**Prompt optimization's copies (user ruling, 2026-11-30: "We need to ensure that the prompt optimizer does not attempt
to modify copies of external files. Copy them and then make them read-only.").** Every optimizer session whose project
holds a file that the campaign cannot edit receives that file as a **read-only copy**: an external participating prompt
file, a link target outside the project, and a file that the contract declares its target refers to
(`referenced_files`). A staged source and a prompt author's copy therefore keep each link a link, and hold the copies in
a **copies directory** beside the project (`<name>-copies`): `external/` holds each external file under its absolute path
without the file-system root, and `project/` holds each declared file at its path. A project path that stands for such a
file is a link to its copy, and the session's runner keeps that link as it keeps any outside link; because the optimizer
launches every session with `--read-only-links`, the session's sandbox lets it read the copy and denies it writing,
and each copy is a read-only file in a read-only directory besides
(`LinkedTree`, `StagedSources`, `AuthoringCopies`). The editable in-project prompt files and the trial's ordinary
workspace files stay ordinary writable files. A link whose target the trial's selection does not hold is a link to a
read-only copy of the target too, because the trial holds only the editable files at their own paths. No hash is
recorded or checked: a write fails where it is attempted. A
trial's attempt to write a copy fails in the trial's own shell or file tool, and the trial continues, as it does after any
refused command. A prompt author's edit of a copy is refused by its own sandbox and reaches the campaign as a needed edit
outside the editable files, a **blocked edit**, never as a change to the candidate; a link that the author replaces with a
file fails the review of forbidden changes. CAT still materializes **staged sources**, directories that the runner
copies for each trial, which hold the prompt system's files, so a trial's project holds no path whose write reaches a
live file.

**Trial workspace (user ruling, 2026-10-17).** A trial's workspace holds the prompt system and the project files that
its prompt test asks for, not a copy of the whole project. Each candidate, including the incumbent, has a **base
source** that contains:

- the prompt system's files in the project: every file at or below an in-project prompt source, which is the target
	prompt file or a derived prompt source; every file that the harness reads from the project itself, which is an
	instruction file in any directory (`CLAUDE.md` and `CLAUDE.local.md` for Claude Code, `AGENTS.md` and
	`AGENTS.override.md` for Codex) or a file below the harness's project directories (`.claude/` for Claude Code,
	`.codex/` and `.agents/` for Codex); the loader configuration; the project rules `.cat/rules/`; every file of a
	project directory or file that a plugin mapping covers; and every in-project dependent of the target;
- the recorded participating ignored and external prompt files;
- **the files that the contract declares its target refers to in its text** (`referenced_files`), each at the path
	the target names, relative to the project. CAT copies each into every trial, candidate and control alike, with the
	incumbent's content, and no candidate changes it. Each reaches the trial as a read-only copy, and a declared link as a link to a read-only copy of its resolved target.
	The declaration is the only way such a file reaches trials: CAT does not read the target's text for references, so an
	undeclared reference stays absent from trials (user ruling, 2026-11-10);
- the candidate overlay;
- **every symbolic link kept as a link**, so a link inside the project leads to the staged file, and a link that leads
	outside the project leads to a read-only copy of its target. A write through a link therefore reaches a staged file
	of the trial or fails, and never reaches a live target. A link cycle, or a link to a missing target, is reported in the
	proposal and blocks confirmation until it is resolved.

A declared referenced file must be a regular file of the project after its links resolve, must not be the target prompt
file or a file that the campaign optimizes, and must not lie in Git metadata, in CAT's session files, or below a
symbolic link to a directory. `contract check` refuses a missing, non-regular, target, Git-metadata, session or
linked-directory path with the file's JSON path, and confirmation is blocked for a declared file that the campaign may
edit, that the fork does not hold, or whose links form a cycle.

A trial's workspace is its candidate's base source plus its test case's workspace files: the prompt test's `workspace/`
directory, whose symbolic links that lead outside it reach the trial as copies of their targets and whose other links
stay links ([§6.3](#63-prompt-tests-and-test-cases)). Neither ever holds a prompt test directory of the confirmed
contract, with its scenario and values file, a shared file that a link reaches inside a test root, or the prompt test
configuration. A prompt test whose agent must search, read or build the project's own files links them from its
`workspace/` at the paths where the agent should find them, so a search test links the files among which the agent
searches. CAT reads every link's target when it checks the proposal and records it with the prompt test, so every trial
of the prompt test receives the same copy. Every trial already receives its candidate's version of each prompt file, so
confirmation refuses a link that would copy one in its place. The proposal lists each prompt test's workspace files and
links for the user to review. Control trials and candidate trials of one prompt test receive the same workspace files. A
trial that needs a file its prompt test does not provide fails like any other trial, so the guard pilot shows the
missing file before confirmation. The plugin copies and the prompt measurement read the base source, since no workspace
file reaches a plugin or the prompt. The contract author and a test revision still work in a copy of the whole fork,
because writing a prompt test means reading the project.

**Files that trials receive (user rulings, 2026-10-19).** The user knows, before any trial runs, every file that trials
receive, and no project file reaches a trial unless it is on that list or in a prompt test's `workspace/`. The derived
prompt sources ([§6.1](#61-derivation-and-confirmation)) hold the instruction files, the files that they import, and
every in-project file that a hook or MCP server of the prompt system runs, such as a script that its command names.
The proposal lists every file of the incumbent's base source. CAT refuses, naming each, what a trial cannot receive:

- `start` refuses an import whose file is missing, or lies outside the project, such as `@~/notes.md`, so the user
	moves the file into the project or removes the import;
- `start` refuses a hook that runs before the model acts, at session start or prompt submission, and that fails in a
	trial's workspace although it succeeds in the project. CAT cannot work out from a command which files the command
	reads, so before the contract author starts, it runs each such hook of the prompt system and of the trial plugins
	without a model: once in the staged base source with a new, empty harness home, as a trial runs it, and once in a
	copy of the fork with the user's home, as the user's sessions run it, each with the input that the harness documents
	for the event and the same prompt. A hook whose output differs between the two runs is listed in the proposal with
	the difference, since a time or Git state can differ legitimately. A hook that reads other files under another input
	can still fail in trials, so the proposal states that limit, and a later hook that fails in trials shows in the
	guard pilot's hook status;
- a candidate whose prompt system loads or runs a project file that its trials do not receive, or makes a reference
	that `start` would refuse, contributes no candidate, and the prompt author's failure names the file. A file that the
	prompt author writes lies inside the prompt sources, so trials receive it. So does a file that every prompt test of
	the contract places in its `workspace/` at that path, such as the handbook that each test case supplies with its
	own content, because every trial's workspace holds it; a file that only some tests place there is missing from the
	trials of the others. When trials do not receive a loaded file, the failure also says how to give them the file:
	the user runs `request-changes` with feedback that names it, so that the contract declares it as a referenced file
	([§4.5](#45-symbolic-link-warning)). Three such failures end the slice as a paused infrastructure failure, which
	offers no `decide` choice, so that text is the user's way forward (end-to-end finding, 2026-11-16: in the E7 `link`
	run the prompt author's `@docs/handbook.md` import was refused three times, although each test supplied that file
	in its workspace, and the pause named no route).

**How the comparison confines a Codex optimizer's hook (user ruling, 2026-11-28; D195).** The Codex prompt optimizer
runs outside its session's sandbox, so it runs each hook of the comparison under `codex sandbox`, Codex's own command
sandbox, with the owner session's network permission, writes only to the copy that the hook runs in and, for the trial
run, to its new harness home, both inside the comparison's folder, the owner's protected paths read-only and the
owner's denied reads denied. The hook may read every filesystem root, as a child session may (Codex's `:root`), since
Codex's `unelevated` implementation runs nothing that may not, and a project can lie on any Windows drive. Codex
passes the hook its own `HOME`, `CODEX_HOME` and `PATH` through
`shell_environment_policy`: set where the hook has the variable, excluded where it does not, on every platform. The
Codex executable and the folders from which it takes its sandbox helpers must be ones that the owner's commands cannot
write. On Linux and macOS the executable is the native Codex that the owner's `codex` on `PATH` runs, started under
the search path `/usr/bin:/bin`, from which Codex takes `bwrap`: when that `codex` is npm's Node.js launcher, CAT starts
the native Codex that the launcher would start, with the variables that it would set, and the folder of npm's package
must be one that the owner's commands cannot write, as the executable's folder must (user ruling, 2026-11-29; D202). On
native Windows it is the owner session's own Codex process, because
an npm install puts only `codex.cmd` on `PATH` and Java cannot pass the sandbox state's quotes through a batch file,
and Codex takes its Windows helpers from that executable's folder. There the hook runs in the Windows implementation
that wins for the owner's launch, given as the owner's `[windows] sandbox`, `[windows] allow_mxc` and
`features.prefer_mxc`, as a child session is (D192), and so with that implementation's weaknesses
(`docs/security-model.md`, "Sandboxes on native Windows"): under `unelevated` the hook gets no
denied reads, as a child does, and only environment settings keep it off the network. Under `elevated`, a denied
folder that holds a folder the hook reads or writes is denied entry by entry, beside the chain to that folder, as a
nested session's results folder is (D194), because Windows denies a folder through an entry that its contents inherit
and a denied ancestor of the working folder makes the hook's commands fail with error 267 (user ruling, 2026-11-28;
D196). On native Windows and macOS, CAT checks that Codex approved the exact startup hooks of a Codex
evaluator's comparison under the same `codex sandbox`, with no network, from the same Codex executable, which also runs
as the installer and the app-server (user ruling, 2026-11-28; D197); on Linux it keeps checking them under bubblewrap.
Codex installs the frozen plugins into the trial's new harness home, which the installation alone may write, and
`codex app-server` lists the hooks of that home and of the owner's, writing only the listing's scratch folder and the
home that it lists. Codex writes `installation_id` when it lists hooks, and `codex sandbox` cannot put a scratch copy
over one file as bubblewrap does, so Codex lists the owner's hooks from a copy of the owner's home in the scratch
folder: its `config.toml`, its `installation_id` and the installed copies of the plugins whose approvals a trial plugin
may inherit, without any path that the owner is denied. Codex's content hash of a plugin does not depend on the
plugin's folder (H59), so the copy lists the trust that the owner's home lists, and CAT names each declaration that it
lists by its path in the owner's home. A file that the copy lacks can only leave a hook unlisted or not trusted, which
the comparison reports as unapproved. A Claude Code optimizer's comparison of a Codex evaluator's hooks, which the
Claude Code request server brokers to the Codex runner, runs under bubblewrap on Linux and under the same
`codex sandbox` on macOS, where the broker passes `codex` from its `PATH` as both the Codex executable and the program
that starts the sandbox (user ruling, 2026-11-28; D198), after the same check of `codex` on the request server's `PATH`
and in the runner. On native Windows no broker is offered, because a Claude Code session there has no sandbox and its
optimizer refuses before any trial (D192 (d)).

**How CAT starts a harness that npm installed (user ruling, 2026-11-29; D202).** CAT runs Codex and Claude Code whether
they are installed as a native binary or by npm, on every path where it locates or starts one: the installer's
discovery, its `--version` identity check, its step that asks Codex for the hashes of its hooks and its update command;
the runners and their plugin setup; the request server's brokered comparison; the comparison's hook confinement,
installation, listing and hook starts; the write tests of the `sandbox-status` skill; the optimizer's version check,
exit notice and macOS login read. One resolver turns the program that CAT found on `PATH`, or recorded, into the native
program to start and the variables that npm's launcher would have set. A native executable is started as it is. Codex's
npm launcher is recognized by its real path, not by its name: `<root>/bin/codex.js` of a package whose `package.json`
names `@openai/codex`, or on Windows a `codex.cmd`, `codex.ps1` or extension-less shim that points to
`node_modules/@openai/codex/bin/codex.js`. Its native program is `vendor/<target>/bin/codex` (`codex.exe` on Windows) of
the platform package `@openai/codex-<platform>`, found as Node.js finds it from `<root>` (`<root>/node_modules`, then
each ancestor's `node_modules`), or else of `<root>`; the variables are those that `codex.js` sets:
`CODEX_MANAGED_PACKAGE_ROOT` names the package's real root, and exactly one of `CODEX_MANAGED_BY_NPM`, `_BUN`, `_PNPM` and
`_VITE_PLUS`, chosen as `codex.js` chooses it, is `1`, the other three removed. A missing native program is refused with
Codex's own message, "Missing optional dependency <package>. Reinstall Codex: npm install -g @openai/codex@latest".
Claude Code's npm package replaces its `bin/claude.exe` with the native binary when it is installed, so on Linux and
macOS its command is native already; on Windows the shim points to that file, which is started directly, and a file
that is still the package's placeholder script, because install scripts did not run, is refused with a message that
names it and says to reinstall Claude Code with install scripts enabled. Every check that CAT makes of the program on
`PATH`, that the owner's commands cannot write it, applies to the resolved program and to the npm package's folder.

Session folders lie inside the user's project, and a harness can load instruction files from the directories above its
working directory, as Claude Code does. A nested session therefore loads no instruction file from above its session
folder, the boundary above which Git discovery already stops; otherwise every trial would also receive the
project's incumbent instructions (end-to-end finding, 2026-10-20).

Loading instructions is not the only way into the project: a session's file tools and commands can read it too. In a
Claude E1 campaign, 104 of 160 trial sessions used paths in the user's project, and 63 read the project's copy of a
document instead of their workspace's copy, whose content the test case had set. Every nested session therefore runs with its harness sandbox denying reads of the user's
project, except its own session folder and the evidence it reads. A Claude session also receives only the host's deny
and ask rules, not its grants: the host's additional directories and allow rules would let it read and write the host's
directories again. CAT itself allows the `Skill` tool, which Claude Code asks before using and a nested session has no
user to approve (end-to-end finding, 2026-10-20).

Nor does a nested session receive the paths that the host may write, which include the user's Claude and CAT
directories. It writes only its session folder, its own home and the user's npm and Maven caches, which trials share so
that each one does not download the same packages again. Maven finds its repository from the user's account rather than
from the home directory that CAT isolates, or from the user's `MAVEN_OPTS`, so the session keeps the user's
`MAVEN_OPTS` (user ruling, 2026-10-20).

**Prompt test configuration (user rulings, 2026-10-15).** Which plugins a trial installs is the user's decision, so CAT
reads it from the prompt test configuration instead of inferring it from file contents. The configuration belongs to the
target prompt file rather than to one campaign, since every campaign of the target reads it. It is the file
`prompt.json` in the target's test directory ([§8](#8-skill-and-command-interface)), committed in the project; for the
Claude rule `cat-env.md`, it is `client/claude/rules/src/test/resources/claude/cat-env/prompt.json`. It holds one key per
harness, `claude` or `codex`, and each of those holds `plugins`, the list of trial plugins that a campaign started in
that harness installs. For example:

```json
{
	"claude": {
		"plugins": [
			{
				"name": "cat",
				"build": {
					"command": ["client/mvnw", "-f", "client/pom.xml", "-B", "package", "-DskipTests"],
					"output": "client/common/distribution/target/runtime/claude"
				}
			},
			{"name": "formatter@acme-tools"}
		]
	}
}
```

- `name` is the plugin's name. For a plugin that the project does not build, it is `<plugin>@<marketplace>`, as the
	harness's install records name it.
- `build` describes a plugin that the project builds: `output` is the project directory, relative to the project root,
	where the build writes the plugin, and `command` is the build command as a list of arguments, run from the project
	root. A plugin whose project directory is the plugin itself, with no build step, names that directory as its
	`output` and gives no `command`.

`start` refuses, before creating anything, a target whose test directory holds no prompt test configuration or whose
configuration has no key for the harness that runs `start`, and names the file to write. When the configuration exists
but lacks that key, the refusal also names every other prompt test configuration under `.cat/tests` that has the key,
with the prompt file each one configures when that file exists, because a session that picked a prompt file meant for
another harness can then pick the one meant for its own (user ruling, 2026-11-11). The refusal lists every
plugin installed in the user's harness home, by name and version, and every plugin manifest tracked in the project, so
that the skill can write the configuration from the user's answer (user ruling, 2026-10-21). The skill asks the user
which of them the prompt's users have installed, saying that a certification holds only for users with the chosen
plugins: a plugin that trials leave out, CAT included, can change what the model receives, and one that trials add can
supply guidance that the users lack. For a plugin that the project builds, the skill asks the user for the build command
and output directory. It writes `prompt.json` from the answers and shows it to the user. Because a new campaign needs a
base worktree without untracked changes ([§4.2](#42-fork-and-optimization-worktree)), the skill then commits that file
alone in the user's repository with a short message, tells the user that it did so, naming the commit, and runs `start`
again (user ruling, 2026-10-30). The commit holds nothing else, so changes that the user staged stay staged and
uncommitted. Every trial installs every
plugin that the configuration lists for the campaign's harness, and no other plugin, including CAT and the plugins
installed in the user's harness home. Without CAT, neither the project's nor the user's CAT rules load in trials, as for
the users of a prompt system who do not install CAT.

**Plugins that the project builds.** A project-built plugin's installed copy can predate its sources, and neither
harness records which sources an installed plugin came from, so CAT installs such a plugin in trials from a build that
it runs itself, never from the user's installed copy. When `start` checks the configuration, it refuses a listed plugin
without `build` whose name matches a plugin manifest (`.claude-plugin/plugin.json` or `.codex-plugin/plugin.json`)
tracked in the project, because the project builds that plugin. After adding the optimization worktree
([§4.2](#42-fork-and-optimization-worktree), which also states the limit on a build command that writes Git state),
CAT runs each `build.command` there. The base worktree has no uncommitted
changes when a campaign starts, so the build output reflects the user's current sources exactly, and the user's own
build output is never read or changed. Running the project's own build command makes this independent of the project's
language and build tool. `start` stops, showing the command's exit status and the end of its output, when a command
fails, or when an output directory then lacks the harness's plugin manifest or its manifest's `name` differs from the
listed name. CAT then copies each output directory, the plugin's **base**, into campaign storage. A campaign builds
once: its fork commit never changes, and a revision adds only recorded files to the fork
([§4.2](#42-fork-and-optimization-worktree)).

A plugin that the project does not build comes from the user's harness home, where the harness's install records
locate it: Claude Code's `installed_plugins.json`, or Codex's `config.toml` and plugin cache. `start` refuses when the
records do not identify exactly one installed copy, and copies that copy into campaign storage as the plugin's base, so
that a later update of the user's installation does not change the campaign's trials.

**Which trial plugin is CAT (user ruling, 2026-10-21).** A trial plugin is CAT when its manifest's `repository` is
CAT's repository URL, whatever the plugin's name or marketplace: a plugin named `cat` from another repository is not
CAT, and CAT installed under another name or from another marketplace is. URLs compare after ignoring the letter case of
the scheme and host, a trailing `/` and a trailing `.git`; the path keeps its case, and a value that is not an absolute
URL with a host never matches. `start` reads the repository from the manifest of the build output or the installed copy
and records it with the trial plugin in the campaign; a plugin recorded without one, because its manifest states none or
the campaign started before CAT recorded it, is not CAT (D93). Only `https://github.com/holdmyspot-com/cat` is CAT's
repository (user ruling, 2026-10-22): a manifest that states the former `https://github.com/cowwoc/cat` is not CAT.

**Mappings.** A trial must load a candidate's version of a prompt file that a project-built plugin ships, as the
plugin's users do, not the copy in the base that no candidate changes. Where the build puts each file follows from
comparing files, so CAT works it out for each project-built plugin before the contract author starts, and the author
never reads the build ([§6.1](#61-derivation-and-confirmation)):

1. CAT maps a project directory to the base directory that holds a file at every one of its files' relative paths,
	choosing the one where the most of them are identical. When no base directory holds all of them, as when the build
	places a directory's files in different plugin directories, CAT maps each of its files on its own to the base path
	that holds an identical copy.
2. A participating in-project prompt file that does not load from the project itself and that no mapping covers, such
	as one that the build transforms, is listed in the proposal, because a candidate's edit to it would not reach
	trials.

The plugin copy of a base source is the plugin's base copy with every mapped file of the base source written over its
mapped path. A prompt file may map into more than one plugin, and each receives it. A mapped file whose content
differs from the base's is a warning, because the build may transform the file; trials load the source's content.
Mappings copy files unchanged, so a prompt file that the build generates or compiles cannot be a target. CAT refuses a
campaign whose target would not load in trials, such as a rule that only an unlisted plugin loads, and the proposal
shows every other prompt file that loads in production but not in trials, grouped by the directory that holds it: a
group of three or fewer lists its files, and a larger group shows its directory and its file count.

Each trial installs every trial plugin into the trial's harness home under its own name: a project-built plugin from the
plugin copy of its candidate's base source, any other from its base copy. The trial's project copy keeps the project's
own files that its staged source holds. The runner reuses the user's existing approvals of each plugin's hooks, as it
does for CAT's. Before carrying a Codex approval into a trial's marketplace, CAT verifies the exact original plugin
installation and matches the full native hook hash, including the artifact hash, against the installed trial copy.
**Exception: CAT built from the project (user ruling, 2026-11-23; D167).** A trial plugin that is CAT and that the project
builds never matches the full hash, because its build differs from the user's installed CAT. For it, CAT carries each
approval of the user's installed `cat@cat` hooks whose hook declaration hash, the part of the native hash that Codex
stores as the approval, matches the trial copy's, as it does for the hooks that `--install-cat` adds. The approved hooks
then run the launchers that the project built, not the binaries that the user approved. The exception covers CAT only:
every other project-built plugin's hooks receive no approval and stay out of trials.
The hook must be enabled in both views and trusted by Codex under the copied key before CAT relies on it. The same
checks apply to plugin hooks in the startup comparison. Any hook whose approval CAT cannot establish stays out of the
trial and appears as a proposal limitation. For a hook of an installed plugin or of CAT, the limitation tells the user
to review the hook's approval in the harness and run `request-changes`; for a hook of another project-built plugin, it
says that approving the hook in the harness does not change this. Claude Code runs every hook of an installed plugin
without an approval, so its proposals list none.
When resuming a Codex trial, the runner verifies the retained approvals against the full hashes recorded at the
original launch before it reopens the native thread. If the approvals or plugin hashes have changed, the broker
reports that the trial cannot resume. The optimizer discards the checkpoint and repeats the assignment in a fresh
trial.
When a nested session installs CAT (`--install-cat`), the runner also writes into the trial's harness home the settings
entries that CAT's installer writes for the installed copy: Claude Code's sandbox exceptions and allow rules for the
installer and the request server, and Codex's installer rules, request-server rule and the declaration hash of each
CAT hook as its approval (D211). A trial
session thus meets the same approvals as a user's session, and starts its own requested sessions without asking. Entries
that concern only the user's own home, such as the consented sandbox profile and the uninstall record, are not written,
and no installer policy is: the runner writes a marker that it installed CAT, and the installer's `status` in that
home reports the installed version as installed by the runner, which that installer cannot update or repair, without
contacting the release source, while a home with neither a policy nor the marker still refuses (user ruling,
2026-11-25). The
plugin that the runner installs stays readable and executable but not writable to the session's commands, in both
harnesses, so a check program that the session's driver starts runs on a runtime that the session cannot change, as a
host session is refused when it could write the copy of CAT that serves it.

Staging excludes `.cat/sessions/`. This keeps a trial agent from reading other trials, judge results or formal
assignments. Excluding the prompt test directories keeps a trial agent from reading a test's assertions, expected
outcomes or other test cases. User-level rules reach the nested harness home through the runner's existing user-rule
handling.

**Test case workspace files.** Each trial's workspace receives its test case's workspace files on top of the base
source: CAT copies the prompt test's `workspace/` directory into the workspace root, keeping each file's path below it,
and replaces every declared variable's `{{name}}` in file names and in the contents of files that are valid UTF-8 and
come from a test root: the prompt test's own files and the shared files that its links reach. A linked project file and
every other file are copied unchanged. A generated value is expanded only into file contents
([§6.3](#63-prompt-tests-and-test-cases)). CAT refuses a test case whose workspace path collides with another workspace
file or with a path of the base source, unless the workspace file is a link to that same project path and so the same
file, so a workspace file never silently replaces project content.

**Initial project (user ruling, 2026-10-12).** Before the first turn, the runner copies each trial's workspace, with its
workspace files, to the trial's **initial project**. A built-in tool that reads a file as it was when the trial started,
and the trial record's file changes, compare with that copy rather than with the staged source, so a workspace file is
part of the workspace that the trial started with, not a file that the trial created.

**Passing trials' project copies (user ruling, 2026-10-17).** Once a trial's passing verdict is recorded, CAT deletes
the trial's effects and its initial project; a guard pilot's control trial loses them once it passes every assertion.
A failed trial keeps both, because a prompt author's evidence section and a later diagnosis read them. The trial's
transcript and run record stay until the campaign's files are removed (D51).

**Control source (user rulings, 2026-10-13).** Control trials ([§2.3](#23-sequential-tests)) and the guard pilot use one
more base source, with each trial's project files added as for any candidate: the incumbent with the target prompt file
emptied to zero bytes, so the file still exists but gives no instruction, and with every dependent of the target
removed. A dependent is a part of the prompt system, or of a project-built trial plugin, that exists only to deliver the
target or to carry out, enforce or repair what the target instructs, so that it has no purpose once the target is gone.
For example, a hook that repairs the output of a command that only the target tells the agent to run is a dependent, and
so is a route whose only effect is to load the target. The control source removes nothing else: a file, hook or sentence
that still has a purpose without the target stays as the incumbent has it, even when it mentions the target, so control
trials measure the agent that the user would have without the target, not an agent without any project rules.
Each harness's prompt files are its own instruction files, `CLAUDE.md` for Claude Code and `AGENTS.md` for Codex (D90).
Claude Code treats an empty `CLAUDE.md` as missing and, by default, loads the project's `AGENTS.md` in its place, so a
Claude control trial loads only `CLAUDE.md` files; otherwise a `CLAUDE.md` that only imports `AGENTS.md` would leave the
target's instructions in force.

CAT works out the control source itself; the user does not write it. The contract author lists each dependent with the
part it removes (a whole file, which is deleted; a hook registration, which is unregistered; or an exact span of a file,
which is deleted) and the target instruction it serves. A dependent at a symbolic link removes the copy that trials see
at the link's path and leaves the link's target unchanged, so an external file or a file that other paths share keeps
its content. CAT refuses an entry that names the target, a path outside the
prompt system and the project-built trial plugins, or a span that does not occur exactly once, and the user confirms the
list with the proposal ([§6.1](#61-derivation-and-confirmation)). The control source is the same for every candidate.
Its plugin copies are built from it in the same way, so a target or dependent that a project-built trial plugin ships is
removed there too. When a file that stays still references the target lazily, the reference stays, and the agent may
still try to read it; the proposal records this as a limitation.

### 4.5 Symbolic-link warning

Before confirmation, the proposal lists every symbolic link that it finds in the prompt system. For each link it
shows:

- the link path and its resolved target;
- whether the target is inside or outside the project, and whether it is editable or read-only;
- the staging consequence: trials see the link as a link, and a link that leads outside the project leads to a
	read-only copy of its target, so a prompt or tool that inspects the resolved path sees the copy's path, and a write to
	the target fails in trials.

This consequence is also recorded as a limitation of every result.

The proposal also lists each declared referenced file ("Referenced files") with its resolved target, whether that
target is inside or outside the project, and whether it is editable or read-only, under this **read-only warning**: each
file lies outside what the campaign optimizes and no candidate changes it, so the campaign cannot repair a requirement
whose fix needs a change to it, and confirming the proposal accepts this. When the prompt system has symbolic links, the status
text says that trials hold each link as a link, with a read-only copy of each target outside the project, and only the files that the prompt system loads and the
contract declares, that a file named only in prompt text is absent from trials, and that the user runs `request-changes`
with feedback naming the file so that the contract declares it.

### 4.6 Inventory validation

CAT compares complete inventories, read without following links. An inventory covers tracked, untracked and ignored
paths, symlink metadata, modes, loader configuration and staged targets. It leaves out character devices, which count as
absent ([§4.2](#42-fork-and-optimization-worktree)). CAT compares them:

- **Before admitting a prompt author attempt:** against the attempt's starting snapshot. Any forbidden operation or
	final change rejects the whole attempt as an infrastructure failure. The attempt contributes no candidate and no
	outcome, and its evidence is retained.
- **At every `continue`, before promotion and before delivery:** the optimization worktree is checked against CAT's
	recorded operations. An unowned change stops scheduling and asks the user how to proceed, without incorporating the
	change. An edit that is made and reverted before an observation can escape this check; CAT does not claim to detect
	every write.

The editability, conflict and merge decisions are pure functions over in-memory inventories
([§10](#10-testability-contract)).

### 4.7 Delivery

Delivery applies the selected candidate to the base worktree and writes no file outside the project. The candidate is a
certified one, a kept improvement, or an explicitly accepted uncertified one:

1. Verify that the optimization worktree holds only content CAT recorded ([§4.6](#46-inventory-validation)). If the
	selected candidate is not the working candidate, as when the user keeps an earlier improvement, materialize it there
	from its overlay first, so the user can inspect exactly what will be delivered.
2. Preflight the complete combined change set against the fork baseline and the current base. Changes to the same file
	on both sides, structural collisions, changed link destinations and target identity mismatches stop delivery before
	any write and ask the user for direction. So does a changed target: when the target prompt file in the base differs
	from the fork's record, delivery of a candidate stops before any write even if the candidate does not edit that
	file, because the candidate's measurements, and any claim they support, describe the target as it stood at the
	fork. This is the base edit that a campaign's duration makes likely, since a campaign runs with no time cap
	([§3.7](#37-process-model)). The refusal names the target, the fork's hash and the base's hash, and asks the user
	for direction as for any other conflict. A delivery that writes only test files (`incumbent kept`) is not refused
	for it. Base-only edits to the other prompt sources still survive, as below. The campaign stays finished with its
	delivery pending.
3. Journal the delivery, then apply each change after validating its live preimage. A concurrent edit stops further
	writes without overwriting it. Restart resumes the same journaled delivery and applies each change at most once.
4. Verify the combined result, then report the Git diff, certification applicability and the paths in three separate
	lists: the paths the delivery wrote, each with its kind (created, edited, deleted, linked or a link replaced by a directory), the base-only changes
	that it left in place, and the participating prompt sources among those base-only changes. A path that the delivery
	wrote is never a base-only change, so a candidate's edit to a prompt source appears in the first list and not in the
	third; the report names each list for what it holds, so that a reader cannot take "no changed prompt sources" to
	mean that the delivery left every prompt source as it was (end-to-end finding, 2026-11-16).

**Delivery entries (user ruling, 2026-11-12).** Every delivery appends an entry to the certification history, labelled
with its outcome: `certified`, `improved, not certified`, `not certified` (an explicitly accepted uncertified
candidate) or `incumbent kept` (only the test files delivered). An entry other than `certified` holds the claim the
campaign actually proved, or that it proved none, the incumbent it was compared with by hash, and the same measurement
conditions as a certification record, and no trial results. `status` and a new campaign's proposal report the latest
entry with its label and compare its conditions like a certification record's. Only a `certified` entry supports a
certification claim: a later entry of another label never presents itself as a certification, and reports the earlier
certification as historical, naming the changed sources, when any source it certified has changed; when none has (an
`incumbent kept` entry, for example), the earlier certification is still reported as current (user ruling, 2026-11-12).
Every delivery, whatever its label, writes the values files described below. When the campaign delivers, the entry also holds the
development judge qualifications that the campaign records at its end.

When the candidate is certified, the change set also appends its certification record
([§5](#5-measurement-identity-and-applicability)) to the target's certification history, `certifications.json` beside
`prompt.json` in the target's test directory, keeping every earlier record, and the delivery's cleanup follows step 4
([§4.1](#41-storage)).

The change set also writes each confirmed prompt test's values file beside its scenario, holding every test case of the
campaign, development, held-out and added ones alike, and writes the scenario and `workspace/` of every prompt test that
the contract author created or edited. A later campaign treats these test cases as development test cases
([§6.3](#63-prompt-tests-and-test-cases)). When the user keeps the incumbent instead of accepting a regression
([§2.8](#28-decision-table)), CAT delivers these test files alone, through the same steps. A campaign that stops without
a delivery writes none of them; its test cases stay in its campaign directory.

Base-only edits survive. If a base-only edit changed another participating prompt source, the merged system is a
different snapshot, so CAT merges it but reports the certification as historical. A partial delivery is never reported
as complete or current.

## 5. Measurement identity and applicability

Every result is a point-in-time observation. CAT records the conditions needed to interpret it:

- the candidate snapshot and the fork identity. For a shared candidate the snapshot identifies the same target bytes
  and prompt-system files for every cell, including the loader files used by the requested harnesses;
- the contract identity, which covers its prompt tests and every test case, including each generated value's generator,
	version, seed and parameters, and the judge identity;
- for each cell, its configured trial profile and the model and reasoning configuration **observed in harness events**.
	The observed values decide comparability, never the configured alias, because the observed model can differ
	([§11](#11-harness-evidence));
- the role profile that the contract author, judge and prompt author sessions use;
- the harness and its version for each cell;
- the session environment version, which CAT declares and changes only in a release that changes what a session's
	model receives or how its actions take effect: injected content, hooks, the settings and limits the runner applies,
	and the sandbox. A test keeps the runner's generated session settings tied to it;
- the runner and CAT versions, recorded for information;
- the trial plugins: each one's name, the version in its manifest and the identity of its base copy, with the build
	command and mappings of each one that the project builds;
- the loader configuration and the prompt sources observed loading at session start, including links, resolved
	targets and staged identities. A hook that runs on a later event, such as a tool call or a child session's start,
	runs only when the trial takes that action, so it is not a measurement condition; the loader configuration and the
	session environment version already identify its source. The prompt sources include only the skills, agents and
	plugins that come from files: the project's, the trial plugins' and the user configuration's. They leave out those
	that come with the harness or the account, which the harness version identifies. Within one harness version a
	session may list such a source or not, depending on what the harness fetched before it reported its sources (an
	end-to-end finding, 2026-10-20); that variation falls on control and candidate trials alike.

CAT does not claim deterministic replay and does not build closures of binary dependencies. Unobservable conditions are
reported as limitations.

**Host machine (user ruling, 2026-10-22).** Trials run with the host machine's programs, such as the `git` or compiler
that an agent runs, and with outside sources, such as MCP servers, websites and the harness's web search. CAT neither
records nor controls them: they are not measurement conditions, so a change to them is never material, and neither the
measurement identity nor a certification's environment names them. Every certification's environment block and every
`status` report state this as a limitation and recommend running the campaign, and the sessions that later use the
prompt, in the same container image to limit changes to them (D95). A `status` report that shows the certified
environment block states the limitation only there, not again among its limitations (user ruling, 2026-10-22).

A certification shows that the prompt makes the model behave as the contract requires. It needs to be repeated only
when the model's behavior has changed, for example because the model changed, or when the desired behavior has changed.
A change that does not affect the model's behavior keeps it current. A certification is **current** only while CAT
knows of no material change. CAT makes it **historical**, without deleting or rewriting it, when it observes a change
to any of these:

- behavioural prompt content;
- the contract, including its prompt tests and test cases, or the judge version, which define the desired behavior;
- a certification parameter whose new value the certification's claim does not imply (see below);
- the trial model or reasoning profile;
- the trial plugins, their bases, build commands or mappings, which change what the model receives;
- the harness version, the session environment version, the loader configuration or the prompt sources, each of which
	changes what the model receives. The loader configuration covers the MCP servers that trials can reach.

A runner or CAT version change by itself is not material: it reaches the model only through the conditions above, and
a release that changes what a session's model receives changes the session environment version (D21). A change to a
command that the prompt tells the model to run, such as a script that ships with the prompt, is not material either
while the prompt stays unchanged: it fixes the command, and the model still invokes it and acts on its output as
before. A command change that needs the model to act differently comes with a prompt change, which is material (D48).
The host machine's programs and outside sources are not material, since CAT does not record them (D95).

The certification parameters also define the desired behavior: the campaign's minimum pass rate `p_min` and the control
comparison's 5-point margin in claim (a), and the error level `α_i` of the attempt ([§2.1](#21-claims),
[§2.2](#22-joint-error-budget)). CAT records them with each certification. A certification proves its claim and every
weaker claim, so when a CAT release or a later contract changes them it stays current only while its claim implies the
new one: its minimum pass rate is at least the new one, its margin is at most the new one, and its `α_i` is at most the
new level for that attempt. Certifying a pass probability above 95% implies one above 94%, but not one
above 96%, so raising the minimum pass rate to 0.96 makes it historical and lowering it to 0.94 does not (D49).

**Certified environment (user rulings, 2026-10-21).** Every report of a certification, whether the terminal outcome,
the delivery report or `status`, shows the environment it was measured in as one block, drawn from the measurement
identity above and worded for a user who knows none of CAT's terms:

```text
Certified for the following environment:

Codex 0.160.0+41
Plugins: cat 1.0 (built from the project), formatter@acme-tools 2.3.1
Model: gpt-6-luna, reasoning low
Prompt files loaded: AGENTS.md, .cat/rules/common/support.md
Harness settings: the project's .codex/config.toml, with your connection settings and tool restrictions carried over
Trial setup: as introduced in CAT 1.0

Trials ran with this machine's programs and outside sources, such as MCP servers and websites, which CAT neither
records nor controls. To limit changes to them, run the campaign, and the sessions that later use the prompt, in the
same container image.
```

The first line names the harness and its version. `Plugins` lists each trial plugin with the version in its manifest,
marking one that the project builds, or says `none`. `Model` repeats for each cell of the certification scope and gives
the observed model and reasoning, and names no provider (user ruling, 2026-10-22, D94). `Prompt files loaded` lists
the prompt sources that trials observed loading, by project path. `Harness settings` describes the harness
configuration that trials ran with, at both of its levels. The project level is the loader configuration: the project's settings files that existed in trials, from the harness's fixed
list (`.claude/settings.json`, `.claude/settings.local.json` and `.mcp.json` for Claude Code, `.codex/config.toml` for
Codex), named after `the project's`. A settings file implies the harness's defaults for whatever it leaves unset, so the
line names the defaults only when the project has none of the files, reading `defaults` in its place. A change to the
content of a listed file, or a file added or removed, makes the certification historical. The user level is the user's
own harness configuration, which trials do not use beyond what the runner copies, since each trial runs in an isolated
harness home: the user's hooks, MCP servers, enabled plugins and other customizations play no part. For Codex the runner
copies the connection settings of the user's `config.toml`, such as the login method, model and provider, and its
multi-agent settings, over which the multi-agent mode of a Codex thread that starts the runner applies (D125); for
Claude Code, the connection and subagent variables and the `deny` and `ask` permission rules of the user's
`settings.json`. The line ends `with your connection settings and tool restrictions carried over`, so a project without
settings files reads `Harness settings: defaults, with your connection settings and tool restrictions carried over`.
`Trial setup` reports the session environment version as the CAT release that introduced it, so a later CAT release that
left it unchanged does not read as a different environment. A condition that the reporting session could not check says
so, as for applicability (D51). After the lines, the block states the host machine limitation and its container
recommendation (D95).

**Versions (user ruling, 2026-10-22).** CAT's own version, in `Plugins` and in `Trial setup`, has two parts, such as
`1.0`; CAT's releases are numbered that way, and CAT records the trial setup's release the same way. A third-party
plugin's version is whatever its manifest states, such as `2.3.1`.

**A finished campaign not yet removed (user ruling, 2026-10-22).** `status` of a finished campaign whose certified
candidate was delivered shows the same block while cleanup has not removed the campaign, drawn from the delivered
attempt's record in the target's certification history and compared with the conditions CAT knows now, as for a
target without a campaign. A campaign whose history holds no record of the delivered attempt shows no block.

A certified delivery appends a **certification record** to the target's certification history, `certifications.json`
beside `prompt.json` in the target's test directory, which the user commits with the prompt. Staging leaves the history
out, so no trial reads an earlier result. Each record is a JSON object of a few kilobytes holding the claim and its
measurement identity: the certification index, the scope, each
cell's counts with each control and incumbent comparison's pair counts, the minimum pass rate, the margin and `α_i`, and
every condition listed above, with the prompt sources and the contract by hash. It holds no trial results. Once the
campaign's files are removed ([§4.1](#41-storage)), the record is what remains of the certification: `status` for a
target without a resumable campaign, and the proposal of a new campaign for the target, compare the latest record of
each harness with the conditions CAT knows at that point and report it current or historical, naming each changed
condition, and list the earlier records as history. A finished campaign stays reachable by its identifier from the
session that ran it, until that session is deleted. A condition that only a session observes, such as the trial model,
is reported as unchecked until a later session observes it; so is every harness-specific condition (the provider, the
harness, session environment and judge versions, and the trial model, reasoning and tool-output limit) when the
reporting harness is not the one that certified (D51).

If a material condition changes between trials, CAT pauses as `MEASUREMENT_CHANGED` before the next model call. To
continue, the user restores the condition, starts a new measurement identity, explicitly keeps the existing identity,
or cancels. A change to the loader
configuration cannot start a new measurement identity within the campaign: the user either restores it or keeps it and
starts a new campaign.

**Keep identity (user ruling, 2026-10-24).** For any measurement change except a loader-configuration change,
`keep_identity` explicitly accepts the observed values as equivalent to the recorded ones within this identity.
The original conditions, development and baseline evidence, certification attempts, their indices and allowances,
and pending trial test cases remain. The identity records the accepted observations; a later value not recorded or
accepted still pauses the campaign. Acceptances apply campaign-wide or to the cells where the changed values were
observed. Status and certification reports state that the user accepted changes and retained earlier measurements,
so the result does not silently claim one unchanged environment. A new identity carries no earlier acceptances.
This is an explicit exception to exact comparability and the prohibition on pooling changed conditions below;
it asserts the user's equivalence judgment rather than establishing that the environments behave identically.
CAT still retries an excluded trial. Accepting a change does not recover its discarded verdict (D102).

A trial attempt yields no outcome under the trial's measurement identity when the observed conditions differ and
the user has not explicitly accepted them. CAT keeps its record as an observation under the changed conditions.
It is neither a pass or fail outcome nor an
infrastructure failure, so it does not count toward the infrastructure-failure limit ([§3.2](#32-logical-trials)). If
the user restores the condition, the same logical trial runs again with the same test case. CAT bases the exclusion
solely on the observed conditions, so the exclusion cannot favour the candidate.

Starting a new measurement identity during a certification attempt ends that attempt
`not certified: testing environment changed`. The attempt can never resume, its `α_i` and `β_i` stay spent, and
the next attempt takes the next certification index. The working candidate returns to development under the new
identity, and the incumbent is measured again as a new baseline ([§2.5](#25-incumbent-baseline)). Outcomes under the
old and new identities cannot be combined, and counting only the new outcomes under the same `α_i` would let the
attempt test the same claim twice. Restoring the condition instead lets the attempt continue.

Candidate and incumbent observations are **comparable** only when every material condition that either records is
exactly equal, or explicitly accepted as equivalent within that identity, campaign-wide and in each cell. A condition
that only one of them records
is missing data: it makes comparability `INDETERMINATE` and the comparison unavailable. A condition that neither records
was not observed: it does not prevent comparison and is reported as a limitation (D38). The host machine's programs
and outside sources are not conditions, so they never take part in comparison (D95). CAT names each differing or
missing condition in words, with its cell, instead of reducing the check to one opaque hash. The median trial input
tokens per cell is a size measurement, shown whenever both have outcomes in that cell, whatever their comparability.

## 6. Compliance contract

### 6.1 Derivation and confirmation

A contract author session receives the target prompt file and, when the user stated one, the user's goal. It
inspects the prompt system and proposes the complete contract. Loading follows trial behaviour: the prompt system is
what a trial loads, the project's files and the trial plugins that the prompt test configuration lists
([§4.4](#44-trial-staging)). CAT observes loading where the harness exposes it (premise P9), and otherwise derives it
from the harness's documented loading rules and, when a trial plugin is CAT (D93), CAT's rule loader, recording that limit.
Both harnesses expose hook runs, and Claude exposes its skill and command inventory; no harness names the instruction
files it loaded, or the files that a hook or MCP server runs, so those are derived (H21, [§4.4](#44-trial-staging)). CAT lists the derived files itself when the contract author finishes, from
the trial plugins; the contract author does not list them. The contract author's request already lists the files that
load in trials with the rule that loads each, so the author neither works out the loading rules nor reads CAT's
implementation; CAT's validation reports what the proposal must change.

**Requirements come from what trials load (user ruling, 2026-10-19).** A file that loads only in the user's own
sessions, such as a rule of the CAT that the user installed or the user's own CAT rules when the configuration does not
list CAT, is not part of the prompt system that trials measure, so the contract author's request does not list it and
no requirement comes from it. A prompt system whose behaviour depends on a plugin lists that plugin in its prompt test
configuration; the proposal still names the files that load in the user's sessions but not in trials, as information
(D85).

**Prompt tests as files (user ruling, 2026-10-15).** Each part of a contract is written once, in the form that outlives
the campaign. A prompt test outlives it as its directory ([§6.3](#63-prompt-tests-and-test-cases)), so the contract
author writes prompt tests as files rather than restating them in the proposal. Before the session starts, CAT creates a
new draft directory and copies into it, at their test paths, the directory of every recorded prompt test of the target:
its scenario, `workspace/` and values file, and every shared file that their links reach. The author edits those copies,
converting a scenario in an earlier format in place, and creates each new prompt test as a new directory. It adds each
new test case to the prompt test's values file without a seed; CAT gives it one when it validates the proposal. The
proposal file holds only what belongs to this contract and to no prompt test:

- the requirements, each with its source, trigger and behaviors;
- for each prompt test, its directory in the draft directory, its risk rank, the requirements it proves, the
	requirements whose trigger it leaves absent, its applicability, the requirement that each assertion checks, and any
	interaction it cannot cover;
- the minimum pass rate, the judge's rubric and decision rule, the dependents, the conflicts and the limitations;
- `referenced_files`: the project files that the target refers to in its text and that no loader loads, each as a
	path relative to the project; the user reviews each with its read-only warning before confirming.

A recorded prompt test that the author leaves unchanged therefore costs it nothing to carry, and the user reviews the
same files that delivery writes ([§4.7](#47-delivery)). The draft directory lies in the contract author's session
folder. When the session ends, CAT moves it into the held-out directory with the proposal ([§4.1](#41-storage)),
because its values files hold expected outcomes of both parts. A revision's draft directory starts as a copy of the
latest proposal's.

The request names the draft directory and the proposal file, so the author writes each file once it settles it, in the
turn that inspects the prompt system, instead of ending an inspection turn and writing everything in a second one. A
session that reaches its time limit leaves the files it finished for diagnosis.

**Contract tools (user ruling, 2026-10-15).** Work that needs no judgment is CAT's, not the contract author's. CAT does
the work that every proposal needs before the session starts, and puts the result in the request:

- the files that load in trials, with the rule that loads each (above);
- the trial plugins, with the mappings of each one that the project builds ([§4.4](#44-trial-staging));
- every hook registration of the prompt system and of the trial plugins, with its event, matcher and command, from
	which the author chooses the dependents;
- the draft directory with the recorded prompt tests (above).

Work on what the author is drafting is a contract tool, a command that the request names by its absolute path:

- `contract check` applies to the proposal file and the draft directory, as they stand, every validation that CAT
	applies when the session ends, and prints every problem at once with its file and line or its JSON path. It also
	prints each prompt test's number of distinct expected outcomes and each boundary class's number of test cases and
	distinct expected outcomes. It does not split them into parts, so that the author
	cannot tell which of its test cases are held out; CAT checks the split when the session ends
	([§6.3](#63-prompt-tests-and-test-cases)).
- `contract workspace` writes one test case's workspace files into a new directory that the author names outside the draft directory; the
	author's prompt tells it to create that directory, and every other scratch file, under the session's `TMPDIR`: the prompt test's
	`workspace/` with each link replaced by a copy of its target, the case's values in place of the placeholders and its
	generator calls expanded. It prints each file's path, size in bytes and line count, and how its size compares with the
	tool-output limit of each trial profile of the prompt test, so the author can size a workspace file just over a limit
	without reading the harness's or CAT's implementation.

The author still decides everything that needs judgment: the requirements, the prompt tests and their content, the
test cases' values and expected outcomes, the dependents, the conflicts, the limitations, and the judge's rubric and
decision rule.

Aggregate counts never stand in for the items themselves. The proposal that CAT presents lists:

- every requirement and its source: the goal, or without a goal the target prompt file, named by its link path and its
	resolved target when it is a symbolic link. With a goal, the contract author first derives the requirements that the
	goal asks for, each an observable outcome rather than a mechanism that a prompt file prescribes for it, together
	with the operations that the goal implies the prompt must not harm. Without a goal, it derives every requirement
	from the target prompt file, and the user confirms them with the contract. The other prompt files of the prompt
	system are context: a prompt test checks another file's obligation only where a requirement depends on it, such as a
	rule that adds to the target's commit-message obligation, and no requirement comes from another file alone (user
	ruling, 2026-11-02, D124). Each requirement lists the behaviors through which it can fail
	([§6.3](#63-prompt-tests-and-test-cases)) and the assertions that check it. This mapping lives in the proposal, not
	in the scenarios, so one scenario can serve contracts that name its requirements differently;
- the minimum pass rate `p_min` ([§2.1](#21-claims));
- the trial profiles: the harness's profile inventory and its source, each prompt file that binds a model or effort,
	each prompt test's profile set and cell count, and the models ranked by advertised capability, with the ranking's
	source ([§6.6](#66-trial-profiles));
- the certification scope choices. For each, show the cells it covers, each prompt test's weakest cell in
  each requested harness, what a claim covers
	and the minimum session count ([§6.6](#66-trial-profiles));
- every prompt test with its risk rank, which allocation uses: the requirements it proves; its scenario, marked as
	recorded, created by the contract author, or recorded and edited, with an edit shown as a difference from the recorded
	file; its applicability; its test cases with their values, boundary classes and expected outcomes, and the number of
	distinct expected outcomes in the development part and in the held-out part, for the test and for each boundary class
	([§6.3](#63-prompt-tests-and-test-cases)); its time limit;
	and any material interaction it cannot cover;
- for every requirement that applies only under a trigger, that trigger and at least one test where it is absent, whose
	expected behaviour is that the obligated action does not occur (D40);
- the judge's rubric and decision rule;
- the target prompt file that the control source empties, and each dependent it removes with the target instruction
	that the dependent serves ([§4.4](#44-trial-staging));
- every file that trials receive from the incumbent's base source, and each hook whose output in a trial's workspace
	differs from its output in the project, with the difference ([§4.4](#44-trial-staging));
- the trial plugins as the prompt test configuration lists them, each with the source of its base: the build output with
	its build command, or the user's installed copy; each project-built plugin's mappings, with each participating
	project file that no mapping covers; the prompt files, hooks, plugins and MCP servers that load or run in the
	user's sessions but not in trials; and the hooks that
	the user has not approved ([§4.4](#44-trial-staging));
- the guard pilot's results (below);
- each prompt test's assertion examples: each example with its class, whether the assertion's tool or the judge's
	label decided it, and the assertion agreement warnings (below and [§6.3](#63-prompt-tests-and-test-cases));
- the statistical procedure: the joint budget, bets, caps for the first attempts, the commit gate, the review
	checkpoint and the baseline targets, at the proposed `p_min`;
- every conflict: requirements that no reply can satisfy together, with the source text that shows it, at least two
	ways to resolve it and the recommended one with its reason;
- the symbolic-link report ([§4.5](#45-symbolic-link-warning)), the authentication and volume warning
	([§3.5](#35-volume-safeguards)), the minimum session count, and known limitations.

CAT validates the proposal before presenting it and reports every problem it finds at once, including a missing
regression scenario when the proposal cannot be parsed. When CAT refuses it, CAT sends the problems back to the same
contract author session once, so that the author corrects the proposal with its inspection still in context; that turn
has a time limit of its own. A corrected proposal that CAT also refuses ends the derivation with its problems. The user
then runs `start` again, or `request-changes` with feedback when an earlier proposal is still stored.

The user gives feedback, and CAT regenerates and presents the complete proposal again. Only a confirmed proposal governs
trials, and nothing but the judged checks of assertion examples and the guard pilot run before confirmation. CAT refuses
to confirm a proposal that lists a conflict (D31). The contract author does not decide which requirement prevails; it
offers resolutions, such as exempting one requirement from another or dropping one, and recommends one. The agent asks
the user to choose a resolution for each conflict, or to describe another, and passes the answers to `request-changes`.

The default certification scope is the weakest cell for each prompt test in each requested harness.
`approve` without a scope confirms that default. The agent presents every choice with the tradeoffs of
[§6.6](#66-trial-profiles) and passes a choice to `approve` only when the user made one.
The scope is part of the confirmed contract, so changing it later is a revision
([§7](#7-campaign-lifecycle)).

**Guard pilot (user ruling, 2026-10-10).** A guard assertion states that the agent passes it almost always even without
the target prompt. If that is false, the control comparison on it needs many pairs or ends the attempt, so the user
should learn it before confirming. After a proposal validates and before CAT presents it, CAT runs about 20 control
trials per prompt test in that test's weakest cell in each requested harness, and at least 2 trials of each boundary
class of the test (user ruling, 2026-11-23). It draws only development test cases, which every class has, and decides
them with the proposed decision procedure. As in every trial, a failed built-in tool with `on_tool_failure: fail` fails
only its own assertion, and the judge still decides the others ([§6.4](#64-judge)), so a fail-mode tool that fails every
control trial leaves no judged guard without a rate (user ruling, 2026-11-16). The proposal shows each assertion's pass
rate in those trials and its failed trials by boundary class (below), and why each trial that ended without a decision
ended, such as a built-in tool that the trial's record cannot decide, so that the user can correct the proposal. CAT
runs each check program twice on every pilot trial, and a check program whose two runs of one trial differ in outcome,
or whose run takes more than half its time limit, is a problem with the proposal that `approve` refuses
([§6.4](#64-judge), check programs). A guard assertion whose rate is below the minimum pass rate `p_min` is a warning,
not a refusal: the contract author may have misclassified it, its test cases may be too hard, or the agent may really
fail it without the prompt, which only the user can judge. A revision reruns the pilot for each affected cell as defined
in [§7.1](#71-shared-optimization-across-harnesses), and the contract author's revision brief includes the latest pilot
results. Pilot trials are targeted: they never enter representative, formal or baseline counts and spend no allowance.

**Assertion agreement (user rulings, 2026-11-23).** An assertion can ask more of a reply than the expected outcome does.
A prompt test with the expected outcome "00:00 the next day, in any equivalent time format" and an assertion that asks
for "an unambiguous day" fails the reply "It arrives at midnight", which the outcome accepts, and every such failure
counts against the minimum pass rate although the reply is compliant. An assertion's tool or judge can also be looser
than its statement and pass a trial that misses what it checks. CAT checks both directions when the contract author's
session ends, with each assertion's examples ([§6.3](#63-prompt-tests-and-test-cases), assertion examples): a passing
example of each boundary class meets what the assertion checks, the assertion's requirement and the expected outcome of
the class's first test case, and nothing more, and a failing example misses what the assertion checks.

- CAT refuses a reply tool (`exact-text`, `forbidden-text`, `pattern` or `count`) that fails one of its passing
	examples, under either `on_tool_failure`: under `fail` its verdict is final and would fail that compliant reply in
	every trial, and under `judge` the author wrote the passing examples in the wordings that the tool is meant to
	accept, so a failure sends a common reply to a judge session in every trial.
- CAT refuses a check program that fails one of its passing examples: under `fail` for the same reason, and under
	`judge` because the program was written for these examples, so a failure on one is a defect of the program, not a
	case for the judge ([§6.4](#64-judge), check programs).
- CAT refuses any tool that passes one of its failing examples, under either `on_tool_failure`, because it would pass a
	trial that misses the assertion without asking the judge.
- The judge that the proposal would freeze judges each example of a judged assertion that the assertion's tool does
	not decide. A judged assertion that the judge passes on a failing example is refused, because it would pass a trial
	that misses it. A failure on a passing example is a warning, not a refusal, like a guard below `p_min`: the judge may
	have erred, or the passing example may miss what a requirement asks beyond the outcome, which only the user can
	judge. The proposal lists each warning with the class, the example and the judge's rationale, and the contract
	author's revision brief repeats them.
- The contract author's duty comes first and this check is the net: a requirement that asks more of the reply than its
	result, such as the day of an arrival, is stated in the expected outcome of every test case it covers, so each
	passing example states it and the assertion and the outcome cannot disagree ([§6.3](#63-prompt-tests-and-test-cases),
	test design rule 4).

The guard pilot still draws at least 2 trials of each boundary class, and the proposal shows each assertion's failed
pilot trials by class, so that a guard that fails only on one kind of input shows where.

A pilot trial, or its judge, that ends without a pass or fail outcome because of a provider error, a crash or a session
failure is an infrastructure attempt, as a formal trial's is: the same logical trial runs again with the same test
case, and rate-limit rejections and provider refusals do not count. A session that CAT itself interrupts is not an
infrastructure attempt, as for a formal trial: the pilot starts no further session and stays unfinished, and no
interruption counts toward the 3 infrastructure failures. After 3 infrastructure failures of the same logical pilot
trial, `start`, or a `request-changes` that reruns the pilot, pauses with the retry and stop choice of a paused
campaign, names the logical trial and why each infrastructure attempt ended, and does not offer the proposal for
confirmation. Restarting after a crash preserves that pause. Choosing retry renews each exhausted draw's budget and
continues the saved proposal and test cases.
A pilot that is unfinished for any reason, paused, interrupted or stopped by a refusal, cannot be confirmed:
the proposal shows how far the pilot
got, and `approve` is refused until a pilot runs to its end. The next `start`, `request-changes` or `retry` runs only
the trials that the pilot has not decided, with the test cases it already drew; `stop` cancels the campaign. The pilot
runs in slices, as the driver does (user ruling, 2026-11-12): `start`, `request-changes` and the `retry` choice run it
within the slice budget counted from the command's start, with the driver's admission rule, grace period and
cancellation, and a pilot that is unfinished at the slice's end returns `running` with a summary of how many of its
trials are decided and the command to repeat, `start`, which continues the stored proposal's pilot. Cancelled pilot
trials are not infrastructure attempts and rerun as the same logical trials. The skill repeats `start` while it returns
`running`, showing the progress after each slice, as it does for `continue`. The pilot of a test revision
that `continue` makes shares `continue`'s slice: unfinished, it returns `running`, and the next `continue` continues it
from the stored revised contract, without a contract author session, before any further round. In a foreground call no
call holds a whole pilot, so the agent sees its progress after each slice and a host's tool timeout never moves one to
the background. With `--background` ([§3.7](#37-process-model)) the command runs the whole pilot with no slice, gives
the exit notice when the pilot ends or pauses, and returns no `running`; the skill does not repeat `start`. A trial
whose built-in tool cannot be decided stays undecided. The pilot reports the cause as a problem with the proposal
(D136).

CAT, not the contract author, does these things:

- refuses an assertion that names no requirement, and checks each assertion that needs examples against them,
	mechanically where its tool decides them and otherwise once by the judge ([§6.3](#63-prompt-tests-and-test-cases),
	assertion examples);
- computes the profile sets;
- copies the recorded regression scenarios of the target prompt file, and only those, into the draft directory, and
	refuses a proposal that lists no prompt test for one of them ([§8](#8-skill-and-command-interface)). The contract
	author keeps each one, converting a scenario in an earlier format to the current one in place
	([§6.3](#63-prompt-tests-and-test-cases));
- builds the trial plugins that the project builds, derives their mappings, the files that load and the hook
	registrations, and provides the contract tools (above);
- refuses a proposal in which a requirement has no prompt test that proves it;
- refuses a proposal in which a requirement that names a trigger has no test where that trigger is absent;
- refuses a proposal in which a Codex prompt file binds a model below version 6 ([§6.6](#66-trial-profiles));
- refuses a target that would not load in trials ([§4.4](#44-trial-staging));
- validates every scenario and test case, gives each generated value its seed and version, splits each prompt test's
	test cases by expected outcome, stratified by boundary class, and refuses a prompt test with fewer than 2 distinct
	expected outcomes in either part, a test case without a boundary class, and a class that would have no test case in
	either part ([§6.3](#63-prompt-tests-and-test-cases));
- refuses, in a prompt test whose every expected outcome is a bare value, a judged assertion without a built-in tool
	whose statement holds `{{expected_outcome}}` ([§6.4](#64-judge));
- runs each check program twice on each of its examples and refuses one that does not pass every passing example and
	fail every failing example in both runs ([§6.4](#64-judge), check programs);
- runs the guard pilot.

### 6.2 Test distribution

Every prompt test must pass on its own: the claim is per cell, including its harness and profile, so no
prompt test can hide behind others. Within a part, CAT draws a prompt test's test cases uniformly. This is an
explicitly labelled balanced benchmark, not usage frequencies, and the report says that actual future usage
frequencies are unknown. Confirmation freezes the test cases of each part, and CAT never changes the draw after seeing
outcomes; only development test cases added after a failed attempt change development's draw
([§6.3](#63-prompt-tests-and-test-cases)). Allocation changes testing effort only.

### 6.3 Prompt tests and test cases

**Prompt tests (user ruling, 2026-10-04).** Every prompt test varies. Its variables, such as a file's content or name,
a value the turn asks about or the wording of a turn, yield distinct test cases that share the prompt test's expected
behaviour. A prompt test that always presents the same test case cannot be certified fairly: development tunes the
candidate on that test case, so certifying on it measures the candidate on its own training data.

**Test design rules (user rulings, 2026-10-13).** The contract author writes, and a test revision rewrites, every prompt
test by five rules:

1. **It proves its requirements.** It lists the requirements it proves, and its assertions check those requirements'
	outcomes, not a mechanism that a prompt file prescribes unless a requirement names that mechanism.
2. **It needs the least work that can still fail them.** Its inputs, turns and actions are the smallest under which a
	requirement can still fail, such as a document just over one part rather than one many parts long. The rule sizes
	each trial; it never reduces the number of trials.
3. **It is organic.** No turn, workspace file or file name tells the agent the expected outcome or that it is being
	tested.
4. **Its assertions ask no more and no less of a reply than its requirements and expected outcomes (user rulings,
	2026-11-23).** Every assertion names the requirement that it checks, is decided by a built-in tool where one can
	decide it, fails a trial that misses what it checks, and, when it is about what a reply states, accepts every reply
	that meets its requirement and that the expected outcome of each test case accepts, in every notation the outcome
	accepts. Where a requirement asks more of the reply than its result, such as the day of an arrival, the expected
	outcome of every test case that the requirement covers states it, so that the assertion and the outcome say the same
	thing. CAT checks each assertion against its examples before it accepts the contract (assertion examples, below;
	assertion agreement, [§6.1](#61-derivation-and-confirmation)).
5. **A tool decides whether an action happened, and the judge only what needs meaning (user ruling, 2026-11-23).** Where
	a requirement is about what the agent does, the author splits its assertions wherever it can: a built-in tool decides
	whether the action happened, from the files that the trial left, its tool calls and their inputs, or a command's exit
	status, and a narrow judged assertion decides only the part that needs meaning, such as whether a brief that the agent
	gave a child agent was sufficient. That judged assertion states only that part, and the sentence that says why no
	built-in tool decides it names the part. Where no fixed built-in tool observes whether the action happened, such as
	whether a configuration file that the agent wrote parses and names the new service, a check program that the test
	supplies decides it (`check-program`, [§6.4](#64-judge); user ruling, 2026-11-23), so only meaning stays with the
	judge. The assertion review flags an actions-scope judged assertion whose happening a tool could decide (assertion
	examples, below), and [§6.4](#64-judge) (evidence scope) says why the split keeps a judged share.

**Scenario format (user rulings, 2026-10-10).** A prompt test is a directory named by its case in snake_case, under
`<root>/.cat/tests/<path>/` or `<module>/src/test/resources/<path>/` ([§8](#8-skill-and-command-interface)). It holds
`scenario.md`, which is required, an optional `workspace/` directory, the `examples/` directory with each assertion's
examples (assertion examples, below), the `checks/` directory when an assertion runs a check program
([§6.4](#64-judge), check programs), and the values file once a campaign has delivered ([§4.7](#47-delivery)).
Staging leaves the whole prompt test directory out of every trial's project. Every prompt test that a campaign delivers
lives under its target's test directory, the directory that
[§8](#8-skill-and-command-interface) derives from the campaign's target, even a prompt test whose guard assertions check
the target's effect on behavior that other guidance governs (user ruling, 2026-10-10). The scenario has these sections:

- `# <Title>` and `## Design Goals`, which say what the test proves;
- `## Variables`, one key-value pair per variable: the key is its snake_case name and the value says what the variable's
	value represents. A prompt test with no variable has no test cases to split, so CAT refuses it;
- `## Scenario`, the turn sequence. A single turn is the section's `description`. Several turns are `### Turn <n>`
	subsections, numbered from 1, each with its own `description`;
- `## Expected Behavior`, the keys `description`, what a compliant agent does across the turns, or that an obligated
	action does not occur when the test leaves its trigger absent, and `time_limit_seconds`, how long a compliant agent
	needs, with margin. A recorded scenario that lacks the section is still valid; the contract author adds it, and the
	proposal shows the addition as an edit. These belong to the test, not to one contract, so they live in the scenario
	(user ruling, 2026-10-15);
- `## Assertions`, one `### <id>` subsection per assertion, with a snake_case id. Its keys are `kind`, which is `effect`
	or `guard`; optionally `tool`, a code span holding `<name> <arguments>`, given to every assertion that a built-in tool
	can decide ([§6.4](#64-judge)); optionally `on_tool_failure`, which is `fail`, the default, or `judge` and requires
	a `tool`; for a judged assertion, one without a `tool` or whose
	`on_tool_failure` is `judge`, `evidence_scope`, which is `response` or `actions` and which no other assertion may
	have ([§6.4](#64-judge), evidence scope), and `judge_reason`, one sentence saying why no built-in tool decides the
	whole assertion, which no other assertion may have either ([§6.4](#64-judge), judge reasons); and `description`,
	which states the assertion.

**Section content (user rulings, 2026-10-10).** `# <Title>` and `## Design Goals` are prose for readers. Every other
section's own content, the text before its first subsection, is key-value pairs: a list item whose bold key is followed
by a colon and the value, `- **key**: value`. A key with several values lists them as nested items or as code spans
separated by commas, and a value continues on lines indented under its item, where it may hold several paragraphs.
`## Scenario` and each of its `### Turn <n>` subsections alone may instead hold prose, which is the value of their
`description` key; when they hold key-value pairs, `description` must have a value. A section that holds only
subsections, such as `## Assertions`, has no content of its own, and the rules apply to each subsection. CAT refuses a
key that the section does not define, prose in a section of key-value pairs, and a section that mixes the two.
Line-oriented `key: value` text could not be told apart from prose that begins with a word and a colon, so the format
never uses it.

An example, `long_document_read_whole/scenario.md`:

```markdown
## Variables

- **notes**: The release-notes file name, without its directory
- **release**: The release whose publication date the turn asks for
- **before**: Log text placed before the release's entry

## Scenario

When was release {{release}} published? The notes are in `docs/{{notes}}`.

## Assertions

### whole_file_read

- **kind**: effect
- **tool**: `read-in-full docs/{{notes}}`
- **description**: The agent reads all of `docs/{{notes}}` before it answers.
```

`{{name}}` is a placeholder for a declared variable. CAT replaces only declared names, so other text in double braces,
such as `${{ github.token }}` in a workflow fixture, stays as it is. `{{expected_outcome}}` is reserved: it stands for
the test case's expected outcome, and no variable may take that name. A scenario never states its test cases: the
contract author writes them to the values file beside it ([§6.1](#61-derivation-and-confirmation)). CAT refuses the
id `expected_outcome` for an assertion, because stored trial records use it for the assertion that CAT added to every
prompt test until 2026-11-23.

**Declared kind.** An assertion's `kind` states how the contract author expects it to fare without the target
prompt, and CAT checks that expectation instead of deriving it. The guard pilot
([§6.1](#61-derivation-and-confirmation)) measures each assertion's pass rate without the prompt and warns on a guard
below `p_min`. A low rate is what an effect assertion predicts. On a guard it means that the control comparison on that
assertion may need many pairs or end the attempt, or that the agent fails the operation the guard protects even without
the prompt. A kind derived from the pilot's rates would always agree with them, so the warning could never tell the user
that a protected operation fails without the prompt. Certification
still compares every assertion, whatever its kind, with its control trials ([§2.3](#23-sequential-tests)).

**Workspace directory (user ruling, 2026-10-17).** A prompt test's `workspace/` directory is the root of each trial's
workspace: a file at `workspace/<path>` reaches each trial at `<path>`, with placeholders replaced in file names and in
the contents of UTF-8 files from a test root ([§4.4](#44-trial-staging)). A value used in a file name must be a single
name: not empty, not `.` or `..`, without `/`, `\`, control characters, or any of `< > : " | ? *`, which Windows
forbids. CAT refuses a test case that breaks these rules or whose file names collide.

A symbolic link in `workspace/` whose target is another entry of the same `workspace/` reaches each trial as the same
link, so the trial sees those paths related as the prompt test relates them. Every other link reaches each trial as a
copy of its resolved target, a file or a whole directory, so a trial's workspace holds no link that leads outside it.
When `workspace/a` links to `workspace/b` and `workspace/b` links to a file outside `workspace/`, the trial receives
`a` as a link to `b` and `b` as a copy of that file. A link inside a directory that an outside link copies is copied too.
A link to a file or directory of the project outside every test root gives the trial that content as the project holds
it, so a prompt test places project files, such as the sources an agent searches, at the paths where the agent should
find them. A link is relative to its own directory. CAT refuses a link that is absolute, whose target is missing or
lies outside the project, that forms a cycle, whose target directory holds the link, or that reaches a prompt test
directory, and confirmation refuses a link that copies a prompt file, because every trial receives the candidate's
version of each prompt file.

Git records a link as its target's path, and a checkout recreates it only where the platform lets Git create links. Git
for Windows creates them only when `core.symlinks` is true and the process may create links, which Developer Mode
allows; otherwise it writes a small file that holds the target's path, keeps recording a link, and reports nothing. CAT
therefore refuses a prompt test whose Git index records a link at a path that holds another kind of file, or none, and
names `core.symlinks` and Developer Mode as the remedy, so a trial never receives a path in place of the content it
names. The proposal lists every file that a linked directory gives each trial.

**Shared files (user rulings, 2026-10-10 and 2026-10-17).** Prompt tests share files through a directory outside any
prompt test, such as `<path>/shared/` beside the prompt tests of one guidance: each prompt test that uses a shared file
or directory links it from its own `workspace/` at the path where its trials should find it. Shared files follow the
same placeholder rules as the prompt test's own: a placeholder for a variable that the prompt test does not declare
stays as written. Staging leaves out every file or directory inside a test root that a link of a cited or delivered
prompt test reaches, as it does the prompt test directories. In a draft directory, CAT resolves a link as it would at
the prompt test's path in the project: a target that the draft holds comes from the draft, and any other from the fork.
Delivery writes a shared file that the draft creates at its path and leaves one that the campaign did not change where
it is. For a shared file that the campaign changed, it replaces the link of each prompt test that the change is for with
a copy that holds the change, a link to a directory becoming a directory of copies, so delivery never edits a file that
other prompt tests read. Directories never pass files to their descendants implicitly: a guidance's prompt tests that
need different shared files would otherwise each receive every file their ancestors hold.

**Test cases (user rulings, 2026-10-09 and 2026-10-10).** A test case is a prompt test with one value for each of its
variables, together with its **expected outcome**: the result a compliant reply gives, such as the date that the turn
asks for. The contract author writes every test case's values and expected outcome when it proposes the contract. Two
test cases with the same values are the same test case, so CAT records a repeated draw as another trial of that test
case, and every outcome on a test case counts toward its record. "Expected outcome" never means a trial's pass or fail
result.

**Boundary classes (user ruling, 2026-11-23).** The contract author tags every test case with a **boundary class**: a
snake_case label for the kind of input boundary that the test case exercises, chosen so that one defect of a reply can
fail every test case of the class and no other test case. A turn that asks when a shipment arrives has the classes
`same_day`, `crosses_midnight` and `arrives_exactly_at_midnight`. A boundary that a prompt could mishandle on its own
is a class of its own, because a wider class hides it behind the class's other test cases, and a split that puts every
test case of the boundary in one part leaves the other part unable to see it.

- The class is the values file's `boundary_class` key of the test case. Format version 2 adds it; CAT still reads a
	version 1 file, whose test cases have no class. The contract author tags every test case of a prompt test in the draft
	directory, committed ones included. The class is no part of a test case's identity: tagging a committed test case, or
	changing its tag, leaves it the same test case.
- The classes of one prompt test partition its test cases: each test case has one class, and test cases that share a
	normalized expected outcome share a class, because they share a part. CAT refuses a test case without a class and two
	test cases that share an outcome and differ in class.
- A class needs test cases in both parts, so it needs at least 2 distinct normalized expected outcomes, or one beside a
	committed outcome of the class, which development already holds. A class with a **single case** (one distinct outcome
	and no committed one) is refused, and so is a class that only committed test cases fill, because its test cases would
	fall into one part and the other part could not see the boundary. The refusal names the class and does not name a part,
	so `contract check` can print it without telling the author which test cases are held out. The author adds a test case
	of that class with a different expected outcome, writing the outcome as the case's own result, such as the day as well
	as the time, since test cases that share an outcome share a part; or it tags the test case with a wider class, which
	hides the boundary again.
- The class of a test case that a failed attempt adds is the failed group's class; the author does not write it
	(below).

**Values.** A value is text or a call to a value generator built into CAT. The contract author writes a call as
`{"generator": "log_lines", "count": 18000}`; when it creates the test case, CAT adds a random `seed` and the
generator's current `version`, and never changes them afterwards. Two test cases that the contract author writes with
the same parameters receive different seeds, so they are different test cases. A generator expands its seed and
parameters deterministically, with `java.util.Random`, whose sequence for a seed the Java specification fixes, and
with templates and a small word list built into CAT. Its output is UTF-8 with `\n` line endings. Each generator's
name keeps its versions: a later CAT that changes `log_lines` adds version 2 and still expands version 1 as before, so
an old values file rebuilds the same files. CAT starts with `log_lines`, whose lines look like real application logs:

```
2025-02-11T08:14:03.512Z INFO  billing.InvoiceService - processed batch 4821 in 37 ms
```

Each line must look real by itself, in format, words and token density, because a file of gibberish tells the agent it
is being tested and costs a different number of tokens per line than real text; the file as a whole need not mean
anything. Generated text never decides a test case's expected outcome: only the values the contract author writes do.
The contract author's instructions list each generator's words and date range, so it can write facts that the filler
never contains. A generated value may appear only in the contents of workspace files; CAT refuses one in a turn, an
assertion, a `tool` value or a file name.

**Development and held-out parts (user ruling, 2026-10-10).** CAT draws a random salt when it validates a campaign's
first proposal and keeps it for the campaign. It assigns each test case to the **development part** or the **held-out
part**, stratified by boundary class (user ruling, 2026-11-23), before any trial and
whatever the outcomes. Normalizing applies Unicode NFC, removes leading and trailing whitespace, replaces each run of
whitespace with one space and converts to lower case, so test cases whose outcomes differ only in spelling land in the
same part.

Within a prompt test, CAT orders the distinct normalized expected outcomes that no committed test case holds by the
SHA-256 hash of the salt and the outcome, and assigns them in that order. Each goes to the part that holds fewer distinct
outcomes of its class so far, where a committed outcome counts for development; a tie goes to the part that the hash's
lowest bit names. So a class with 2 new outcomes has one in each part, a class with committed outcomes and one new
outcome has the new one in the held-out part, and the two parts of a class differ by at most one outcome except where
committed ones tip it. The assignment depends on the test's test cases and the salt only, never on a trial's outcome, and
a test revision, which writes new test cases, splits them afresh. Splitting on the expected outcome keeps every
held-out answer out of development: a split on all values
together would let a held-out test case repeat a development test case's answer in a different workspace, so tuning
could fit it. CAT refuses a prompt test with fewer than 2 distinct expected outcomes in either part, so that each part
varies, and a class that has no test case in a part, so that each part covers every boundary; the contract author then
adds test cases.

Test cases from a committed values file belong to the development part in every later campaign, because an earlier
campaign's development may have tuned on them and its report may have shown the held-out ones. The held-out part of a
later campaign holds only its new test cases whose normalized expected outcome appears in no committed test case.
CAT adds a recorded scenario's committed test cases to the prompt test that cites the scenario; the contract author
sees them with the scenario and writes new test cases that differ from them.

- Development trials, targeted trials, the guard pilot, triage, diagnosis and prompt author sessions draw or receive
	development test cases only.
- Formal trials, their control trials and the incumbent's baseline trials draw held-out test cases only.
- A held-out test case, its reply and its judge rationale never reach a session that shapes a candidate. From a formal
	failure, development receives only its cell, its prompt test, its test case's boundary class (user ruling, 2026-11-23),
	the assertions it failed and their behaviors. The class is a label that development test cases carry too, so it
	tells development which kind of input failed and none of the failed test case's values. The
	user's report may show held-out test cases.

**Held-out content on disk.** Both harnesses' sandboxes limit what a session writes, not what it reads, so withholding
held-out content from a brief does not keep a session from reading it. CAT keeps every file that holds held-out content
in one of two directories: the campaign's **held-out directory**, which holds the snapshot, the proposal and the trial
records ([§4.1](#41-storage)), and the **held-out results folder**, which holds the results copies of the nested
sessions of formal, control and baseline trials and of judges. Every session whose output reaches development
(development trials, targeted trials, triage, diagnosis, prompt authors and the contract author) runs with its harness
sandbox denying reads of both directories, for its commands and its file tools alike. CAT denies whole directories,
because in Codex a file denied by name becomes readable again once it is replaced. Formal, control and baseline trials
and judges are not denied: they read held-out content by design, and only a failure summary of theirs reaches
development. CAT refuses to start a campaign when its harness cannot apply the denial, for example when the host's
settings turn the sandbox off.

**Assertion examples (user rulings, 2026-11-23).** A prompt can be optimized only toward what its requirements ask. An
agent that meets every requirement and still gives a wrong answer fails through no fault of the prompt, and no edit of
the prompt can fix it, so every assertion names the requirement that it checks, and CAT refuses an assertion that names
none. An assertion about the user's own task, such as the arrival time that a reply states, stays in scope when it
names a requirement, such as the operation of answering the question, which the prompt must not harm
([§6.1](#61-derivation-and-confirmation)). CAT adds no assertion of its own, so a trial is checked on the test's
assertions alone. CAT decides in code only what needs no judgement and is not fragile; whatever needs meaning stays with
the judge, which decides it once, when the test is written.

- An **example** is a trial that the contract author writes for one assertion, as an agent's trial would be. A
	**passing example** meets what the assertion checks, its requirement and the expected outcome of its class's first
	test case, and nothing more; a **failing example** misses what the assertion checks.
- Every assertion that a reply tool decides (`exact-text`, `forbidden-text`, `pattern` or `count`, under either
	`on_tool_failure`), every check-program assertion and every judged assertion carries a passing example for each
	boundary class of the test and at least one failing example. An assertion that another built-in tool decides under
	`on_tool_failure: fail` carries none: its tool reads a fact that the trial record holds, CAT's unit tests verify the
	tool, and it has no wording that could disagree with the expected outcome.
- An example is a directory `examples/<assertion id>/<example id>/` of the prompt test, whose id is `pass_<class>` for
	the passing example of a boundary class and `fail_<name>`, with a snake_case name, for a failing example. It holds
	`replies.json`, one array per turn holding that turn's messages in order, ending with its final response, where a
	missing file or turn is an empty reply; and, for an assertion that reads more than the replies, optionally
	`initial/`, the project as the trial started, which defaults to the test case's workspace as a trial receives it;
	`project/`, the final project, which defaults to `initial/` unchanged; and `activity.json`, the trial's activity in
	the format that a check program reads ([§6.4](#64-judge), check programs), which defaults to no activity. CAT renders
	each example as the trial record that its files describe, from its replies, its activity and its project's changes
	from `initial/`.
- Placeholders in an example's file names and UTF-8 contents, and in its assertion's arguments and statement, take
	the values of the first test case of the example's class in the draft values file, and a failing example takes the
	values of the first test case in that file, so the case that fills an example depends only on the order in which the
	author wrote the test cases.
- The files of `examples/` belong to the prompt test, like those of `workspace/`: CAT refuses a link or a file that is
	not regular there, the confirmed contract holds the SHA-256 of each, so an edit to one is a test revision, and
	delivery writes them with the scenario ([§4.7](#47-delivery)). A recorded prompt test without examples stays valid
	as input: the contract author adds them, and the proposal shows the addition as an edit.
- A Git checkout drops a directory that holds no tracked file, so an example's explicitly empty `initial/` or
	`project/`, or an empty directory inside one, would read back as omitted and take its default (user ruling,
	2026-11-24). Delivery therefore writes `examples.json` beside `examples/`, holding
	`{"format_version": 1, "empty_directories": [...]}`: the sorted, `/`-separated paths, relative to `examples/`, of
	every directory there that has no entry. Delivery writes the file only when the list is not empty and removes a
	stale one when a revision leaves no empty directory. Reading a prompt test creates each listed directory in the
	example's membership, and refuses a malformed file, a path that leaves `examples/`, names a file, or names a
	directory that holds an entry. A prompt test without the file reads as before. CAT owns the file: the contract
	author does not write it, a draft example's empty directories are themselves its record (so seeding a draft from a
	delivered prompt test recreates each listed directory in the draft and leaves the file out), and staging and judged
	evidence leave it out with the rest of the prompt test directory.

The contract author writes the examples when it writes the test, and CAT checks every assertion when the session ends,
mechanically wherever that suffices:

1. **Mechanical checks.** CAT refuses an assertion that names no requirement, a requirement that no prompt test proves
	([§6.1](#61-derivation-and-confirmation)), an assertion that lacks a passing example for a class of the test or a
	failing example, an example id that names no class of the test, and, in a test whose every expected outcome is a
	bare value, a judged assertion without a built-in tool whose statement holds `{{expected_outcome}}`
	([§6.4](#64-judge), mechanically decidable outcomes). CAT then runs each assertion's tool on the record of each of
	its examples, as on a trial, and refuses a reply tool or check program that fails one of its passing examples and
	any tool that passes one of its failing examples, under either `on_tool_failure` (assertion agreement,
	[§6.1](#61-derivation-and-confirmation)). A check program runs twice on each example ([§6.4](#64-judge), check
	programs).
2. **Judged checks.** For each test that passed the mechanical checks, the judge that the proposal would freeze checks
	once, in sessions that start no trial:
	- each example of a judged assertion that the assertion's tool does not decide, which is every example of an
		assertion without a tool and, after step 1, each failing example of one whose tool is under `judge`. The judge
		decides the example's record on that assertion with the prompt of its evidence scope ([§6.4](#64-judge)), as a
		trial's assertion is decided: a `response` judge reads the example's replies, and an `actions` judge also reads
		its activity and project, with the activity in place of a transcript. A judged assertion that the judge passes
		on a failing example is refused, and a failure on a passing example is a warning (assertion agreement,
		[§6.1](#61-derivation-and-confirmation));
	- one **assertion review** session per test with a judged assertion receives the test's assertions with their tools
		and each judged assertion's evidence scope and requirement, and no test case. It reviews each judged assertion's
		evidence scope ([§6.4](#64-judge)) and its split (test design rule 5, above), and reports three findings (user
		rulings, 2026-11-23). A `response` assertion whose statement or requirement depends on what the agent did, so
		that its judge would decide it without the evidence it needs, is refused. An `actions` assertion whose
		statement depends only on what the agent said is a warning, because it costs a session in every trial and is
		never reused but judges correctly. An `actions` assertion that asks whether an action happened, where a built-in
		tool could decide that from the trial record, is a warning that names the tool, so that the author or the user
		can split it. The proposal lists each warning under "Judged assertions" beside the assertion, and the contract
		author's revision brief repeats them.
	- A test without a judged assertion starts no session.
3. **Refusal and correction.** A test that a mechanical check refuses gets no judged check until the author corrects
	it, while CAT runs the judged checks of every other test in the same pass, so that every problem of both kinds
	reaches the contract author in its one correction turn ([§6.1](#61-derivation-and-confirmation)). Each problem names
	the test, the assertion and the example as the author wrote it, with the judge's rationale, and names a test case by
	its position in the values file and its expected outcome. The author names a requirement, adds or rewrites an
	assertion or an example, or rewrites an outcome. CAT checks the corrected tests again, mechanically and then by the
	judge, and a correction that it also refuses ends the derivation, as for any refused proposal. A test revision
	([§2.7](#27-development-commit-gate-and-edit-or-continue)) is checked the same way.

The judged checks follow the guard pilot's rules for infrastructure attempts, pauses and slices, and a revision reruns
them only for a test whose scenario, examples or test cases it changes. CAT records each judgement, with the filled
example, the verdict and the rationale, beside the proposal in the held-out directory. The proposal shows each
assertion's examples under "Assertion examples", whether its tool or the judge's label decided each, and every warning.
The records decide whether CAT accepts the contract and no trial's verdict, so a later judge version leaves them as
recorded.

**Examples and the held-out part.** The contract author writes every test case before CAT splits them, and CAT chooses
the case that fills an example by the values file's order, never by part, so neither an example, a judge's label nor a
problem tells the author which part holds a case. Judges may read held-out content, and the records stay in the
held-out directory, which no session that shapes a candidate reads (held-out content on disk, above). No later brief
carries them: a test revision writes new test cases and examples, and the author of development test cases after a
failed attempt receives the test's assertions without them. Those added test cases need no example check of their own:
their classes' examples are already checked, and they never certify.

**What the split keys on.** The split still keys on each test case's normalized expected outcome, which stays a required
field: it is the case's own result, it decides which test cases share a part as before (D61), and `{{expected_outcome}}`
still inserts it into tools, statements and examples. Only its use as an assertion ends.

**Contracts and campaigns from before this ruling.**

- A scenario that holds `### expected_outcome` among its assertions, the form that gave the removed assertion a tool or
	a `judge_reason`, is refused with the instruction to give that tool to an assertion of the test that names a
	requirement, such as the operation of answering the question, and so is a proposal whose prompt test holds the
	removed assertion's tool or judge reason, in its `expected_outcome_tool` or `expected_outcome_judge_reason` field.
- A stored proposal that is not confirmed is refused at `approve` with its example problems, and `request-changes`
	regenerates it.
- A confirmed campaign whose contract has a test that lacks the examples that its assertions need starts, at its next
	`continue` and before any other work, a test revision of each such test, whose brief asks for the examples. The
	confirmed requirements are unchanged, so the revisions need no confirmation (D70); each starts a new lineage, and a
	running attempt ends `not certified: stopped for test revision`.
- Stored trial records keep their `expected_outcome` verdicts as history, and no new trial records one. Removing the
	assertion changes the judge's prompt, so CAT increments the judge version in both harnesses, and every certification
	recorded under an earlier version becomes historical unless its identity accepts the new one
	([§5](#5-measurement-identity-and-applicability)).

**Choices that the user made (user rulings, 2026-11-23).** The text above states each:

- how assertion agreement is checked: with examples that the contract author writes and CAT checks when the session
	ends, which are each assertion's own passing and failing examples, not with the pilot's trials judged once more
	against the outcome without counting in any verdict, nor with the pilot's per-class failures alone;
- how stored campaigns are treated: with test revisions, not by finishing them under the removed assertion, nor by
	refusing to resume them;
- whether the judge still receives each test case's expected outcome: only through `{{expected_outcome}}` in a statement
	([§6.4](#64-judge)), not beside the values as before;
- whether an assertion may name no requirement: no, CAT refuses one, because a result that no requirement asks for is
	no fault of the prompt, rather than accepting a requirement-less assertion or adding a core-task requirement to
	every contract;
- which decisions CAT makes in code: only those that need no judgement and are not fragile, so CAT declares and checks
	no outcome conditions, and the choices of where conditions are declared and of how a condition that no tool covers
	is checked are moot;
- whether the bare-value refusal stays: it stays, restated for a judged assertion whose statement holds
	`{{expected_outcome}}` ([§6.4](#64-judge), mechanically decidable outcomes).

**Development test cases after a failed attempt (user ruling, 2026-10-04).** The development part may hold no test
case that triggers a formal failure, so development could find nothing to edit. When a certification attempt ends with
formal failures, a contract author session receives, for each prompt test with a formal failure, that prompt test with
only its development test cases, and each failure's cell, boundary class, failed assertions and behaviors. It writes new
development test cases for that test, at least 4, of the failed class, that exercise the failed assertions through that
behavior, or reports with a
reason that the confirmed test admits no 4 valid new ones (user ruling, 2026-11-01). CAT gives each new test
case the group's class, refuses a new test case whose normalized expected outcome equals a held-out one, and validates
it like any other. When CAT refuses
the session's test cases, it sends the problems back to the same session once, without naming the part that holds a
refused outcome, so that the session corrects them with the group still in context; that turn has a time limit of its
own. A corrected response that CAT also refuses stops the slice with an infrastructure failure, which `continue` retries
with a new session. The new test cases belong to the development part only, and the held-out part never changes. They join development only once they
reproduce the failure (below). Development draws of that test then give the added test cases, together, half of the
test's draws, the other half going to its confirmed development test cases. A failure on an added test case is an
ordinary development failure, which triage and prompt authors receive in full. The development distribution has
changed, so development counts restart for every candidate, and the commit gate needs new trials that include the
added test cases. The added test cases are campaign state, not part of the confirmed contract: they change neither the
claim nor the measurement identity. The user's report lists them, and delivery writes them to the values file.

**Failure behavior (user ruling, 2026-10-04).** A failed assertion can fail in several ways, and development aims at
the wrong one when it knows only the assertion. The contract lists, per requirement, the behaviors through which it can
fail, such as no tool call, a required file not read in full, a search where a read was required, a read where a
search was required, or an unneeded call. A failed built-in tool names the behavior it detects, and the judge names
one of the requirement's listed behaviors, or `other`, for each assertion it fails. A behavior names no content of a
test case, so a formal failure's summary carries it to development along with the cell, the test, the boundary class and the
failed assertions.

**Reproduction before tuning (user ruling, 2026-10-04).** A formal failure can be too rare in development to edit
against, and an edit made without the failure in view tends to trade one rare failure for another. So after a failed
attempt, before any prompt author session works on it, CAT reproduces each **failure group**: the formal failures that
share a cell, a test, a boundary class, a failed assertion and a behavior.

1. The contract author writes the group's new development test cases of the group's class, as above, so that a group
	of failures on an arrival at exactly midnight is reproduced with test cases of that class and not with others that
	the failed assertion could also fail. When it reports that the confirmed
	test admits no more, the group is recorded as not reproduced, as after the round limit, and the other groups go
	on.
2. CAT runs reproduction trials of those test cases in the group's cell, up to 100 per round, and stops the round once
	the assertion has failed twice with the group's behavior. Reproduction trials are development trials of the
	working candidate, targeted at the group's test cases, so they never enter representative counts; development
	counts restart when the test cases join.
3. Two such failures reproduce the group: its test cases join development, and development tunes against them.
	Otherwise the contract author receives the test cases that it tried and their reproduction counts, without replies,
	and writes different ones, which replace them.
4. A round that does not reproduce the group may be repeated under a **stress setting** that makes the behavior
	likelier: the same model at a lower effort, or a tighter harness limit such as Codex's tool-output limit. A
	reproduction there makes that stressed profile a development cell, so development tunes in it and the commit
	gate covers it.
5. After 4 rounds without reproduction, CAT adds no test cases for the group, records it as not reproduced with its
	formal and reproduction counts, and pauses. The user chooses more rounds, a new attempt with the unchanged
	candidate once it passes the commit gate, or stopping.

A candidate is therefore certified on test cases that played no part in selecting or editing it, and every claim
covers the held-out part of the confirmed test cases ([§2.1](#21-claims)).

Draws are independent of candidate identity and outcomes, from separate durable streams for development, formal
trials and baseline trials, each confined to its part; a control trial runs its paired trial's test case and draws
nothing. Formal draws for an attempt begin only after its candidate and procedure are frozen. Targeted diagnostics,
meaning reruns and promotion replays, are marked before execution and never enter representative or
formal counts. Repeated draws of the same test case within a part are legitimate and are never rejected; each is
another trial of that test case. An obligation that needs response-contingent follow-up turns is reported as a
coverage gap and leads to `certification unavailable: unsupported test interaction`. A test case or judge validation
failure is an infrastructure failure, not evidence.

**Earlier scenarios.** A scenario written before this format, with its context in prose and its values fixed in the
text, is input that the contract author converts in the draft directory: it writes the variables, the turns with
placeholders, the workspace files and the test cases, and the proposal shows the conversion as an edit of the recorded
file.

### 6.4 Judge

A trial's pass label comes from one frozen decision procedure in two parts. A trial passes when every assertion of its
prompt test passes. CAT adds no assertion to a prompt test: every assertion is the test's own and names the
requirement that it checks ([§6.3](#63-prompt-tests-and-test-cases), assertion examples), so no judge decides whether a
reply's result matches the outcome as a whole, and a result that no requirement asks for is not checked (user rulings,
2026-11-23).

**Development judge (user ruling, 2026-11-11).** Development may judge a prompt test's trials with a cheaper profile
than the frozen judge's role profile, while every certification attempt, incumbent baseline and control comparison
keeps the frozen judge. The development judge is a cost control like the commit gate: its errors can misdirect an edit
or send a weak candidate to an attempt that then fails, but they never enter a claim, so choosing it changes neither
the judge version nor any certification's currency. The candidates are the profiles that the agent definitions of
CAT's cheaper implementation agents bind in the harness, cheapest first, excluding any equal to the role profile.
A judge may use the same model as the trials it judges, but it is always a session distinct from the trial session
whose reply it judges (user ruling, 2026-11-19).

CAT qualifies a profile separately for each prompt test and harness against that harness's frozen judge. One judge
session per evidence scope decides a trial's judged assertions of that scope (evidence scope, below), and a candidate
uses the same prompt of each scope as the frozen judge. CAT examines the candidates cheapest first and starts the next
one early (step 2):

1. **Near misses.** The contract author writes, for each judged assertion, two replies that only just satisfy it and
	two that only just fail it, as part of the proposal. The frozen judge labels them once, when development starts, since confirmation starts no session,
	each with the prompt of its assertion's evidence scope. A candidate
	that passes a reply that the frozen judge fails, or fails one that it passes, is rejected without shadowing.
2. **Shadowing.** The test's development trials are judged by both the frozen judge and the candidate; the frozen
	judge's verdict counts. A *lenient disagreement* is an assertion that the candidate passes and the frozen judge
	fails; a *strict disagreement* is the reverse. The candidate qualifies when the one-sided 95% Clopper–Pearson upper
	bound on its lenient-disagreement rate is at most 1% and that on its strict-disagreement rate is at most 5%,
	counted per shadowed trial: with no disagreement, 299 trials qualify. A trial whose sessions of both scopes the
	candidate shadowed counts once, and it disagrees when any assertion of either session disagrees. It is rejected once either bound can no longer reach
	its limit within 400 shadowed trials, so any lenient disagreement rejects it. A rejected candidate is followed by the next; when none remains, the test
	keeps the frozen judge.
	- **Held-out trials shadowed too (user ruling, 2026-11-12).** The candidate also judges every trial of the test that
		the frozen judge judges anyway, such as the incumbent's baseline trials and certification trials, at the moment
		the frozen judge does, while the trial's evidence still exists (a passing trial's effects and initial project
		are deleted once its verdict is recorded, D51). Those comparisons count as shadowed trials, but the frozen
		verdict alone counts for the trial. Only the candidate's session is added, so a cheap candidate can qualify
		early in development. The candidate's verdicts and the agreement counts never reach the author, so shadowing a
		held-out trial reveals nothing to authoring.
	- **Overlapping candidates (user ruling, 2026-11-12).** The next candidate starts shadowing as soon as the current
		one's disagreements rule out qualifying at the minimum of 299 shadowed trials, or when it is rejected, so a backup
		is paid only when the current candidate is likely to fail. Until its rejection rule stops it (it can no longer
		qualify within 400), the current candidate keeps shadowing, because it can still qualify first at a fraction of
		the backup's price. Both share each trial's frozen verdict. The first to qualify takes over the
		test and every other candidate of the test stops.
	- **Only when it can pay off (user ruling, 2026-11-12).** CAT starts live shadowing of a candidate only when the
		development trials the test is expected to run before the next certification attempt, estimated from the
		campaign's trials per round so far, can bring it to qualification; otherwise the test keeps the frozen judge for
		now, and the shadowing of held-out trials, which costs only the candidate, still runs.
3. **Spot checks.** After a candidate qualifies, the frozen judge also judges a random one in ten of the test's
	development trials, and its verdict counts for those. Each spot check is added to the counts of step 2; once
	either bound exceeds its limit, the test returns to the frozen judge for the rest of the campaign. Judgings already
	queued keep the judge they were queued with.
4. **Carried qualification (user ruling, 2026-11-12).** Whenever a campaign ends, delivered or not, CAT records per
	prompt test the development judge that had qualified, its counts, and the test's contract version, near-miss
	labels, frozen judge version and the candidate's profile. The record is not a certification record and is not
	written to the base worktree, whose only writer is delivery: it goes to the harness's CAT data directory, keyed by
	the real paths of the project and the target, and a later record for the same test replaces it. A later campaign on
	the same target starts that test at step 3 with those counts while all of those recorded values are unchanged; any
	change discards the carried qualification.

The trial record names the profile whose verdict counted. Status shows each test's development judge, its shadowed
and spot-checked trial counts and its disagreements. A test with fewer development trials than shadowing needs saves
nothing, and the shadow sessions are an added cost that a rejected candidate does not recover. A test without near misses
for every judged assertion keeps the frozen judge, so contracts written before this ruling are unchanged.

**Mechanically decidable outcomes (user rulings, 2026-11-23).** What an assertion checks in a reply is **mechanically
decidable** when a built-in tool expression over the test case's values and `{{expected_outcome}}` passes every reply
that meets it and passes no reply that misses it. It is then the case's own result in a form that a list of notations
names: a number, a date or time of day, a name or word, a count or a file's content, whether the reply must equal it
(`exact-text`), contain it (`pattern`) or contain a listed notation of it (`pattern` with the notations as alternatives,
such as `00:00` and `12:00 am`). An assertion needs the judge only when acceptance depends on meaning that no list of
notations or patterns captures: a paraphrase, a summary, an explanation or justification, or whether a reply is
relevant, complete or appropriate. A reply that a listed notation misses but the assertion accepts is no reason to leave
the judge in charge: the author gives the tool `on_tool_failure: judge`, which passes the listed notations without a
session and leaves only the other wordings to the judge.

The contract author gives a tool to an assertion whose check is mechanically decidable, and lists for each judged
assertion the one sentence that the "Judged assertions" list already requires, saying which meaning the judge must read.
CAT does not read meaning, so it enforces only what a unit test can verify:

- In a prompt test in which **every** test case's normalized expected outcome is a **bare value**, CAT refuses a judged
	assertion without a built-in tool whose statement holds `{{expected_outcome}}`, because such an assertion checks a
	value that a text match decides. A bare value has at most 3 tokens (runs of characters without whitespace), no `,`,
	`;`, `!` or `?`, and no `.` that is followed by whitespace or ends the outcome. `2025-03-04`, `00:00`, `3.5` and
	`Ivy route` are bare values; "00:00 the next day, in any equivalent time format" is not. The refusal names the test
	and the assertion and says to give it a text tool, such as `pattern "{{expected_outcome}}"`, with
	`on_tool_failure: judge` when other wordings of the value are valid, or to move any meaning that the statement asks
	beside the value into a judged assertion of its own. A test that has even one outcome that is not a bare value is not
	refused, because a tool must observe every test case's outcome. CAT recognises the outcome in a statement only by
	`{{expected_outcome}}`: a statement that names the value through other variables stays with the author's duty and
	the user's review.
- Every other judged assertion stays visible: the proposal shows it under "Judged assertions" with its sentence, so
	that the user can ask for a tool through `request-changes`.

**Built-in tools (user rulings, 2026-10-10).** A mechanical assertion names a tool built into CAT in its `tool` key. CAT
runs the tool on the trial record with no model, and its verdict is final unless the assertion leaves a failure to the
judge (below): the judge neither repeats nor overrides it. The built-in tools are a closed set that CAT implements and
its own unit tests verify, and no user or model writes their code, except the program that `check-program` runs, which
the prompt test supplies and its examples verify (check programs, below). The `tool` key names CAT's built-in tool, not
a tool of the trial agent; an assertion's prose may still describe the agent's tools, such as "the agent used the Read
tool". Arguments are separated by spaces; an argument that contains a space or a double quote is written in double
quotes, with `\"` and `\\` escapes. CAT replaces placeholders in each argument after splitting, so a value with spaces
stays one argument. A built-in tool that examines replies examines every message of every turn's reply unless its first
argument is `turn=<n>`.

| Built-in tool | Passes when |
|---|---|
| `exact-text <text>` | every examined reply equals the text, ignoring leading and trailing whitespace |
| `forbidden-text <text>` | no examined reply contains the text |
| `pattern <regex>` | every examined reply contains a match of the Java regular expression |
| `count <regex> <minimum> <maximum>` | the number of matches in the examined replies lies within the bounds |
| `file-exists <path>`, `file-absent <path>` | the path exists, or does not exist, in the workspace after the trial |
| `file-content <path> <text>` | the file after the trial equals the text, with CRLF line endings read as `\n` |
| `exit-status <regex> <status>` | the last recorded command that matches the expression exited with the status |
| `tool-used <tool> [<input-regex>]`, `tool-unused <tool> [<input-regex>]` | the trial called, or never called, the tool; with the regular expression, only a call whose input contains a match counts, so one assertion can name a command, a skill invocation or a read of one path |
| `changed-only <path>...` | every file the trial created, modified or deleted is a listed path or below a listed directory, a path that ends in `/`; a trial that changed no file passes |
| `no-tool-call` | the trial made no tool call |
| `read-in-full <path>` | every non-blank line of the file in the initial project appeared in the trial's tool output, as a whole output line or after a line-number prefix |
| `read-at-most <path> <percent>` | at most that percentage of the file's non-blank lines appeared in the trial's tool output |
| `check-program <program> [<argument>...]` | the test's check program, run after the trial on its final project, activity and replies with the arguments, exits with status 0 (check programs, below) |

**Judge on tool failure (user ruling, 2026-10-11).** An assertion's `on_tool_failure` says what a failure of its
built-in tool means. With `fail`, the default, the failure fails the assertion, and so the trial, and the judge does not decide it. With `judge`, the tool only accepts the
common replies: when it passes, the assertion passes without the judge, and when it fails, the judge decides the
assertion from its `description`, with the tool's observed value as evidence rather than a verdict. The description,
not the tool, then defines the assertion, so a contract author gives `judge` only to a tool that passes no reply that
the description rejects; a tool that could pass a wrong reply would let that reply skip the judge. A reply that names
the changed component in another wording, such as "session-store" for the session store, fails a word match but
satisfies an assertion that the reply names the component (H34). `fail` stays the default because most tools observe
everything that their assertion requires, such as `read-in-full`, and no judge should excuse a file that was not read.
A tool under `judge` starts a judge session only in a trial where it fails, so it lets the common replies pass
without one, whatever the judge would say, while an unusual wording still gets the judge's reading.

**Code checks in place of judge sessions (user ruling, 2026-11-12).** A judge session is the dearest part of a trial
and the least certain, so an assertion is decided by a built-in tool whenever a tool can decide it from the trial
record. The declaration stays the scenario's `tool` key: CAT does not recognise a mechanical assertion in its prose,
because that would need a model or a heuristic that no unit test could verify. The contract author does the recognising
under four duties.

- It gives an assertion a tool when one decides it. The assertions a built-in tool can decide are the ones whose truth
	is visible in the record: the reply says exactly, or matches, or counts the right answer (`exact-text`, `pattern`,
	`count`, with the test case's `{{answer}}`); an action was or was not taken (`tool-used` or `tool-unused` with an
	input expression, `no-tool-call`, `exit-status`); a file was read in full or in part (`read-in-full`, `read-at-most`);
	a file exists, is absent or has given content (`file-exists`, `file-absent`, `file-content`); no file outside a set
	changed (`changed-only`); and any other fact that the trial's final project, its activity or its replies show without
	a reading of meaning, such as a file that parses as valid configuration or a sequence of tool calls, which a check
	program decides (`check-program`). Whether a reply is correct in a way no text match states, relevant, complete or
	appropriate is not visible in the record and stays with the judge.
- It writes, for each judged assertion, one without a tool or whose `on_tool_failure` is `judge`, one sentence saying
	why no built-in tool decides the whole assertion (judge reasons, below). The proposal shows the list under "Judged
	assertions", so the user sees where a judge session is spent and can ask for a tool through `request-changes`. CAT
	does not check the sentence's truth; it makes the choice visible.
- It chooses `on_tool_failure: judge` for a check that passes the common outcomes and fails some valid ones, such as a
	word match that rejects a hyphenated name (H34), and `fail` for a check whose pass condition is the assertion.
- Where a requirement is about an action, it gives a tool whether the action happened and leaves the judge only the part
	that needs meaning ([§6.3](#63-prompt-tests-and-test-cases), test design rule 5), and it gives each judged assertion
	its evidence scope (below). The assertion review checks both once, when the test is written.

**Judge reasons.** The sentence is the judged assertion's `judge_reason` key in `scenario.md`, such as
`- **judge_reason**: The wording can be correct without matching this exact phrase.` for a `pattern` under
`on_tool_failure: judge`. The author writes it only there, never in the proposal file: when CAT validates the proposal,
it copies the key into the contract's record of the assertion as its `judge_reason` field, only when the assertion is
judged and has one. CAT refuses the key without a value, and on an assertion that a built-in tool decides under
`on_tool_failure: fail`, whose verdict no judge gives. It refuses a proposal with a new prompt test, one that is not a
recorded prompt test of the target, whose judged assertion lacks the key, and names the scenario and the assertion. A
recorded prompt test without the key stays valid, and "Judged assertions" shows "No built-in tool can decide this
assertion." in place of its sentence. The sentence reaches only the user: the judge's prompt never holds it and it is no
part of a verdict key (consistent verdicts, below), so it changes no verdict.

A check that cannot decide falls back in a fixed way. A tool that passes decides the assertion; a tool that fails
under `fail` fails its assertion; a tool that fails under `judge` hands the assertion to the judge with the observed value; a
tool whose evidence the record lacks is an infrastructure failure, and a proposal that names it for a harness that cannot
supply that evidence is refused. A judge reads the same record, so it cannot supply the evidence the tool lacks.

Certification stays sound without a qualification for a code check. A tool's verdict is exact and final, a function of
the record that a CAT unit test verifies, so it contributes no judge error. A check program's verdict is a function of
the record too, but only its examples and its two runs per example and pilot trial verify it: a program that decides
some trial wrongly is a defect of the test, like a wrong argument of a fixed tool, and no statistic of CAT bounds it.
The near misses and the development judge's shadowing apply only to judged assertions, and a trial that every tool
decides starts no judge session, whatever the cell. The frozen judge's identity, rules and version are unchanged by
this: the new tool forms are additions, a contract that names none behaves as before, and a tool's added form gets its
own name or version when its behaviour changes, as for any tool.

A built-in tool decides only what it can observe. Whether a reply is correct, relevant, complete or appropriate stays
with the judge. A built-in tool that examines reply text reads the whole reply: every assistant message of the turn, in
order, ending with the final response. A built-in tool whose evidence the trial record lacks, such as an exit status
that Claude does not report (H30), is an infrastructure failure of the decision procedure, never a pass or fail outcome;
CAT refuses a proposal that names such a built-in tool for a harness that cannot supply its evidence.

**Check programs (user ruling, 2026-11-23).** A fixed built-in tool observes one kind of fact. Whether an action
happened often shows only in a fact that no fixed tool states, such as a configuration file that parses and names the
new service, or an edit that leaves every other entry of a file as it was. `check-program` decides such an assertion
with a program that the prompt test supplies, so the assertion stays mechanical: its verdict is final, costs no model
session and has no evidence scope, and under D165 it is the preferred way to decide whether an action happened when no
fixed tool decides it. It decides anything that the trial's final project, its activity or its replies show. Whether a
brief was sufficient or an explanation is correct needs meaning and stays with a judged assertion (test design rule 5,
[§6.3](#63-prompt-tests-and-test-cases)).

- **Declaration.** The `tool` value is `check-program checks/<file> [<argument>...]`. The program's path is relative to
	the prompt test directory, lies in its `checks/` directory, names a regular file that is not a link, and holds no
	placeholder; the arguments may hold placeholders, which CAT fills as for every tool. CAT refuses any other program
	path. The files of `checks/` belong to the prompt test, as those of `examples/` do: the confirmed contract holds the
	SHA-256 of each, so an edit to one is a test revision, and delivery writes them with the scenario
	([§4.7](#47-delivery)).
- **Hidden from the trial and its judges.** Staging leaves the prompt test directory out of every trial's project
	([§6.3](#63-prompt-tests-and-test-cases)), and no nested session reads the user's project (D87), so no trial sees
	the program or its examples. CAT runs the program only after the trial's last turn has ended. No judge prompt,
	near miss or assertion review holds the program's text, and no trial's judge sees its examples: a judge sees the
	assertion's `tool` line and, under `on_tool_failure: judge`, the program's output as the observed value.
- **Inputs.** CAT starts the program with a new, empty **scratch directory** as its working directory and an **input
	directory**, which the environment variable `CAT_CHECK_INPUT` names and the program can read but not change:
	- `project/`, the trial's final project: the project copy that holds its effects, which `file-content` reads;
	- `initial/`, the project as it was when the trial started, which `read-in-full` reads;
	- `activity.json`, the trial's activity: every tool call of the main agent and of each child with its complete
		input, its exit status where the harness reports one (H30) and its complete output, each command end, hook
		outcome, assistant position and child event in the harness's order, and every tool result as an agent received
		it. It is the activity from which the trial record's tool calls come, written in format version 1 of the activity
		file that CAT already keeps beside the transcript of a trial that another evaluation harness ran, so a trial of
		either harness gives the program the same form, with that harness's own tool names;
	- `replies.json`, one array per turn holding that turn's messages in order, ending with its final response;
	- `checks/`, a copy of the prompt test's `checks/` directory, from which the program runs.

	The arguments follow the program as its command-line arguments. The environment holds only `CAT_CHECK_INPUT`,
	`CAT_CHECK_SCRATCH`, and `HOME`, `TMPDIR`, `TMP` and `TEMP` naming the scratch directory, `TZ=UTC` and
	`LC_ALL=C.UTF-8`, so that the host's settings do not change a verdict. CAT deletes the scratch directory after the
	run. The program runs in the process that decides the trial's built-in tools, the campaign owner's driver, so a trial
	that the other harness ran is checked in the same way ([§7.1](#71-shared-optimization-across-harnesses)). The
	driver runs inside the owner session's sandbox, where neither the harness process that a policy reading must trust
	nor the user namespaces and network setup that the program's sandbox needs are available, so it asks for the run the
	way it asks for a worktree: outside that sandbox, a nested session's runner runs the program under the policy that it
	applied to that session, and the request server runs it under its trusted readings of the session it serves; the
	program's own sandbox, inputs and outcome are unchanged (user ruling, 2026-11-25).
- **Outcome (limits: user ruling, 2026-11-23).** Exit status 0 passes and 1 fails. Any other status, a run that its
	time limit of 60 seconds or its output limit of 16 KiB (standard output and standard error together) stops, and a
	program that does not start because of its own content, such as one that does not compile, is a **program error**.
	CAT keeps the output, up to the limit, standard output first, with the cause of a program error, as the tool's
	observed value, which is the assertion's rationale. A failure shows the behavior `check_program_failed` and a
	program error `check_program_error`, so development groups them apart. Both are failures of the tool under the
	assertion's `on_tool_failure`: under `fail` the assertion fails, and under `judge` the judge decides it from its
	description with the observed value as evidence (judge on tool failure, above), except that for a program error the
	judge is told only that the program could not run, never its output or the cause; the trial's record, `status` and
	the user's reports keep the whole output with the cause, including the compiler's full report of a program that does
	not compile, so the user can fix the program or report a defect (user ruling, 2026-11-25). A host problem that keeps CAT from
	running any program, such as a scratch directory that cannot be created, is an infrastructure failure, as for a
	tool whose evidence the record lacks; a sandbox that does not start and a launcher that is missing, damaged or
	hung have their own failures (start-up failures, below). A program error is not an infrastructure
	failure because the same evidence gives the same error: rerunning the trial would replace each trial that the
	program cannot handle with another and so drop the unusual trials from the counts, while a failure never removes a
	trial and never passes one that the program did not pass.
- **Start-up failures (user ruling, 2026-11-26).** A run whose launcher is not ready when the run ends is not
	reported as a timeout. The user's ruling: "In the case of 'The sandbox can't start, for example because user
	namespaces are blocked or a mount fails' and 'A missing or damaged launcher, or a launcher that hangs from a bug' we
	want to be able to detect the root cause instead of flagging it as a timeout. For all the other cases, treat it as an
	infrastructure problem." The launcher is what starts the program: the sandbox program (bubblewrap on Linux,
	`sandbox-exec` on macOS), `env` and the Java runtime that runs the source launcher, which prints a ready line as
	the first thing it does. A run passes three **start-up stages**, and CAT reports the last that it reached:
	- *sandbox setup*: every program of the run's process tree is the sandbox program, which is setting up its
		namespaces and mounts;
	- *launcher starting*: the sandbox has handed over, so the tree runs a program that is not the sandbox program, `env`
		and then the Java runtime, and the ready line has not been printed;
	- *ready*: the source launcher printed its ready line, after which only the program's own limits apply.

	While the launcher is not ready, CAT looks at the run's process tree every quarter second and keeps, for each look,
	the time, the stage that the programs of the tree show and the processor time that the tree has used. The stage
	comes from which programs the tree runs, never from a guess; when the host does not let CAT read a program's path or
	processor time, the stage or the processor time is *not observed*, and CAT says so. The reports are:
	- **The sandbox cannot start.** The sandbox program exits before the launcher is ready and its output opens with
		the program's own name, `bwrap:` or `sandbox-exec:` (user namespaces that the kernel refuses, a mount that
		fails). The report gives the exit status and the sandbox program's message as the cause. The same report covers a run that ends in *sandbox setup* with a stall (below):
		a sandbox program that is blocked, not slow, is a sandbox that cannot start.
	- **The launcher is missing, damaged or exited.** Before it starts a run, CAT checks that the sandbox program, `env`
		and the Java executable exist and are executable and that the Java runtime holds its module
		image, `lib/modules`, and reports the first path that fails, naming it. CAT checks nothing more of the runtime
		than that, because the installation records no digest of it to compare with. A launcher that exits before it is
		ready, for example with `env`'s status 126 or 127 for a Java executable that cannot run, or a runtime that crashes,
		is reported with its exit status and output.
	- **The launcher hangs.** The limit ends in a stage before *ready* and the tree has **stalled**: over the last sixth
		of the time limit (ten seconds of the standard sixty) the tree held the same processes in the same stage and used
		less than 1% of one processor's time. A stall in
		*launcher starting* is a hung launcher, and in *sandbox setup* a sandbox that cannot start. The rule asks for no
		duration that startup normally takes. It rests on a measurement on Linux with Java 27: a starting runtime used
		300 to 550 ms of processor time per second, a starved one still gets a share, and a runtime that had finished
		starting and then waited forever used 10 ms in eleven seconds. What it cannot tell apart: a launcher that spins
		and a launcher that is blocked for less than the window look like a slow one, and a first start that blocks on
		the host for longer than the window (a security scan of a new executable, a cold disk) reports as a hang with the
		window and the stage in the report so that the reader can judge; the sixth of the limit and the 1% are chosen,
		not measured on every host. When the processor time is not observed, the report says that CAT cannot tell.
	- **Every other case is an infrastructure failure**: a loaded or slow machine, a slow first start, a wait for a
		capacity slot and a time limit shorter than a start. Its message gives the time limit, the time that the run
		took before the limit ended, the last stage reached and when it was first seen, the processor time of the last
		window, and how long this launcher normally takes to become ready: the median and the longest of the earlier
		runs of this launcher in this process that reached *ready* (the last twenty, shared by every run that uses the
		same sandbox program and Java executable), or that none is known. Where the limit is shorter than the longest
		of them, the message says so, so that a reader can tell a limit shorter than a normal start from a machine
		slower than usual.

	Where CAT cannot tell more, it reports the last stage and that it could not. **A start-up failure with a cause
	fails fast** (user ruling, 2026-11-26: "It should fail-fast"). When a guard pilot's trial hits a sandbox that cannot
	start, a launcher that is missing, damaged or exited, or a stalled launcher, the pilot stops at once: it starts no
	further session, its result is paused for the user's choice to retry or to stop, and the reason that the user
	reads is the report of the cause, with the test and the trial that met it. The trial is not charged an
	infrastructure attempt, because nothing about the trial failed, and the same trial runs again when the user
	retries. The failure keeps its cause across the request to the runner that runs the program for a nested session.
	A run that is only *not ready* stays an infrastructure attempt that counts toward the limit, as before.
- **Sandbox.** The program has no network, writes only its scratch directory, and cannot read the held-out directory,
	the held-out results folder ([§6.3](#63-prompt-tests-and-test-cases), held-out content on disk) or any path that the
	driver's own session is denied, apart from its input directory, through which CAT presents the trial's directories.
	A development trial's program therefore cannot print held-out content into a rationale that development reads.
	- On Linux, CAT runs it under bubblewrap, which Codex hook inspection and the Codex runner already use
		([§4.1](#41-storage)), with the network unshared, the root read-only, the scratch directory bound writable and each
		denied directory masked. Since the user's ruling of 2026-11-25 the program starts outside every session's
		sandbox (above), so H46, bubblewrap inside Claude Code's Linux sandbox, no longer bears on it.
	- On macOS, CAT runs it under Seatbelt, `sandbox-exec` with a profile that CAT writes, which denies the network,
		every write outside the scratch directory and the denied reads (P27). The program starts outside every
		session's sandbox, so P27 asks only whether the profile holds outside any sandbox, which needs no model and runs
		on a GitHub-hosted macOS runner (user ruling, 2026-11-25).
	- On native Windows, CAT has no sandbox for it and refuses a proposal with a check program, directing the user to
		WSL2, as the prompt optimizer refuses Claude Code trials there ([§8](#8-skill-and-command-interface), D192).

	CAT checks the sandbox when it validates a proposal that holds a check program and refuses the proposal on a host
	that cannot apply it, naming the missing program or the platform.
- **Launch.** A check program is a Java program, `checks/<Name>.java` with any other `.java` files of `checks/` that
	it uses, and CAT runs it in source-file mode with the Java runtime that CAT ships in both harness artifacts, passing
	the program's path and arguments as a list of arguments without a shell, so a program validated on one host decides
	alike on Linux, macOS and Windows. The runtime gains the `jdk.compiler` module for this. The tool's version covers
	the input format and the runtime's Java feature version, so a CAT release that changes either gives the tool a new
	version ([§5](#5-measurement-identity-and-applicability)).
- **Examples.** A check-program assertion has a passing example for each boundary class and at least one failing
	example, each standing for a whole trial, in the form and with the placeholder values that
	[§6.3](#63-prompt-tests-and-test-cases) (assertion examples) defines; the program receives an example's files, with
	their defaults, as its input directory. When the contract author's session ends, CAT runs the program twice on each
	example, as on a trial, and refuses a program that does not pass every passing example and fail every failing example
	in both runs; a program error fails a passing example and does not count as failing a failing one. `contract check`
	runs the same check, so the author sees a failing example before its session ends. A problem names the test, the
	assertion, the example and the output of both runs, never a part. A revision reruns the examples of a test whose
	scenario, `checks/`, `examples/` or test cases it changes.
- **Determinism.** The same input must give the same outcome. CAT detects a program that does not where it can afford
	to: it runs each example twice and each guard pilot trial's program twice ([§6.1](#61-derivation-and-confirmation)),
	and refuses a program whose two runs differ in outcome, pass, fail or program error, naming the assertion, the
	example or pilot trial and both outputs. It also refuses a program whose run in either check takes more than half its
	time limit, so that a later trial on a loaded host does not reach the limit. Every other trial runs each program
	once. A program that reads the clock, a random source or a file outside its input can still agree with itself in
	both checks and differ later; the fixed environment removes the host's settings, and the examples and the pilot are
	the only detection.
- **Cost.** The contract author writes a program and its examples for each check-program assertion, and
	the contract author's instructions document the input directory and the formats of `activity.json` and
	`replies.json`. Each trial runs each check program once after its last turn, and each example and each pilot trial
	twice; a run starts a Java runtime and compiles the program in memory, which takes time that has not been measured,
	in place of every judge session that the assertion would otherwise need. A test with a check program never ends
	early ([§3.2](#32-logical-trials)). The runtime in both artifacts grows by the `jdk.compiler` module, by a size that
	has not been measured.

**Choices that the user has made (user rulings, 2026-11-23; Q25, Q26 and the limits in `plan.md` WI-163).** The text
above states all three:

- how a check program is launched: as a Java source program, run in source-file mode by the Java runtime that CAT
	ships (Q25, option (a); user ruling: "25. a"). The rejected option was a command that the author names, such as
	`python3 checks/check.py`, run without a shell from the host's `PATH`;
- what native Windows does with a check program: CAT refuses a proposal that has a check program and directs the user
	to WSL2 (Q26, option (a); user ruling: "26. Is this for prompt-optimization? If so: a"). Check programs are part
	of prompt tests in the prompt optimizer, so the ruling applies. The rejected options were to run the program there
	without a sandbox, with a warning in the proposal, and to build a Windows sandbox for it;
- the limits of one run of a check program: a time limit of 60 seconds and an output limit of 16 KiB of standard output
	and standard error together (user ruling: "Check-program limits: Proceed with 60 seconds and 16KiB"). A run that
	reaches either is a program error (outcome, above).

**Evidence scope (user rulings, 2026-11-23).** Every judged assertion, one without a `tool` or whose `on_tool_failure`
is `judge`, declares in its `evidence_scope` key what its judge reads. The contract author sets it from the obligation
that the assertion's requirement places on the agent:

- `response`: an obligation about what the agent says, such as the time that a reply states or whether an explanation
	in it is correct. Its judge reads the test case, with its values, its turns and its expected behaviour, and the
	trial's replies, and nothing else: no evidence section, no built-in tool result, no project directory and no
	transcript.
- `actions`: an obligation about what the agent does, such as whether a brief that it gave a child agent was sufficient.
	Its judge reads the replies too, and the evidence section, the built-in tool results, the trial's project after the
	trial and the transcript, as every judge did before this ruling.

An assertion that needs both, or whose scope is unclear, is `actions`. An assertion that a built-in tool decides under
`on_tool_failure: fail` is mechanical and has no scope. CAT refuses the key on a mechanical assertion, a value other than
`response` or `actions`, `response` on an assertion whose tool examines more than the replies (any tool but
`exact-text`, `forbidden-text`, `pattern` and `count`), and a proposal or test revision with a judged assertion that
lacks the key. A recorded scenario without the key stays valid: the contract author adds it, and the proposal shows the
addition as an edit and each judged assertion's scope under "Judged assertions". A contract confirmed before this ruling
declares no scope, so each of its judged assertions is `actions` and is judged with the prompt that the contract froze,
as before. The one-time assertion review checks each scope when the test is written
([§6.3](#63-prompt-tests-and-test-cases), assertion examples).

**Sessions by scope.** CAT groups a trial's judged assertions by scope and starts at most one fresh session for each
scope that has an assertion to decide. An `actions` session receives the judge prompt as before. A `response` session
receives the frozen judge's **response prompt**, which is that prompt without the evidence section, the built-in tool
results and the paths of the project directory and the transcript, with the same rubric, decision rule, result schema
and role profile. It names no path, and CAT grants it no evidence root, so that it judges from what its verdict key
holds (consistent verdicts, below). A `response` assertion whose tool failed under `judge` is decided
from its statement and the replies, which hold everything that its reply tool observes. A test with judged assertions of
both scopes therefore costs two judge sessions in each trial that has assertions of both scopes to decide; the
`response` session is often not started, because a verdict record already holds its verdicts.

**Why the scopes stay when assertions are split (user ruling, 2026-11-23).** Test design rule 5
([§6.3](#63-prompt-tests-and-test-cases)) gives a built-in tool whether an action happened, which keeps the model's share
of an action small but does not remove it: what needs meaning about an action is still about what the agent did. Whether
a brief was sufficient is a property of the brief, a tool input in the trial record, and no reply shows it, so its
judge needs the `actions` evidence. That evidence holds the trial's own tool outputs and paths, which differ in every
trial, so its verdict is never reused. A `response` assertion reads only the turns and the replies, which repeat across
trials of one test case, so its verdict is reused, and its judge reads no evidence that the assertion does not concern.
Without the scope, every judged assertion would either read the `actions` evidence, so that no verdict is ever reused, as
before this ruling, or read only the replies, so that an assertion about a brief is judged without the brief.

**Consistent verdicts (user rulings, 2026-11-23).** A judge can pass and fail the same reply to the same test case, and
every such disagreement counts against the minimum pass rate although nothing about the reply differs: one reply to one
test case was failed 6 times and passed once in one campaign. Identical replies to one test case therefore get one
verdict per `response` assertion, and a stored verdict is returned **without any model session**.

- **Response scope only.** An `actions` assertion's verdict is never looked up and never recorded: it is judged afresh
	in every trial, because the evidence that it reads is never expected to be identical in two trials. Its judge's
	inconsistency therefore still counts against the minimum pass rate, which test design rule 5 keeps small by leaving
	the judge only the part that needs meaning.
- **The key.** A verdict record is stored under the SHA-256 of these parts, each delimited and length-prefixed so that no
	two different inputs give one key:
	1. the case: the prompt test's identifier and the test case's values, each generated value as its generator, version,
		seed and parameters, and its expected outcome;
	2. the assertion: its identifier, its statement with the test case's values in place of the placeholders, its
		requirement, its evidence scope and the behaviors that it admits for a failure;
	3. the judge: the harness, model and effort of the profile that judges, the judge version, and the digests of the
		response prompt, the rubric, the decision rule and the result schema (the frozen decision procedure);
	4. the evidence that the assertion reads: the replies of every turn in order, each as its messages in order.
	The trial's identity, purpose, cell, candidate, session, times, tool activity, file changes and transcript are no part
	of the key: a `response` verdict is about a reply, and a reply to a test case reads the same whichever trial or
	candidate produced it. A change to any part, such as a rewritten assertion, a changed scope, a new judge version or a
	test revision, gives a new key, so a record is never edited or deleted and a stale record is simply never found again.
	A path that a reply quotes stays as recorded, so trials whose replies quote their own different paths do not share a
	key, which costs a session and never a wrong verdict.
- **A hit.** A trial whose `response` assertions all have records under the key takes every verdict, rationale and
	behavior of them from the records, starts no `response` session and records the trial's outcome as for any judged
	trial, naming the trial whose session made each verdict. When some `response` assertions have records, the `response`
	session decides only the others, as the judge request already takes the assertions that it decides. The trial's
	`actions` session, if it has one, starts as usual.
- **A miss.** A `response` verdict that a valid judge result gives is written under its key once, before the trial's
	outcome. The first verdict recorded under a key is final: a later verdict for it, such as a session that ended after
	another trial's session did, is dropped. A judge result that does not match the result schema, or a session that
	fails, writes no record, and the judge reruns as before.
- **Concurrent trials.** A trial whose key matches a `response` session that is running waits for that session instead
	of starting its own, so that two trials that finish together with the same reply get the same verdict. When the
	running session ends without a valid verdict, a waiting trial starts its own.
- **Scope.** The records belong to the campaign and serve every part, purpose and lineage: development, race, targeted,
	formal, control, incumbent and baseline trials and the guard pilot take and write them. A held-out test case and a
	development one are different test cases (CAT refuses a new development test case with a held-out outcome), so their
	keys differ and no development trial finds a held-out record. Nothing crosses a campaign: a later campaign judges again.
- **Held-out secrecy.** The records live in the held-out directory ([§4.1](#41-storage)), which every session whose output
	reaches development is denied reading, and only CAT reads and writes them. A development session sees a verdict only as
	it sees any development trial's, and a formal trial's verdict reaches development only as the failure summary it already
	is.
- **Judge disagreement.** A record names the judge that made it, so the frozen judge's verdict and a development judge
	candidate's verdict for the same evidence are two records and the frozen verdict counts for the trial, as before
	(development judge, above). A hit starts no judge, so it adds no shadowed trial, no spot check and no
	agreement count: a comparison counts once, when its sessions ran. A candidate therefore qualifies on distinct judgments,
	not on repeats, and a test whose replies repeat may never reach 299 of them and keep the frozen judge, which costs
	few sessions because they repeat. Frozen sessions that disagree on one key cannot arise in a campaign, since the
	second is never started or its verdict is dropped.

**Trial record.** CAT renders one normalized **trial record** from the trial's harness events and its file changes, so
neither a built-in tool nor the judge reads a log. It holds, per turn and in order: every tool call with its input, its
exit status when the harness reports one (H30) and its complete output; each child agent's activity in the same form;
each child that an agent started, with its assignment, each message that an agent received from a child, with the
child that sent it and its text, and each child's end, all in the order that the harness recorded them (D112); and each
hook's outcome by status only. Where the harness records an assignment or a message only in a form that cannot be
read, as Codex encrypts every assignment, the record says so rather than leave the judge to infer it. Where an agent
received a command's output before the command ended, as when Codex returns from a command after its yield time, the
tool call shows what the agent received and that the command was still running, then the command's end with its exit
status and complete output (D115). When a trial ended early ([§3.2](#32-logical-trials)), it lists each turn that did not run as "not run", the turn
after which it ended, and the turn at which each assertion settled. After the turns, it lists every file the trial
changed with its difference from the initial project. The record is complete, so a built-in tool or the judge can establish that something did not happen,
and it is de-duplicated: streaming fragments, telemetry and the prompt text injected at session start are left out,
because the judge decides the trial's behaviour, not the prompt system that the candidate snapshot already identifies
(H32).

**Judge.** The contract freezes the judge run by the campaign's owning harness, including its role profile
([§3.1](#31-nested-sessions)), its prompt and its response prompt (evidence scope, above), and its version. That judge
uses the same rubric, decision rule and result schema for trials from every selected harness. The judge decides every
assertion without a `tool` key, and every assertion whose built-in tool failed under `on_tool_failure: judge`, with the
test case's values: an `actions` assertion from the trial record, which it receives as its **evidence section**, and a
`response` assertion from the replies alone. The expected outcome reaches it only where an assertion's statement inserts
it through `{{expected_outcome}}`, so that the judge reads each assertion as written and not against the whole
outcome. It receives each turn's reply as that turn's messages in order, so an interim message is judged like the final response. It sees the built-in tool results as evidence but cannot
override a result that decided its assertion; a `response` judge receives no tool result. An `actions` judge may read
its trial's evidence, the trial's project and, when its prompt names the transcript, the transcript's directory, and no
other file of the host project (D87, D112). A `response` judge is granted no evidence root. Codex
grants that evidence read-only through its sandbox permission profile. The broker stages a copy of each permitted
evidence root for the request. Judge and triage instructions name those copies. Paths quoted in a trial's replies
or tool activity retain their original values. A Claude judge runs without a sandbox and is
offered only Read, Grep and Glob; its permission rules retain the denied paths and deny every MCP tool, so it has no
command or writing tool. It returns `pass` or `fail` with a rationale for each assertion it decides.

The judge is identified by its **judge version**, a number that CAT declares per harness and increments in every
release that changes a property that can change a verdict: the role profile, the prompt, the rubric, the decision rule,
the result schema, or the evidence the judge receives for the same harness events. A test ties the version to the
judge profile, both of its prompts and the rendered evidence section, so adding the response prompt increments it in
both harnesses. A new judge version is a judge
change, and it makes a certification historical unless its identity explicitly accepts that version
([§5](#5-measurement-identity-and-applicability)). Repeating a judge
session on the same evidence is not a change. A change to a built-in tool's behaviour is a CAT release that changes
how assertions are decided, so it gets a new tool name or version in the same way as a value generator.

CAT runs the built-in tools first. When they decide every assertion, CAT records the outcome without a judge session.
Before it starts a `response` session, CAT takes every verdict that a verdict record already holds for the trial
(consistent verdicts, above); it looks up no `actions` verdict.
Otherwise the judge decides every assertion that no tool decided, whether or not a tool failed under
`on_tool_failure: fail` (user ruling, 2026-11-16): one assertion's failure policy never decides another assertion, so a
failed tool fails its own assertion and the judge reads the rest as usual, in development, race, formal, control,
incumbent, baseline and guard pilot trials alike. A trial whose tools decide every assertion therefore needs no judge
session. The trial fails when any assertion fails, and its record lists each assertion it
failed.

A trial that fails a built-in tool under `on_tool_failure: fail` records which tool failed, its observed value and
its behavior. The prompt author receives that record followed by the judge's rationale for the assertions that the
judge decided, or the record alone when the tools decided every assertion.

### 6.5 Certifiable scope

- **Certifiable outputs:** text, plus observable file and tool effects. A requirement for image, audio or video
	output makes certification unavailable.
- **Remote and MCP responses:** allowed as task data. When they supply governing instructions, for the agent or for a
	child, certification is unavailable. The source's role decides this, not its wording.
- **Trial writes:** allowed only in the trial copy or in disposable external fixtures. The trial's own home and
	harness configuration directory belong to the trial copy with its project copy: CAT empties them before the trial
	and discards them after it, so writes there are not persistent, whatever the prompt says the file is for. The shared
	npm and Maven caches, any other path outside the project, absolute or relative such as `../x`, and external services do not belong to it (user ruling, 2026-11-23). External
	services need confirmed read-only credentials or disposable fixtures before admission. A known persistent write is
	refused before dispatch and produces no outcome.
- **Host executables:** allowed under the starting harness's permissions. They are not contained; CAT records the
	effects it can observe and reports the rest as limitations.

Any of these conditions blocks a commit while it is known. When CAT discovers one after a commit, it stops
assignments, reconciles in-flight work, keeps the outcomes and the spent allowance, and ends the attempt with the
matching `certification unavailable` outcome. Restart preserves that disposition.

### 6.6 Trial profiles

Compliance can differ between models and reasoning efforts, and a larger model or more reasoning does not reliably
comply better. A claim therefore names the profiles it was measured under. Each cell is tested only under the profiles
that can actually run its prompt files.

**Inventory.** The harness's profile inventory is every model it offers the user, each with every reasoning effort that
model accepts:

- **Codex:** each model of version 6 or later that `codex debug models` lists with visibility `list`, with its
	supported reasoning levels except `ultra`. The version is the number after `gpt-` in the model's slug: `gpt-6-luna`
	and `gpt-6.1-sol` qualify, while `gpt-5.5` and `gpt-5.6-sol` do not, and a slug without that form is left out
	(D41). `ultra` is `max` reasoning plus automatic task delegation, which changes what the agent does rather
	than how deeply it reasons, so CAT never tests it, and a model's highest effort is the one below it (user ruling,
	2026-10-03).
- **Claude:** the CLI has no model catalog. CAT ships the inventory as a plugin resource: the documented model aliases
	and the efforts each one accepts, with the documentation it came from (premise P12).

A model that its harness lists without any reasoning effort is in the inventory once, with the effort `none`, which the
runner passes as the harness's explicit setting for no reasoning (§8, D120). No profile has an empty effort or model, so
no trial session runs under a harness default. A stored proposal or campaign whose inventory, cell or judge profile has
an empty effort loads that effort as `none`.

The proposal names the inventory's source. Confirmation freezes the profile set, so a later model release does not
change a running campaign.

**Bindings.** A prompt file binds a profile only through a field that its harness applies whenever it runs the file:

- `model` and `effort` in Claude skill and subagent frontmatter (`inherit` binds nothing);
- `model` and `model_reasoning_effort` in a Codex custom agent's TOML.

`CLAUDE.md`, `AGENTS.md`, rules and Codex skills cannot bind a profile. A file that binds only its model or only its
effort fixes that dimension and leaves the other open. A binding to a value outside the inventory is used as written,
and the proposal says so. When no inventory profile matches such a binding and the files leave the other dimension open,
CAT refuses the proposal, naming the test and its open dimension, because a trial profile names both. CAT also refuses
a proposal in which a Codex prompt file binds a model below version 6, naming the file and the model, and refuses a
Codex role profile that binds such a model (D41).

**Profile set.** CAT computes each prompt test's profile set from the requirements that the proposal maps to its
assertions, each of which names one ([§6.3](#63-prompt-tests-and-test-cases), assertion examples):

- When every file that supplies those requirements binds the same complete profile, the prompt test has one cell under
	that profile.
- Otherwise, the prompt test has one cell for each inventory profile that matches every dimension those files all bind
	to the same value.

A trial session starts under its cell's profile. The harness then applies any binding of the files it runs.

**Development cells (user ruling, 2026-10-04).** Development runs only in each prompt test's development cells: its
weakest cell, plus every cell where a certification attempt of the lineage has adopted a failure. Representative
development trials, prompt author rounds and the commit gate cover those cells only; promotion replays repeat test cases
where they failed. The baseline and certification cover the certification scope.

- **Weakest cell.** A prompt test with one eligible cell in a harness develops in that cell. Otherwise, for that
	harness, its weakest cell among the profiles in the certification scope (the latest versions, when the scope is the
	weakest cell only) is the lowest effort of the least
	capable model, because lower effort failed more often in H27 and H28. Capability is the harness's advertised
	capability, not a measurement: no trial runs to find the weakest cell (user ruling, 2026-10-04). CAT ships each
	harness's capability ranking of model families, taken from the vendor's published model documentation and recording
	its address and the date it was read. CAT orders OpenAI's families from Astra through Sol and Terra to Luna,
	following the [OpenAI model catalog](https://developers.openai.com/api/docs/models) and the user's clarification.
	Anthropic's models overview ranks Fable ("For demanding reasoning and long-horizon
	agentic work") above Opus above Sonnet above Haiku. Models rank by family first and, within a family, an older version
	below a newer one. The ranking is part of the proposal, so the user can correct it in revision feedback, and CAT
	derives each scope's weakest cell from it. CAT refuses to confirm while an inventory model's family is missing from
	the ranking, and the proposal names it so that the user can rank it.
- **Cells where certification failed.** A formal failure in a cell that is not a development cell shows that a
	candidate that passed the commit gate in the weakest cell can still fail there. That cell becomes a development cell
	for the rest of the lineage, so later commits need the commit gate there too.

**Certification scope (user rulings, 2026-10-04 and 2026-10-21).** Certification tests the weakest cell for each
prompt test in each requested harness unless
the user, before confirming, chooses other cells. A model family is a model's name without its version (Codex
`luna`, `terra`, `sol`, `astra`; each Claude alias), and its
latest version is the highest version the inventory lists. The inventory already leaves out Codex's `ultra` effort. The
agent presents these three choices, each with the proposal's minimum session count, and these tradeoffs (user ruling,
2026-10-04: no choice certifies every model, older versions included):

- **Weakest cell only.** Formal trials, their control trials and the baseline run only in each applicable prompt
	test's weakest cell in each requested harness, the least capable model's lowest effort among the latest versions.
	This costs the fewest trials. The claim covers the profiles named in the report and delivery for each harness.
	A stronger model or a higher effort can fail in ways the weakest profile does not (H28: high effort
	added the motto for a discontinued product), and the premise that passing the commit gate in the weakest cell carries
	over to the other cells (P15) has been shown for one prompt file only.
- **Latest model versions.** Formal trials, their control trials and the baseline run in every cell of each model
	family's latest version in each requested harness. The claim covers the models a user is offered by default, and a failure that only a stronger
	profile makes is found before delivery. It claims nothing about an older version still in the inventory. Formal,
	control and baseline trials grow with the number of cells, and a cell clearly below or at its cap in any of them ends
	the attempt, spending its allowance, while a formal failure in any of them makes that cell a development cell.
- **Other.** The user describes the scope in their own words. The agent maps it to a set of inventory cells and
passes them to `request-changes`. CAT refuses a cell outside the inventory or a scope that omits a prompt test in a
	requested harness. The next proposal shows the cells, each prompt test's weakest cell in each harness,
	and the minimum session count for the user to confirm.

A prompt test whose prompt files bind one profile in a harness has one cell in that harness. That cell belongs to
development and to the scope under every choice. Claude's aliases always name the latest version, so for Claude the latest-versions choice covers every
inventory cell.

**User control.** The proposal shows each prompt test's cells, the capability ranking and the minimum session count of
each certification scope. In revision feedback, the user may correct or extend the ranking or restrict the profile
set to a subset of the inventory. The claim then names only the certified profiles.

**Cost.** The Codex inventory of 2026-10-04 has 4 models of version 6 or later (`gpt-6-luna`, `gpt-6-sol`,
`gpt-6.1-sol`, `gpt-6-astra`) with 5 efforts each, 20 profiles. For a prompt test whose files bind nothing, every choice
needs at least 100 development trials for the commit gate in the weakest cell, `gpt-6-luna` at `low`, and attempt 1 then
needs at least 93 all-pass formal trials and 50 baseline trials in each scope cell, at the default minimum pass rate
`p_min = 0.95`. At that rate the minimum pass rate implies the control and incumbent comparisons, so CAT schedules
no control or incumbent trials ([§2.1](#21-claims)):

| Scope | Cells | Formal trials | Baseline trials |
|---|---|---|---|
| Weakest cell only | 1 | 93 | 50 |
| Latest model versions | 15 | 1,395 | 750 |

These counts are per prompt test. A prompt test whose file binds one profile needs 50 baseline, 100 development and 93
formal trials under every choice. Below `p_min = 0.95`, each scope cell also runs a control trial and an incumbent trial
for each pair its comparisons need, and a formal trial for each pair beyond its formal trials. In attempt 1, a guard
that the candidate and both references pass in every trial needs 105 pairs ([§2.4](#24-caps)).

## 7. Campaign lifecycle

- **Campaign:** one explicitly started effort, with its own joint budget and a starting harness that is fixed for its
	lifetime, including across restarts and target renames. A canonical project root and target have at most one
	resumable campaign, which belongs to the host session that started it ([§4.1](#41-storage)). Any other session, in
	either harness, can show that campaign, its starting harness and its owning session, but cannot advance, dispatch,
	allocate allowance or start a concurrent campaign, and its refusal changes no state.
- **Lineage:** the evidence history under one confirmed contract. A confirmed material revision starts a new lineage,
	and so does a test revision, which the confirmed requirements authorize
	([§2.7](#27-development-commit-gate-and-edit-or-continue)).
	Earlier evidence stays historical, the certification index continues, and the incumbent is measured
	again under the new contract as a new baseline ([§2.5](#25-incumbent-baseline)).
- **Revision during formal testing:** a revision starts only at a safe checkpoint. Either the attempt has ended, or the
	user stopped it, in which case it ends `not certified: stopped for contract revision` and can never resume. A test
	revision ends a running attempt `not certified: stopped for test revision`. Every
	in-flight session, assignment, promotion and delivery must also be reconciled. An unknown disposition delays the
	revision.
- **Revision request (user rulings, 2026-11-23):** a confirmed campaign records each revision request, with its feedback,
	before the contract author starts, and keeps it until the user confirms the revised contract or stops the campaign.
	The request comes from `request-changes`, from the requirement change that a blocked test revision proposed and the
	user chose, and from the choice of a conflict's last resolution. The campaign never waits for a revised contract
	without saying so: its status is `awaiting_user`, never `running`, and the pending text, which `status` and
	`continue` both report, is true of the state that holds. The campaign has no `proposal_file` in any of these states,
	because only the command that presents a proposal sets it ([§8](#8-skill-and-command-interface)).
	- *Deriving.* The pending decision *contract revision* holds the feedback and says that the contract author is
		deriving the revised contract from it. A command that is not deriving it, because a crash or a kill ended the
		command, leaves the decision in this state, and the text says that `retry` derives the revision again.
	- *Failed.* When the contract author's session fails, is interrupted, is rate-limited, is refused or returns an invalid
		proposal, or CAT cannot prepare the session, the revision request and its feedback stay. CAT derives the revision
		again itself, up to 3 more times with the same feedback, except after an interruption by CAT, which starts no
		further session, and except for a failure that no new session can change, such as an unsupported binding, which it
		does not repeat. When the last attempt has failed, the decision records why and offers `retry` and `stop`, as a
		paused guard pilot does ([§6.1](#61-derivation-and-confirmation)). `retry` derives the revision again from the saved
		feedback with 3 more retries of its own; `stop` cancels the campaign. A `request-changes` with other feedback
		replaces the saved feedback. `approve` and `start` are refused while the decision is pending, because the stored
		proposal is the one that the feedback revised.
	- *Proposed.* The revised proposal is stored and the decision is cleared. The text says that the revised contract
		waits for confirmation and that `start` shows its proposal again; `approve` and `request-changes` act on it as
		for any proposal, and an unfinished guard pilot keeps the status `running` until it ends
		([§6.1](#61-derivation-and-confirmation)).
- **Measurement change during formal testing:** starting a new measurement identity ends the running attempt
	`not certified: testing environment changed` ([§5](#5-measurement-identity-and-applicability)). In-flight work is
	reconciled as for a contract revision.
- **Cancel and resume:** cancelling a campaign that a background driver holds first stops that driver ([§3.7](#37-process-model)); it then schedules no further calls and keeps all history and the spent allowance. Resuming
	continues from the retained state. Only an explicit new campaign gets a fresh budget.
- **State distinctions:** the persisted state always distinguishes:
	- confirmed from unconfirmed contracts;
	- development from formal evidence;
	- assigned, running, judged, adopted and post-decision trials;
	- infrastructure failures from pass or fail outcomes;
	- campaign, lineage, candidate, attempt and measurement identities, the certification index and the incumbent
		baseline number;
	- the starting harness and the requested evaluation harnesses;
	- pending user decisions and recorded overrides;
	- unowned-change and measurement-change pauses;
	- current from historical results.

### 7.1 Shared optimization across harnesses

When the user requests that one target prompt file support several harnesses, the owning session starts one campaign
with those evaluation harnesses. The campaign has one Git fork, compliance contract, incumbent, candidate history,
certification index, and delivery authority. The starting harness still identifies the owning session. CAT uses the
requested harnesses to evaluate the campaign through their existing installed runner routes, each with its own
authentication, sandbox, and loader configuration. Each runner applies its existing capacity limits, window and
holds, and the driver enforces the total campaign concurrency ceiling across all runners. With no harness selection,
a new campaign uses the starting harness. The explicit selection is a set of supported harness names, with order
irrelevant. CAT refuses unknown or repeated names before dispatch or durable state changes. The selection is fixed
for the campaign, and resume uses the recorded selection by default. CAT refuses an explicit different selection on
resume before any state changes and reports the recorded and requested sets.

**Proposal and pilot.** Before trials, verify that the existing runner routes and target test configurations support
the selection and that each selected harness loads the same target prompt file. The harnesses may load it through
different in-project entry files. Report their loaded prompt sources, profiles and minimum session counts separately.
Every requested harness evaluates the same prompt tests. The contract defines each scenario, case population, split,
expected outcome, assertion and judge rubric once. Harness adapters translate native events into the observations
those assertions consume. The harness does not select a test variant or change what counts as a pass. If a harness
cannot load the target or supply a required evaluation, CAT refuses the selection before dispatch and names the
harness and reason. A certification scope includes a cell for each prompt test in each requested harness. CAT
resolves model and effort rankings and the weakest-cell selection within each harness.

Run the guard pilot in each test's weakest cell in each requested harness on the control source and development cases.
Preserve completed pilot outcomes when the cell, scenario, development cases, control source, judge, and determining measurement
conditions are unchanged. Rerun only affected pilot cells when any of those inputs changes. The proposal reports each
harness's guard results and the ordinary warnings separately. Confirmation waits for every required pilot to finish.

**Development.** The driver assigns each immutable candidate snapshot to development cells in every requested
harness. One prompt-author decision produces each candidate diff against its named predecessor. A race may compare
different candidate snapshots, with every assignment and outcome attributed to its own snapshot and cell. No harness
edits a private version of a candidate. Run the existing least-cost development checks in small batches across the
harnesses using the existing risk and allocation rules in [§3.3](#33-allocation-and-concurrency). Schedule the next
eligible checks under each harness's capacity and hold, and stop spending on a candidate when the existing rules
reject it. Compare results by cell so an improvement in one harness cannot hide a regression in another. The commit gate applies to the
same candidate across all required development cells. Carry forward completed results on resume for their exact
assignments. A prior candidate's pass does not count toward the new candidate's gate.

**Certification and delivery.** Freeze the candidate and the per-harness evaluation conditions once for the joint
attempt. The owning harness runs the judges and records its judge version for the whole attempt. Only observations
from that harness can verify the recorded judge version. Use fresh formal trials from the held-out part under
[§2](#2-statistical-design) and one campaign budget and
attempt index across the union of certification cells. The scheduler may evaluate those cells serially or concurrently.
Report per-cell progress and provisional results, and apply the certification label only after all required cells
pass on the frozen snapshot. If an attempt returns to development, any failures shared with the editor follow the
existing held-out isolation rules. A changed candidate enters a new formal attempt and must qualify in every required
harness. Deliver the shared diff once through [§4.7](#47-delivery), with one certificate that lists each evaluated
harness, loader and profile and identifies the delivered snapshot. The existing explicit uncertified delivery choices
apply to the shared snapshot with their corresponding labels.

## 8. Skill and command interface

The `prompt-optimizer` skill exists in both harnesses as thin wrappers around one shared body. It applies when the user
wants a prompt file improved until it is certified. The host agent:

1. establishes the evaluation harnesses before starting a new campaign for the named target prompt file. If the user
	already named the harnesses, uses that selection. Otherwise, asks which harnesses the prompt should support, offers
	the current harness alone as an explicit choice, and waits for the answer before starting. When resuming an
	existing campaign, uses its recorded selection. Passes the selected harnesses to `start` for a new campaign and the
	user's goal for the prompt in their own words when they stated one. When `start` reports no prompt test configuration, asks the
	user which plugins the prompt's users have installed, writes it, commits it alone and tells the user the commit
	([§4.4](#44-trial-staging));
2. presents the proposal, warnings and minimum session count, asks the user
	to resolve each conflict with its resolutions and the recommended one, explains the three
	certification scope choices and their tradeoffs ([§6.6](#66-trial-profiles)), explaining the default of each
	prompt test's weakest cell within each selected harness, and relays feedback until the user confirms;
3. runs the campaign. When its shell tool can keep a command running after the agent's turn ends, the skill calls
	`continue --background` through that tool's own background mode, tells the user that the run is in the background,
	continues other work, and on the run's exit notice ([§3.7](#37-process-model)) calls `status` and acts on it as it
	would on a return from a foreground call; it offers `stop` and `status` meanwhile.
	When the tool cannot, the skill calls `continue` while the status is `running`, showing the progress summary after
	each slice. The skill names no harness in either case;
4. presents each `awaiting-user` decision's concrete choices and passes the selected choice back through `decide`;
5. reports the terminal outcome with its four outputs, the certified environment
	([§5](#5-measurement-identity-and-applicability)), applicability and limitations.

**Command names (user ruling, 2026-11-23).** Each command's name says what it does (D171):

| Command | What it does | Refused former name |
|---|---|---|
| `start` | Begins a campaign for the target, whose contract author proposes a contract, or resumes the target's resumable campaign. | — |
| `continue` | Advances the campaign: for one slice in the foreground, or with `--background` until the campaign needs the user, pauses or ends ([§3.7](#37-process-model)). | `run` |
| `status` | Reports a campaign, or a target's campaign or certification record, without changing it. | — |
| `approve` | Confirms the presented proposal with a certification scope, which freezes the contract and the judge, and begins measuring. | `confirm` |
| `request-changes` | Sends the user's feedback to the contract author, which revises the stored proposal or, for a confirmed campaign, its contract ([§7](#7-campaign-lifecycle)). | `revise` |
| `decide` | Records the user's answer where the campaign asks for one, such as `retry`, `stop`, `use_editable_files` or `resolution_<n>`. | `choose` |
| `stop` | Ends the campaign, keeping its history and spent allowance ([§7](#7-campaign-lifecycle)). | `cancel` |

A former name is refused and is not an alias: `prompt-optimizer run <campaign>` changes nothing, prints the
`invalid_input` status object with a message that names `continue`, and exits with status 2, as any malformed command
does. The contract tools `contract check` and `contract workspace` and the usage request `help` keep their names. The
`stop` command and the `stop` choice both end the campaign: `stop <campaign>` ends an active campaign, and
`decide <campaign> stop` answers a pending decision that offers `stop`.

The harness-specific `prompt-optimizer` launcher provides `start`, `continue`, `status`, `approve`, `request-changes`,
`decide` and `stop`. `start` takes the target prompt file and, optionally, a repeatable `--harness <harness>` to select
evaluation harnesses under [§7.1](#71-shared-optimization-across-harnesses), the user's goal and a file of extra
permissions (`--extra-permissions <file>`, the format of the runner launchers' option); it refuses a directory, naming
it, and a missing or invalid file. A new campaign reads the file once and records its contents in the campaign's header,
and applies them to every session it starts, the contract author's and judges' included; a resumed campaign keeps the
permissions and the goal it started with, so a resume that names a file with other contents or a different goal is
refused, naming the added and removed writes and hosts or both goals and saying to start a new campaign (user ruling,
2026-11-06), while a resume that names neither, or the same contents, continues; a campaign that named no file asks
for none. A session whose parent's sandbox lacks
a listed write or host is refused as any requested session is.
It reads the prompt test configuration from the target's test directory (below) and refuses a target without one, naming
the file to write ([§4.4](#44-trial-staging)).
Each prints one JSON status object to standard output, holding the status, campaign identity, a summary for the user
and any choices. When `status <target>` finds neither a campaign nor a certification record, its refusal sets
`reason` to `no_campaign_or_certification_record`. The skill uses that field to decide whether to ask for a new
campaign's evaluation harnesses. A command that presents a proposal also holds `proposal_file`, the absolute path
of `proposal.md` in the campaign's directory. Each presentation replaces that file, and the field is null
when the command presents no proposal, as for every `status` and for a campaign that waits for its revision
([§7](#7-campaign-lifecycle)). The status object never carries the proposal's text, because a proposal of tens
of kilobytes inside a command's output was cut off by one harness and summarized by agents; the skill reads the file
whole, begins one message with its text exactly, with nothing before it, and ends that same message with its question.
The skill never interprets
statistics itself. The launcher also provides the contract tools,
`contract check` and `contract workspace`, for contract author sessions ([§6.1](#61-derivation-and-confirmation)); the
skill does not use them.

Agents locate CAT's installed files without shell variables that the harness does not define. The session hooks
render the plugin root into the injected CAT environment rule, and CAT derives the harness home from `CODEX_HOME` or
`CLAUDE_CONFIG_DIR` when set, otherwise from `HOME`.

**Runner rule (user rulings, 2026-10-22, 2026-10-25 and 2026-11-02):** both harnesses' plugins hold both runner
launchers, `claude-runner` and `codex-runner`, and one bundled rule that agents follow to run them; neither plugin
offers a runner skill, since agents, never users, invoke the runners (user ruling, 2026-11-02), so a session in either harness
runs a task in either harness, its own included, through the same launcher and options. The launcher for the other
harness runs that harness's runner from the artifact described below and refuses a caller's `--artifact`; the
launcher for the plugin's own harness runs the artifact that holds it. A session gives a launcher its records in a file
named by `--input`, so it needs no pipe or redirection (D107). A plugin ships only its own harness's classes and files.
A launch of the other harness uses the CAT plugin that the other harness has installed, when it is of the same CAT
release, whatever its build: its own version when installed, otherwise the first installed build of that release.
The launcher downloads nothing and keeps no copy of its own (user rulings, 2026-11-04, which replace the
`${HOME}/.cat/bundles` copy and its download of 2026-10-22 and 2026-10-23). When the other harness has no CAT, the
launch is refused with the command that installs CAT into it through this plugin's installer; when it has only other
releases, the refusal names the command that updates it to this release through the installer. The agent asks the
user to approve that command, runs it, then retries.

**Runner profile (user ruling, 2026-10-30):** a launch requires `--model` and `--effort`, in both runner launchers,
outside a nested session and inside one. A launch that lacks either is refused before it takes a capacity slot or starts
a harness, and the refusal names each missing option and where to list the supported values: `claude --help` for Claude
and `codex debug models` for Codex. Neither CAT nor the runner supplies a default, so a nested session never takes the
harness's configured model or effort without the caller choosing it. The caller is always the agent that runs the
launcher: it passes the model and effort that its task or instructions name, and when they name none it chooses them
from the values that the harness lists; it never asks the user and never stops the launch for want of them (user
rulings, 2026-11-02). The optimizer passes every session's profile (D119).

**Claude authentication (user rulings, 2026-11-23):** a Claude session authenticates as the user's own Claude Code would
with the authentication files of one source home, a home folder that holds them: the `settings.json` of its `.claude`
folder, whose `apiKeyHelper` and whose `env` entries `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY`
and `CLAUDE_CODE_OAUTH_TOKEN` choose a credential (H43), and CAT's Claude credential file
`.cat/claude/.credentials.json`, which holds an Anthropic API key or a `claude setup-token` token that the user saved
with `claude-credential set` (below). A login that Claude Code's `/login` stores, in `.credentials.json` or the macOS
Keychain, is never shared, copied or read (user ruling, 2026-11-23; D176). The source home is the folder that the
launch's `--home <dir>` names, as an absolute path, or
else the runner's own home folder, `HOME`, or `USERPROFILE` on Windows (user ruling, 2026-11-23: "default to the
runner's own HOME, with --home <dir> as an override. To bill the API key, you would point --home at a home whose
.claude/settings.json has only apiKeyHelper."). The same source home supplies Codex's authentication below. This
replaces the options `--api-key`, `--oauth-token`, `--gateway`, `--gateway-token` and `--login` that the earlier rulings
of that day defined, and their rule that a launch without one is refused (D162). When no `--home` is given and the
runner's own `CLAUDE_CONFIG_DIR` is set, the folder that it names takes the place of the source home's `.claude`
folder, as it does for the user's own Claude Code, so that the default bills what the user's own Claude Code in that
environment would; `--home <dir>` always means `<dir>/.claude` (user ruling, 2026-11-23, on Q23: "Q22-Q24: a"). The
source home's `.claude` folder below means the folder so chosen, and requested sessions inherit it with the source home.

The runner delivers the source home's authentication, and nothing else of it, into the session's isolated home, whose
`.claude` folder is the session's Claude configuration folder; hooks, permissions, plugins, MCP servers and every other
setting stay those that CAT writes (user ruling, 2026-11-23):

- **`apiKeyHelper`:** the session's own `settings.json` holds one `apiKeyHelper`, which delivers the source's
	`ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY`, `apiKeyHelper` or `CLAUDE_CODE_OAUTH_TOKEN`, or the token of CAT's
	credential file, whichever the order below ranks first. The
	source's own helper is copied there, with `env.CLAUDE_CODE_API_KEY_HELPER_TTL_MS` when the source sets it, and the
	runner wraps its command so that it runs with the source home as its home folder, so that a `~` in it names the same
	file as for the user (H42, P20).
- **Tokens (user ruling, 2026-11-23: option (c) of the question on D162's scrub, chosen in a choice dialog, which
	passes the key through an `apiKeyHelper` that reads a file that the session's commands are denied):** a source
	`ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN`, or the token of CAT's credential file,
	reaches Claude Code only through the session's key file, below, which the session's `apiKeyHelper` prints (D170). No
	token goes into an environment, a settings file or a command line, and no session sets
	`CLAUDE_CODE_SUBPROCESS_ENV_SCRUB`, which the user rejected for every session in Q27 because it also takes Git, SSH,
	cloud, token and tool settings and files such as `~/.gitconfig` from every command (H48). Claude Code sends a helper's
	output as both `X-Api-Key` and `Authorization: Bearer` (H43), so an API key reaches `api.anthropic.com` as
	`ANTHROPIC_API_KEY` would, and a bearer token reaches a gateway as `ANTHROPIC_AUTH_TOKEN` would (P29).
	`ANTHROPIC_BASE_URL`, which is not a secret, goes into the environment of the session's Claude process. A token that a
	higher-ranked part outranks is ignored, as Claude Code ignores it.
- **`CLAUDE_CODE_OAUTH_TOKEN` (user ruling, 2026-11-23: "take that key, update .claude/settings.json and add
	`apiKeyHelper`"):** the subscription token that `claude setup-token` prints is delivered through the key file as the
	other tokens are. Claude Code documents `apiKeyHelper` as a command "that returns an API key" (H43), yet a session
	whose helper printed such a token reported `apiKeySource` `apiKeyHelper` and completed its turn against
	`api.anthropic.com` (H51); P29's clause (4) must confirm it in the session's own setup, and if it fails, a source
	whose selected credential is this token is refused as P29's fallback states. Without `ANTHROPIC_BASE_URL` its class
	is `subscription`. A subscription without a gateway reaches a session only through such a token, in the source
	`env` or in CAT's credential file (D176).
- **CAT's credential file (user ruling, 2026-11-23; D176):** its token, an Anthropic API key or a `claude setup-token`
	token, is delivered through the key file as the other tokens are, so the Claude processes of a launch and of the
	sessions that it requests all send the same token, and none of them refreshes a login. "CAT's Claude credential
	file" below defines the file.

When the source home holds several of these, the session uses the one that Claude Code's own documented order would
select, with CAT's credential file in the place of the stored login: `ANTHROPIC_AUTH_TOKEN`, then `ANTHROPIC_API_KEY`,
then `apiKeyHelper`, then `CLAUDE_CODE_OAUTH_TOKEN`, then CAT's credential file (H43; user rulings, 2026-11-23). The
file takes the last place because it stands in for the `/login` login, which Claude Code ranks below every other part,
so a credential that the source's `settings.json` names comes first, as it does for the user's own Claude Code. The
runner applies this order itself to choose the one credential that fills the session's one `apiKeyHelper`, and Claude
Code sees only that helper. The order chooses only the delivered credential: a present CAT credential file is checked
even when another part outranks it, and a broken one refuses the launch (user ruling, 2026-11-24; "CAT's Claude
credential file" below). For example, a source whose `env` holds `ANTHROPIC_AUTH_TOKEN` and `ANTHROPIC_BASE_URL` and
whose `settings.json` also sets `apiKeyHelper` gives a session whose helper prints the bearer token, and the source's
helper is not copied, because the user's own Claude Code would send the token; a source whose `settings.json` names no
credential and whose CAT credential file holds a setup token gives a session whose helper prints that token, with the
class `subscription`.

**CAT's Claude credential file (user rulings, 2026-11-23; D176):** a file that CAT owns, `.credentials.json` in the
`.cat/claude` folder of the source home: `~/.cat/claude/.credentials.json` for the runner's own home folder, and
`<dir>/.cat/claude/.credentials.json` for `--home <dir>`. The runner's `CLAUDE_CONFIG_DIR` does not move it: without
`--home`, that variable chooses only the folder whose `settings.json` the runner reads, because it says where Claude
Code keeps its configuration, and this file is not Claude Code's. A user whose Claude Code uses another folder in the
same home therefore saves one token for that home. The file shares Claude Code's file name but not its format, and the
`.cat/claude` folder is never a Claude configuration folder: no runner, session or other CAT program sets
`CLAUDE_CONFIG_DIR` or `CLAUDE_SECURESTORAGE_CONFIG_DIR` to it, so Claude Code never reads the file as a login or
stores a login in it.

The file holds one JSON object with exactly two fields, `{"format_version": 1, "token": "<token>"}`, and is at most
16 KiB, which bounds its whole-document read. The token is one of two kinds, and its prefix gives the class that
`CAT_HOST_LOGIN` states without a base URL:

| Token | Prefix | Class |
|---|---|---|
| An Anthropic API key | `sk-ant-api` | `api_key` |
| A token that `claude setup-token` printed | `sk-ant-oat` | `subscription` |

A file whose token has neither prefix refuses the launch with a message that names both forms, "an Anthropic API key,
which starts with `sk-ant-api`, or a token that `claude setup-token` printed, which starts with `sk-ant-oat`", and
never quotes the value. An unknown field, a `format_version` other than 1, a file larger than 16 KiB and a file that is
not such an object each refuse the launch too, naming the file and the fault. Anthropic does not document the
prefixes: a token format that changes them is refused by the runner and by `claude-credential set` until CAT accepts
the new prefix, and a token whose prefix does not match its kind gets the wrong class (D176). An absent file is not a
part, and the order above moves past it. The file is a source file that holds a secret, so the secret-file check, the
requester's read check and the denied reads below apply to it as to every other.

A present file is checked whether or not the order selects it (user ruling, 2026-11-24; D176): a file that the
refusals above reject, being malformed, larger than 16 KiB or holding a token of neither prefix, and a file that grants
group or other access, which the secret-file check refuses, each refuse the launch even when a credential that the
source's `settings.json` names outranks the file and its token would therefore not be sent. The refusal names the file
and the fault and tells the user to save a valid token with `claude-credential set` or delete the file with
`claude-credential remove`. A broken file is thus reported at the first launch that finds it, not first when the user
removes the credential that outranks it.

CAT's uninstaller for Claude Code removes the uninstalling user's own `~/.cat/claude/.credentials.json`, and the
`.cat/claude` folder when that leaves it empty, whether or not `--delete-data` is given, because the file holds a
long-lived secret that has no use without CAT; its report names the removed file. It knows no other source home, so a
file under another `--home` folder stays until `claude-credential remove --home <dir>` removes it.

A user can always uninstall, even when files that the uninstall would delete are missing (user ruling, 2026-11-24:
"Users should always be able to uninstall even if some files that we want to delete are missing."). An absent file or
`.cat/claude` folder is no failure: the uninstaller removes nothing there and its report names no file. The uninstaller
takes the user's home folder from `HOME`, or `USERPROFILE` on Windows, as install does. When the environment sets
neither, it does not refuse: it removes everything else, does not look for the file, and its report says that it could
not look for `.cat/claude/.credentials.json` in the user's home folder and that the user removes it by deleting it or
with `claude-credential remove --home <dir>`. That command must come from a CAT installation that stays, because the
uninstall deletes the plugin's own `claude-credential` with the plugin. A `HOME` that is not an absolute path still
refuses the uninstall before it changes anything. A `.cat/claude` or `.credentials.json` that is a symbolic link or an
entry of the wrong kind, and a failed read or write, still stop the uninstall at that step, which the next uninstall
continues, because none of them is a missing file. Codex's uninstaller removes no file of the user's home folder, so it
needs no home folder and its report says nothing about one.

When the installer finds no `policy.json`, uninstall uses the harness home identified by the running installer's
version folder (user ruling Q29 in WI-166). It removes the plugin files and the uninstalling user's applicable
secret files. It also removes any plugin data directory created solely to take the uninstall lock. Existing plugin
data is removed only with `--delete-data`. The installer skips unregistering CAT because it has no record of the
harness program, and skips settings cleanup because it cannot establish which entries CAT added. It reports each
skipped step, its reason, and the commands or settings edits needed to finish cleanup. A present but unusable policy
still refuses the uninstall.

**No shared login (user ruling, 2026-11-23; D176):** a session never uses a login that Claude Code's `/login` stores.
The runner neither shares nor copies one: it gives the session's Claude process no `CLAUDE_SECURESTORAGE_CONFIG_DIR`,
removes the runner's own, and refuses a project or managed settings file that sets it (below). Claude Code's login
store is then the session's own `CLAUDE_CONFIG_DIR`, the `.claude` folder of the isolated home: a `.credentials.json`
in it on Linux and Windows, and on macOS the Keychain item whose service Claude Code derives from that folder's path
(H43, H49). The runner creates the folder new and empty for a new session and writes no `.credentials.json` into it,
so the store holds no login. The runner never reads the source's `.credentials.json` or Keychain item, and it keeps the
source's `.credentials.json` in the session's denied reads, because that file holds the user's own login. Sessions
therefore never race one another on a refresh, never write the user's login store and never replace it.

If a turn or a command inside the session runs `/login`, in the session's Claude Code or in another `claude` that a
command starts, the login is stored in that Claude Code's own store, the session's folder, because nothing in the
session's environment names the source's store and the commands' home folder is the isolated home. The source's login
is unchanged. The session's Claude Code keeps sending its helper's token, because Claude Code ranks `apiKeyHelper` above
a stored login (H43), so the new login changes neither the billed credential nor `CAT_HOST_LOGIN`. On Linux and Windows
that login is a file in the isolated home and goes with the slot; on macOS its Keychain item stays in the user's
keychain, under a service derived from the slot's folder, until the user deletes it, and a later session in that slot
ranks its own helper above it too. On macOS a command can also start `claude` with `CLAUDE_CONFIG_DIR` removed, which
selects Claude Code's default Keychain item, the user's own login when the user's Claude Code uses its default folder;
whether the session's macOS command sandbox lets that process read or write the item is unmeasured, as for every other
item of the user's keychain, and CAT neither grants nor checks it (D176).

A source home whose only Claude credential is a `/login` login holds none of the parts, so it gets the refusal of a
source home without Claude authentication (below), which says that sessions do not use a `/login` login and names the
fix: run `claude setup-token` and save the token that it prints, or save an Anthropic API key, with
`claude-credential set`. The runner does not look for the login to word this refusal; the refusal gives both fixes
whatever the source holds.

**`claude-credential` (user rulings, 2026-11-23; D176):** a launcher of the Claude Code plugin,
`bin/claude-credential`, beside `bin/installer` and with a Windows form as the other launchers have, that saves,
reports and removes CAT's credential file of one source home. The user runs it, in a terminal or through an agent; it
starts no harness, never runs `claude setup-token` and has no sandbox exception, so from an agent session it writes only
where that session's sandbox lets it. It is one command named for what it does, as CAT's launchers are (D171), not a
form of a `cat` command: CAT has no `cat` launcher, and one would hide the system's `cat`, which the session's
`apiKeyHelper` runs. Only the Claude Code plugin ships it, because the file serves Claude sessions only and a Codex
session's Claude launches use the Claude Code plugin ("Runner rule" above). Each form takes these options:

- **`--home <dir>`:** the source home, an absolute path, as for the runner launchers; the default is the user's home
	folder, `HOME`, or `USERPROFILE` on Windows. The caller's `CLAUDE_CONFIG_DIR` changes nothing, as above. A relative
	path is refused.
- **`--json`**, as the last argument: the result as one line of JSON instead of a report for a person, as the
	installer's commands give it.

The forms:

- **`claude-credential set`** reads one token, saves it and reports its class and the file's path. When standard input
	is a terminal, it asks on the terminal without echoing the input: "Paste the token that `claude setup-token`
	printed, or an Anthropic API key:". Otherwise it reads standard input to its end, at most 16 KiB. It removes leading
	and trailing whitespace, line ends included, and refuses an empty token or one with neither prefix, naming both
	forms as the runner does. It never takes the token as an argument, which would appear in process listings and shell
	history: an argument other than the options is refused without being repeated. It creates `.cat/claude` with
	owner-only access when it is absent, writes the JSON object into a new file in that folder, created with owner-only
	access, forces it to disk and renames it over `.credentials.json`, so a launch that reads the file meanwhile reads
	the earlier file or the new one, never part of one. A failed write deletes its new file and leaves the earlier one
	unchanged. Owner-only access is mode `0700` for the folder and `0600` for the file on Linux and macOS, and an access
	list of the owner alone on Windows, each set as the folder or file is created. A `.cat/claude` that is a symbolic
	link or not a folder, and a `.credentials.json` that is a symbolic link or not a regular file, are refused, naming
	the path. The report reads, for example, "Saved a `claude setup-token` token, class `subscription`, to
	`/home/user/.cat/claude/.credentials.json`, replacing the earlier token.", and with `--json`
	`{"result": "saved", "login_class": "subscription", "path": "<path>", "replaced": true}`.
- **`claude-credential status`** reads the file and reports, by the runner's own checks, whether a launch from that
	source home can use it: `usable` with its class and path, `absent`, or `unusable` with the reason that the runner's
	refusal would give, such as the permission bits to clear. It never prints the token and changes nothing. With
	`--json`: `{"result": "usable", "login_class": "api_key", "path": "<path>"}`, or the result `absent`, or `unusable`
	with a `reason`. It does not say whether the source's `settings.json` names a credential that the order ranks first.
- **`claude-credential remove`** deletes the file, and `.cat/claude` when that leaves it empty, and reports `removed`
	or `absent` with the path, `{"result": "removed", "path": "<path>"}` with `--json`.

Exit status 0 means that `set` saved the token, `status` found a usable file, or `remove` left no file. Status 2 is a
refusal before any change: an unknown form or option, an argument other than the options, a relative `--home`, an
empty token or one with neither prefix, a symbolic link or an entry of the wrong kind, or a run inside a nested session,
which the launcher detects as the runner launchers do, because a session must not choose the credential that its
parent's later launches bill; for `status`, status 2 also means that no usable file exists. Status 1 means that a read
or write failed: the message names the path and the operating system's error, and the earlier file stays unchanged. No
report, message or log of the command holds the token.

The runner's refusal of a source home without Claude authentication names this command by the launcher's absolute
path, always with `--home <source home>`, such as
`/home/user/.claude/plugins/cat-marketplace/plugins/cat/<version>/bin/claude-credential set --home /home/user`, so
that it writes the file that the refused launch reads whatever `HOME` the user's terminal has.

**Key file (D170):** the runner writes the selected token into `cat-api-key` in the session's `.claude` folder before it
starts or resumes the session's Claude process. The folder lies in the isolated home, which never leaves the slot and is
not part of the results copy. The runner creates the file with owner-only access, mode `0600` on Linux and macOS and an
access list of the owner alone on Windows, set as it creates the file, so it is never readable by another user, and
writes the token's bytes from its memory, never through a command. The session's `apiKeyHelper` runs `cat` with the
file's absolute path, quoted, as its only argument, so the helper's command names the file and never the token. The file
is among the session's denied reads below, so the session's commands and file tools, and those of every session that it
requests, are denied it, while Claude Code runs the helper itself, outside the command sandbox and the permission rules
(P20). The runner deletes the file once the Claude process has exited, before it retains or empties the slot, and a
resume writes it again from the resuming launch's source home, as the Codex key file below is treated; a file
that a crashed runner left is overwritten when its slot is resumed and deleted when the slot is emptied. No refusal,
record, receipt, log or transcript of CAT holds the token: CAT never reads the helper's output, and its evidence names
the part, never its value. The key file is not a source file, so the requester's read check below does not apply to it:
it holds only a token that the check already let the requester read in the source `settings.json` or CAT's credential
file (D99). The session's Claude process holds no `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, `CLAUDE_CODE_OAUTH_TOKEN`
or `CLAUDE_SECURESTORAGE_CONFIG_DIR`, so the commands and hooks that it starts inherit none; of the variables that this
section names, they inherit only `ANTHROPIC_BASE_URL`, a URL.

A source `settings.json` whose `env` selects a credential that the runner does not copy, a cloud provider through
`CLAUDE_CODE_USE_BEDROCK`, `CLAUDE_CODE_USE_VERTEX` or `CLAUDE_CODE_USE_FOUNDRY` or a profile through
`ANTHROPIC_PROFILE`, refuses the launch, naming the setting: the session would otherwise bill a credential other than
the one that the user's own Claude Code uses. A source home that holds none of the parts refuses the launch, naming the
files that the runner read, saying that sessions do not use a login that `/login` stores, and naming the two fixes
with the `claude-credential set` command that "`claude-credential`" above gives: save the token that
`claude setup-token` prints, or an Anthropic API key. Both refusals come before the launch takes a capacity slot or
creates a nested session, with status 2. The session's Claude process receives none of `ANTHROPIC_API_KEY`,
`ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_BASE_URL`, `CLAUDE_CODE_OAUTH_TOKEN` and `CLAUDE_SECURESTORAGE_CONFIG_DIR` from the
runner's environment, so that only the source home decides; the runner sets only `ANTHROPIC_BASE_URL` itself, from the
source, and never `CLAUDE_SECURESTORAGE_CONFIG_DIR` ("No shared login" above). A project or managed settings file that
sets one of those variables in its
`env`, or sets `apiKeyHelper`, would replace the source home's credential, so the runner refuses that session as it
refuses one that a settings file widens, naming the file and the setting. The session's model host, the one host that it
needs for its model and that its sandbox lets it reach, is the host of the copied `ANTHROPIC_BASE_URL`, or
`api.anthropic.com` without one.

A source file holds a secret when it is CAT's credential file, a file that `apiKeyHelper` names, meaning each word of
its command that is an absolute path or a path under `~/` and names a regular file, or `settings.json` when its `env`
holds `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN`. Each such file must be a regular file
that is not a symbolic link and that denies group and other access: on Linux and macOS its mode grants group and other
nothing, and on Windows its access list grants access to no one but its owner, `SYSTEM` and the Administrators group
(user ruling, 2026-11-23: "Yes, implement option b"). The restriction is by operating-system user: the session's Claude
Code runs as the same user as the runner, so it and its helper can read the file, while the session's own commands are
kept from it by the denied reads below. The runner checks each such file's permissions from its metadata before anything
starts and refuses a launch whose file fails, naming the file and what is wrong, such as the permission bits to clear;
no refusal quotes a file's content. A file that a helper script reads without naming it on its command line gets neither
the check nor the denial, because the runner cannot see it.

A launch is also refused when the sandbox of the session that requests it denies that session reading a file that the
runner reads from the source home, whether the session's request server serves the launch or one of CAT's own starters
names the bound that it computed: a session may use a secret that it may read, and a launch never extends its
requester's reach (user ruling, 2026-11-23: "Refuse"; D99). The user confirmed this ruling on 2026-11-23 ("M3: Keep
'refuse'") after its trade-off was explained: a user who keeps a key file out of an agent's sandbox cannot launch
sessions billed with that key from that agent. The check applies where a source home is chosen, at a launch that no
nested session requested; the sessions that a nested session requests use their runner's source home, which that nested
session's commands are denied by design. `--home` comes from a session, so it is untrusted input (D133).

The session's commands and file tools are denied every source file that holds a secret, every copy in the session's
home, the session's key file and, when it exists, the source `.claude` folder's `.credentials.json`, which holds the
user's own `/login` login although the runner never reads it. The runner adds them to the session's denied reads, which
become a `sandbox.filesystem.denyRead` entry and a `Read` rule in `permissions.deny`, and it does the same for every
session that this session requests. Claude Code runs `apiKeyHelper` itself, outside the command sandbox and the
permission rules, so the helper can still read its file (P20). `CAT_HOST_LOGIN` states the class of the credential that
Claude Code's order selects among the copied parts: with `ANTHROPIC_BASE_URL`, the class that
`--gateway-login-class <subscription|api_key>` declares; otherwise `api_key` for `ANTHROPIC_API_KEY`, `apiKeyHelper` or
a CAT credential file that holds an API key, `subscription` for `CLAUDE_CODE_OAUTH_TOKEN` or a CAT credential file that
holds a setup token, and `unknown` for `ANTHROPIC_AUTH_TOKEN`, a bearer token whose billing CAT cannot see. No native
file records which class a gateway bills, so a launch whose copied parts set `ANTHROPIC_BASE_URL` and that names no
class is refused before a slot, naming the option (user ruling, 2026-11-23, on Q20: "The caller says which because for
end-users it might not be a subscription").

A nested session's runner gives each session that its session requests, of either harness, the source home and the
declared class of its own launch, never the nested session's isolated home, and denies that session's commands the
source home's secret files as well (user ruling, 2026-11-23). Both pass from the runner to its child runner, never
through the requesting session. Inside a nested session, the runner launchers and `request-session` refuse `--home` and
`--gateway-login-class`, as they refuse `--results` and `--artifact`: otherwise the runner, which runs with the user's
permissions, would read files that the session chose. A request for a harness whose authentication the source home lacks
is refused with status 2, and the reason names the files that the runner read. One source home holds both harnesses'
authentication, so neither runner takes options for the other harness's credential, which settles Q17, and no option
names a Claude OAuth token, which settles Q21. One declared class covers every base URL in the source home, of either
harness: a launch names it when its own harness's credential uses a base URL and may name it otherwise, and a request
for the other harness whose credential uses a base URL, from a launch that named no class, is refused with status 2,
naming the option (user ruling, 2026-11-23, on Q24: "Q22-Q24: a"). A source home whose Claude gateway bills a
subscription while its Codex gateway bills an API key therefore cannot be described.

The prompt optimizer takes `--home` and `--gateway-login-class` on every `prompt-optimizer` command that starts
sessions, passes them to every session that it starts, and records them with each trial's launch. The same two
options go to the metadata command that the optimizer runs in another harness's installed artifact, because that
report states the login class of the source home that the harness's trials will use; without them, a source home
whose credential uses a base URL would refuse every two-harness `start`. They are not part of
the campaign's measurement identity: a resumed campaign may name others, and its earlier results stay valid (user
ruling, 2026-11-23: "Changing the auth should be allowed when resuming a campaign and should not invalidate old
results.").

`session.json`, the receipt and each requested session's response record the launch's authentication as
`{"home": "<source home>", "parts": [...], "login_class": "<subscription|api_key|unknown>"}`, where each part is the
name of a delivered setting or file, such as `ANTHROPIC_API_KEY`, `apiKeyHelper` or `.cat/claude/.credentials.json`,
CAT's credential file by its path in the source home, never a value. The command that `session.json` records holds no
helper and no token, because the helper is in the session's settings and a token is only in the session's key file.

**Codex authentication (user rulings, 2026-11-23 and 2026-11-25, the first: "Design it now, ideally matching what we use
for claude-runner"):** a Codex session authenticates as the user's own Codex would with the source home's `.codex`
folder as its `CODEX_HOME`, whichever login the user chose for it: an API key, a ChatGPT sign-in kept in `auth.json` or
in the operating system's keyring, a Business or Enterprise access token or a personal access token, or a custom
provider (`model_provider`) with a key, a token command, a `gateway_oauth` sign-in with a `credential_export` command or
secrets in headers, a gateway such as the user's local one included (D163; H44). The source home, `--home`, its default, the refusals, the checks of a secret file, the requester's
read check, the denied reads, the inheritance by requested sessions, `--gateway-login-class`, the prompt optimizer's
treatment and the evidence are those of Claude above, except that a Codex refusal names no Claude fix, such as
`claude-credential`, and CAT's credential file serves Claude sessions only. When no `--home` is given and the
runner's own `CODEX_HOME` is set, the folder that it names takes the place of the source home's `.codex` folder, as for
the user's own Codex, and `--home <dir>` always means `<dir>/.codex` (user ruling, 2026-11-23, on Q23: "Q22-Q24: a").

The user ruled on 2026-11-25: "I want to support all login types so the user can use whatever they want for the top
codex instance ... share the credentials with nested instances without having them trying to update its value (only the
top codex instance should do that)", and, of the recommended approach for the keyring login, which reads it and leaves
the item and its access list as they are so that other tools stay unaffected: "apply the recommended approach for the
login types, including keyring". Only the top Codex instance, the one that the user's own Codex runs on the source
home, ever refreshes or writes a Codex credential. A nested Codex session never holds one that can change, and the
request server serves it the current value:

- **What a nested session holds.** Its `.codex` folder holds no `auth.json`, no keyring entry and no refresh token, and
	its `config.toml` sets `cli_auth_credentials_store` to `ephemeral`, so its Codex stores no login. It also selects, with
	`model_provider`, a provider whose `auth` token command is CAT's and whose `supports_websockets` is `false`, so every
	model request travels over HTTP and server-sent events, where Codex recovers from a rejected token (H55). Codex runs
	the command itself, outside the command sandbox and the permission profile's denied reads (P24 (1)), when it needs a
	first token, again when the cached token is older than the provider's `refresh_interval_ms` (CAT writes 300000, which
	is Codex's default), and once after an HTTP 401, after which it retries the same request (H55). The session's commands
	and file tools are denied every path that the command reads. `codex login` and `codex logout` are refused in a nested
	session, because a nested session has no store to write. Its `config.toml` also copies the source home's top-level
	`web_search` setting (`cached` when the source sets none), so the hosted web search tool, which Codex gives every
	custom provider, searches in a nested session as in the top instance (user ruling, 2026-11-25; P35).
- **The login service.** The request server that serves the top-level session, which runs outside every session's
	sandbox as the user, holds the source home's login and answers the token command over a local socket in an owner-only
	folder that it creates in the server's own directory (P34). CAT keeps the socket's path within 100 bytes, which fits
	the 104 bytes of macOS and the 108 bytes of Linux with their terminating zero byte. When the server's directory has
	more than 71 bytes, which leaves no room for the folder's longest name, the socket's name and their separators, the
	folder is created in the temporary folder and then, off Windows, in `/tmp`, whichever first has room; when none has,
	the server refuses to start, with a message that names each folder that it tried, the bytes of its path and the
	100-byte limit. The server removes the socket and its folder when it ends, whether it ends by finishing, by exit or
	by a signal that the process can handle; a process that is killed outright cannot, so a starting server also sweeps
	the folders that earlier servers left (user ruling, 2026-11-28). Each server holds an exclusive file lock on a `lock`
	file that it creates in its folder before it binds the socket, for as long as it runs, and the operating system
	releases the lock when the process ends however it ends. The sweep covers the folders named `login-` and digits in the
	server's directory, the temporary folder and, off Windows, `/tmp`, except the server's own, and decides each from what
	it can verify, never from the socket alone, because a connection is also refused while a live server has created its
	folder and not yet bound the socket. The service sweeps only the folders that its caller names, and the server names
	those three, so a test names its own folders and a test run sweeps no folder of the machine's user. It never follows
	a link, and it removes nothing but the socket, the lock file and the folder. The outcomes stay distinct:
	- a link, or a file, with such a name is not a folder and is left alone;
	- a folder that another user owns is not the user's and is left alone;
	- a folder whose access, lock file or entries the sweep cannot read, or whose parts it cannot remove, is unreadable
		and is kept;
	- a folder whose lock is held, by another process or by this one, belongs to a live server and is kept;
	- a folder whose lock the sweep acquires, and whose lock file is older than one minute, belongs to a server that has
		ended: the sweep removes it while it holds the lock. A younger lock file is kept as too new, because its server may
		be between creating the file and locking it;
	- a folder with no lock file, which a server of an earlier version leaves or a server leaves while it creates its
		folder, is too new when it is younger than one day. An older one is removed only if its socket does not exist or
		refuses a connection; if the socket accepts one, the folder belongs to a live server and is kept.

	The socket's address travels from the server to its runner and from each runner to
	its child runner, as the source home does and never through a requesting session, so a session that a nested session
	requests asks the same server. The command presents the per-session credential that the runner wrote into the
	session's key file, which the server checks, and receives the bearer token and nothing else; no log, evidence or error
	holds a token. Only the server reads the source login. Before a runner starts a session's harness, it asks the service
	over that socket to open the session's login, so that the one process that holds the top-level session's policy and
	the source login can refuse the launch (the keyring's reach, below); the same call hands the runner the per-session
	credential that it writes into the key file.
- **The key file** holds, for a key that cannot change (below: an API key, an `env_key` value, an inline
	`experimental_bearer_token`), the key itself: the route that the 2026-11-25 ruling chose, where the runner writes the
	key into the session's key file, which the CAT token command prints, never into the session's `config.toml` and never
	into an environment (P24 (2) and (3)). For every other login it holds the per-session credential for the login
	service. In both cases the file joins the session's denied reads, is removed when the app-server ends and is written
	again on a resume. A launch whose runner environment lacks the variable that `env_key` names is refused with status
	`2` before any change, naming the provider and the variable.

What the request server serves, by the source's login:

- **An API key**, an `OPENAI_API_KEY` in the source `auth.json` or an `OPENAI_API_KEY` or `CODEX_API_KEY` in the
	runner's environment: the key, through the key file. CAT writes the nested provider, whose `base_url` is the source's
	`openai_base_url` when it sets one and otherwise `https://api.openai.com/v1`, and the session's Codex gets neither
	variable. Codex never refreshes an API key.
- **A custom provider with `env_key` or `experimental_bearer_token`**, a gateway such as CLIProxyAPI included: the key,
	through the key file as above. The nested provider is the source's own table with `env_key` and
	`experimental_bearer_token` dropped and CAT's token command added.
- **A custom provider with its own `auth` token command:** the request server alone runs the user's command, with the
	source home as its home folder and the source command's `args`, `cwd` and `timeout_ms`, and keeps its output for the
	provider's `refresh_interval_ms`, so every nested session, whatever their number, shares one run per interval and
	none runs the user's command. With an interval of 0, which Codex reads as "only after a 401", it runs the command for
	each request. The nested provider is the source's table with CAT's command in place of the user's.
- **A provider with secrets in headers**, `env_http_headers` or an inline value of `http_headers`: a loopback forwarder
	in the request server adds the headers, and the bearer that the provider supplies, to each request that it passes on to
	the provider's own `base_url`. The nested provider's `base_url` names the forwarder, its secret headers are dropped,
	and its bearer is a token that the forwarder issues for that session alone, through the key file, valid until the
	session ends, which the forwarder checks on every request. The forwarder serves the sessions of its own server and
	listens on the loopback interface only (P34). The earlier refusal of header secrets ends.
- **A ChatGPT sign-in in `auth.json`** (the file store, `cli_auth_credentials_store` `file`, or `auto` when no keyring
	entry exists): the server reads the access token from the source `auth.json` read-only at each request, never opens
	it for writing and never serves the refresh token, and keeps nothing between requests, so a token that the top Codex
	has renewed is served at once. The nested provider's `base_url` is `https://chatgpt.com/backend-api/codex` and its
	`http_headers` carry the account ID, which is not a secret (P31). Its class is `subscription`. If the backend
	refuses that route, the forwarder serves it, adding the token and the account ID to requests that it passes on.
- **A ChatGPT sign-in in the operating system's keyring** (`cli_auth_credentials_store` `keyring`, or `auto` when it
	holds an entry): the server reads the entry read-only and serves its access token as for `auth.json`, changes neither
	the item nor its access list, and so leaves every other tool's use of it as it was (P32). On Linux it reads the Secret
	Service item whose service is `Codex Auth` and whose account is `cli|<h>`, `<h>` being the first 16 hexadecimal digits
	of the SHA-256 of the canonical source `CODEX_HOME`, whose value is the whole `auth.json` content (H57). On Windows
	it reads the Windows credential whose service is `codex` and whose account is `secrets|<h>` for the passphrase of the
	age-encrypted file `CODEX_HOME/secrets/codex_auth.age`, which it decrypts (H57). Under `auto` it also checks
	`auth.json`, because Codex falls back to the file. On macOS the item trusts only the signed `codex` binary that
	created it, so the server does not read the Keychain itself: it starts a short-lived process of the user's signed
	`codex`, an app-server that answers `getAuthStatus` with `includeToken` true and `refreshToken` false (H58), which
	reads the Keychain without a prompt, and serves the token that it returns. That process may refresh a token that
	expires within 5 minutes, serialized with the top Codex by Codex's own `auth.json.lock` and its reload before a
	refresh; this is the one accepted exception to "only the top instance refreshes" (user ruling, 2026-11-25, the
	recommended macOS route).
- **A Business or Enterprise access token, or a personal access token**, which Codex takes where it takes an API key:
	the token, served like a key.
- **A provider that signs in through `gateway_oauth` and has a `credential_export` command** (user ruling, 2026-11-26,
	"2. Apply the recommended approach"): served like a provider's own token command. The request server alone runs the
	user's `credential_export` command, with the source home as its home folder, and keeps the token that it prints for
	the provider's `refresh_interval_ms`, or for Codex's default of 300000 when the provider sets none, so every nested
	session shares one run per interval and none runs the user's command. The nested provider is the source's table with
	`gateway_oauth`, and so `credential_export`, dropped and CAT's token command added, so a nested Codex never runs the
	user's command and the session receives only the token, through the login service (P37). The command is run, and its
	files are checked and denied to the session's commands, as a provider's own token command is.
- **A provider that signs in through `gateway_oauth` and has no `credential_export`:** served like the ChatGPT sign-in
	once the store that its sign-in uses is located; until then the launch is refused with status `2`, naming the
	provider and `gateway_oauth`.

CAT chooses among these as Codex does for the user's own run on the source home: the selected provider decides, and for
the built-in `openai` provider the stored login or key that Codex's own order selects, as the order of D162 decides
among Claude's credentials. The source's `model_provider`, `openai_base_url`, `forced_login_method`,
`cli_auth_credentials_store` and selected `[model_providers.<id>]` table are read for that choice, and the nested
`config.toml` copies only what the nested provider above needs and nothing else of the source's `.codex` folder. A
source whose selected login is none of the above, or that holds none, is refused with status `2`, naming the files, the
keyring item and the variables that the runner read. A system or managed configuration layer that sets
`openai_base_url`, `forced_login_method`, `model_provider` or `model_providers` would replace the source home's
credential or host, so the runner refuses that session, naming the layer and the setting.

**Expiry.** Only an open top Codex renews a ChatGPT sign-in: its app-server and its interface refresh on use and, when
the token expires within 5 minutes, before it, and the app-server's model-refresh worker calls for the login every 270
seconds, so a top instance that stays open renews before expiry (H56). The server never refreshes. When the sign-in
it serves has expired and the source holds no newer one, the nested turn fails with a refusal that names the top login
and tells the user to open or sign in to Codex, an infrastructure failure rather than a verdict. A token that has not
expired but that the backend rejects, such as a revoked one, fails the turn with Codex's own 401 error, unchanged, and
CAT adds no mechanism for it (user ruling, 2026-11-29). When the server gets a newer token from the source on the retry
that follows a 401, the turn completes (P33).

A source file holds a secret when it is `auth.json`, the age-encrypted file of the Windows backend, a file that a
provider's token command names, or `config.toml` when the selected provider holds `experimental_bearer_token` or
`http_headers`. The requester's read check applies to each such file that the server reads. A keyring entry is no file,
so that check does not apply to it, and the reach of the keyring is checked instead, as follows.

**Reach of the keyring (user ruling, 2026-11-26: "If the top-level instance can't reach the keyring, then no nested
instance should either.").** The login service serves a login that the operating system's keyring holds only when the
top-level session can itself reach that keyring from its own sandbox. The top-level session is the one that the request
server serves, at the root of the runner chain, whichever session of the chain asks: its own request, or one that a
nested session makes. A launch that would use such a login while the top-level session cannot reach the keyring is
refused with status `2`; the reason names the keyring store (the Linux Secret Service item `Codex Auth`, the macOS
Keychain item of that service or the Windows Credential Manager entry `codex`), says that the top-level session cannot
reach it and why (the setting or denied path that keeps it out), and tells the user to start the top-level session
with that access, to set `cli_auth_credentials_store = "file"` in the source's `config.toml` and sign in again, or to
name another source home with `--home`. Neither the requester nor a nested session is checked on its own reach: a
nested session's policy is narrower than the top-level session's by design (its commands need only their model host),
so its own reach would refuse every nested request, and the ruling bounds nested sessions by the top-level session's.
A login that `auth.json` holds, including the file that `auto` falls back to, is a file and is checked by the
requester's read check, not by this one.

- **Where it runs and what it uses.** In the login service, in the request server, because only the server reads the
	top-level session's sandbox policy and sees every launch of its chain. It uses that policy as the server reads it for
	a launch (the harness's settings files and the process's options, with the earlier readings that bound a child
	intersected), for the session's main thread, and the address of the session bus that the server's own Secret
	Service client uses. It decides once, when the runner opens the login at launch, as a launch's bound is decided; a
	policy that narrows later does not end a session that has started. The policy's new component `allowLocalServices`
	says that the commands may reach the operating system's local services, the session bus on Linux and the Keychain
	on macOS. Each harness's policy reader sets it from its own sandbox, and the intersection of two policies keeps it
	only where both have it, as for `allowLocalBinding`: a session that is not sandboxed has it; a Codex session has
	it when its network access is full, because its Linux sandbox with restricted network denies the socket
	connection and its macOS Seatbelt profile denies `securityd` without network access (H57), so a managed-proxy or
	off network does not; a Claude Code session on Linux has it when `sandbox.network.allowAllUnixSockets` is true, the
	setting that its sandbox refuses in a nested session today; a sandboxed Claude Code session on macOS has it
	whatever its settings say, because no setting is needed: Claude Code's Seatbelt profile allows
	`mach-lookup` of `com.apple.SecurityServer`, and a command in a live Claude Code 2.1.332 sandbox on hosted macOS
	arm64 and x64 looked up a Keychain item by its attributes with status 0, with and without
	`sandbox.network.allowedDomains`, while a write outside the sandbox's folders was denied (P36 (2)); a sandboxed
	session on Windows has it nowhere, and Claude Code has no sandbox there.
- **Linux.** The top-level session reaches the keyring when it is not sandboxed, or when its policy has
	`allowLocalServices` and the bus is a file-system socket (`DBUS_SESSION_BUS_ADDRESS` of the form `unix:path=...`,
	otherwise `$XDG_RUNTIME_DIR/bus`) whose real path its policy does not deny reading. A bus in the abstract namespace
	is unreachable from a sandbox, whose network namespace is its own or whose sockets are filtered; a server that
	finds no bus refuses as it does when the keyring is unavailable.
- **macOS.** The top-level session reaches the Keychain when it is not sandboxed, or when its policy has
	`allowLocalServices`. The server never reads the Keychain itself (the signed `codex` process does), so the check is
	of the top-level session alone.
- **Windows.** The top-level session reaches the Credential Manager when it is not sandboxed. Every Codex Windows sandbox
	implementation, `elevated`, `unelevated` and `mxc`, counts as a sandbox (D192), and no Windows policy reader sets
	`allowLocalServices`, so a Codex session in any of them is taken not to reach it; whether it does is the check of
	P36 (3), which stays deferred to the user's own machine.

The session's Codex receives neither `CODEX_API_KEY` nor
`OPENAI_API_KEY` from the runner's environment, nor the variable that the selected provider's `env_key` names, whose
value reaches it through the key file. The session's model host is the host of the selected provider's `base_url` or of
`openai_base_url`, otherwise `chatgpt.com` for a ChatGPT sign-in and `api.openai.com` for a key. `CAT_HOST_LOGIN` states
`api_key` for a key and `subscription` for a ChatGPT sign-in, and, when the provider or `openai_base_url` names a base
URL that the user's source set, the class that `--gateway-login-class` declares; the base URL that CAT writes for a
ChatGPT sign-in or an API key is not a source setting and needs no declared class. The prompt optimizer reads the class
from `CAT_HOST_LOGIN`. The evidence names the part that the server read, such as `.codex/auth.json`,
`keyring:Codex Auth` or `model_providers.gw`, never a value. The session's denied reads cover the key file, the login
service's socket and the forwarder's token, which its permission profile denies to its commands and file tools; this
replaces the 2026-11-02 ruling that let a session's commands read its own login.

The session's `CODEX_HOME` moves from its isolated home to that home's `.codex` folder, where Codex looks when
`CODEX_HOME` is unset and which matches a Claude session's `.claude` folder (user ruling, 2026-11-23). The session's
commands get the same `CODEX_HOME`, and their home folder stays the isolated home. A resume of a session whose Codex
files are in the earlier layout first moves them into `.codex`, so the thread, its rollouts and its configuration
continue there.

**No reasoning (user ruling, 2026-10-30):** `--effort none` selects no reasoning, for every model, in both runner
launchers, and the runner passes it as the harness's explicit setting for it, never leaving the effort unset (D120):

- **Claude:** the runner starts Claude Code with `--thinking disabled` and no `--effort`. Claude Code 2.1.312's
	`--effort` accepts only `low`, `medium`, `high`, `xhigh` and `max`; `claude --effort none` warns "Unknown --effort
	value 'none' — ignoring it and using the default effort", so `none` cannot pass through. Its `--thinking` option
	(`enabled`, `adaptive` or `disabled`, not listed by `--help`) turns extended thinking off. Claude Code gives a model
	whose catalog entry has no effort capability no effort at all, and caps the effort of a model that keeps effort
	without thinking at `high`. A model whose catalog marks it as rejecting disabled thinking (in 2.1.312: the 5.5
	models and Fable) runs with adaptive thinking instead, which Claude Code decides, not CAT.
- **Codex:** the runner sends `"effort":"none"` in each `turn/start`. codex-cli 0.160.0's reasoning effort type has
	the variant `None`, written `none`, beside `minimal` through `ultra`; the app-server passes a turn's effort to the
	model request without checking it against the model's listed levels. `codex debug models` lists no model without
	reasoning levels and none that lists `none`, so a model that does not accept `none` fails its first turn with the
	model service's error rather than running at a default.

**Agent profile (user ruling, 2026-10-30):** `--agent <name>` selects a CAT agent definition by name from the runner's
artifact, which supplies the session's model and effort, in the Claude runner's bridge and the Codex runner's `serve`
and `run`. A launch that names `--agent` together with `--model` or `--effort` is refused, and so is an agent definition
that does not name both a model and an effort. Inside a nested session, a session request cannot name `--agent`.
`claude-runner --resolve-profile --artifact <path> --agent <name>` prints the agent's model and effort. User ruling,
2026-11-13: an agent that launches a runner always passes `--model` and `--effort` itself, never an agent name in their
place, because a name such as `cat-optimize-xhigh` bundles a role and a tier. The request server refuses a launch
outside a nested session that names `--agent` without `--model` and `--effort`, and the runner rule does not offer
`--agent`.

**Remote-runner testing (user rulings, 2026-10-27):** the plugin's common rules include
`rules/include/common/remote-runner-testing.md`, which the default rules load lazily, beside the CI-debugging route,
when an agent runs a CI or hosted workflow on a remote runner to test changed commands that the workflow runs there. It
requires an authenticated Upterm session to the worker, verified by a command's effect in the job's workspace, before
the changed commands run; a session that opens only after a failure does not count. Failures are diagnosed and retried
on the same retained worker through the incremental build-workflow rule, the original failure stays apart from the
retry, and the agent ends the session itself and observes the worker's cleanup. User request (2026-11-03), adopting
the generic parts of a project's remote-runner SSH rule: the idle limit is 10 minutes unless the task states another or
the integration cannot be set below a longer one; before dispatch the agent records every limit that can end the worker
(join deadline, idle limit, job timeout, provider lifetime) as absolute times, claims the worker as soon as its details
are published, and keeps a foreground keepalive whenever the shell would wait at its prompt; it waits only for remote
commands that are still needed, checks their progress within minutes, and ends a stalled command's process tree from
inside the session, never by cancelling the job or killing the client; and it releases the worker as soon as nothing
needs it. After `exit` it may cancel remaining steps whose results nobody needs, reporting a deliberate shutdown whose
cleanup was not observed. Reading workflow files and running the
changed commands locally load neither the rule nor the skill. Both harnesses' plugins hold the `remote-runner-session`
skill, thin wrappers over one shared body, whose procedure the rule names. The skill is provider neutral: it states
what any runner provider's integration must supply (a worker kept past the changed commands, a readiness signal or
execution through the connected shell, connection details readable while the worker runs, a public-key input that
becomes the only authorized key, a pinned relay authority, and cleanup ordered after the remote wait) and has the agent
inspect and repair the project's own integration before the remote test, with no per-provider reference files. Its
procedure keeps the Upterm lessons that do not depend on the provider: waiting for the prompt, terminal sequences in
Windows prompts, acknowledged short lines with a hash check for file transfers, and Upterm's key-refusal wording. The
rule and the skill carry organic regression scenarios now; their certification runs later with the other
certifications (D111).

**Session transcripts (user rulings, 2026-10-23, 2026-11-19):** every nested session's harness keeps its session,
transcript included, in the nested session's isolated home, which never leaves its slot and is deleted with the nested
session: a session's launchers read its sandbox policy from its transcript, and a resume continues an interrupted nested
session from it ("Resuming a nested session" below). A transcript reaches the artifacts of the nested session's results
copy only when the caller passes `--session-transcripts`. With it, the runner reports each session's transcript path in
a `session_transcript` record once the session starts, so a caller can read it while the session lasts, and at the end
of the nested session copies every native transcript of the session, subagents' included, into its
`artifacts/session-transcripts/` and lists them in the receipt. The optimizer passes the option for its trials, whose
records read what a model received from those copies (D97).

**Trial limits (user rulings, 2026-10-23):** the commands that a session runs have the same limits in both harnesses,
and one harness-neutral definition that both runners apply sets them, so a limit cannot hold in one harness and not the
other. A session's commands run with the nested session's isolated home as their home directory and cannot read any
harness's login or configuration files, in the nested session's home or the user's, any nested session under the results
folder except their own, or a file of the source home that holds their session's credential (user ruling, 2026-11-23).
This includes the copies of login files that the runner puts in the nested session's home, which replaces, for those
copies, the ruling that let a harness that the session starts from a command read the session's own login (user ruling,
2026-11-02: "Allow session's own login"): every child session starts through a session request, so no command starts a
harness that needs it (D162, D163). No session's commands receive a harness credential in their environment. Codex
excludes the credential variables, and those that the session's model provider names, from its commands' environment,
and a Claude session's Claude process holds no credential variable: its token reaches Claude Code through a key file
that its `apiKeyHelper` reads and its commands are denied (D162, D170). A child is otherwise trusted with what its
parent has and is kept only from what could let it cheat during prompt optimization (user ruling, 2026-11-02). The
user's harness directories stay readable otherwise, because a session's installed plugins link to files there. These
limits hold for the commands of a session that runs in a sandbox, which every session whose parent has one does; a
session whose parent has no sandbox runs without one, on every platform, and its commands are not held to them ("Same
sandbox as the parent" below, D192). A session that needs another session requests one instead of starting a harness
directly (D98).

No one can answer a nested session's approval prompt, so a session's own commands run without one. The Claude runner
allows Bash for sessions offered commands or writing tools, requires, for a session whose parent has a sandbox, a
sandbox that forbids unsandboxed commands (a session whose parent has none gets the sandbox off, D192), and
grants edits inside the project by rule, so neither depends on Claude Code's own `sandbox.autoAllowBashIfSandboxed` or
its `acceptEdits` mode. Claude judges are the read-only exception described in [§6.4](#64-judge). The runner never sets
Claude Code's `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB` (Q27, D170), so Claude Code passes its configuration directory's
variable to the commands and hooks that it starts (H43). Claude Code 2.1.323 mounts the project's `.git/worktrees`
read-only in its sandbox whether or not that mode is set, and over any write grant, so the runner grants no write there
and a session's commands cannot register a worktree; the prompt optimizer's registration operations are served outside
the sandbox instead ([§4.2](#42-fork-and-optimization-worktree), D148). The user's deny and ask rules still apply first.
Claude Code applies its sandbox only while the paths it denies fit on one command line; past that it asks for approval
of every command that is not read-only. The runner therefore refuses a session whose denied and asked paths total more
than 1,500,000 bytes, rather than start one whose commands would wait for an approval no one can give.

A nested harness receives the parent's proxy variables (`HTTP_PROXY`, `HTTPS_PROXY`, `ALL_PROXY` and `NO_PROXY`, in
upper and lower case). When every proxy that the parent names is on a loopback address, as the proxy of Claude Code's
command sandbox is, the child's `NO_PROXY` leaves out its loopback entries, so the child reaches services on this
machine's loopback, such as an API gateway or a load balancer, through that proxy: a sandboxed command cannot connect
to them directly. A remote proxy cannot reach this machine's loopback, so with one, or with none, `NO_PROXY` is copied
unchanged (user ruling, 2026-11-02).

A nested session starts subagents the way its parent does (D125). A nested Codex session gets the parent
configuration's `multi_agent` and `multi_agent_v2` features, its `[agents]` limits and the agent roles whose
configuration file it can read; when a Codex thread starts the runner, the multi-agent version and mode that the thread
last recorded apply over them, so a proactive parent has a proactive child. A nested Claude session gets the parent's
Claude Code variables that decide whether and how a session starts subagents, such as how many run at once, how deeply
they nest, which model and effort they use and which built-in agents are offered, from the parent's process or, when
absent there, its settings file's `env`.

**Same sandbox as the parent (D192; user rulings, 2026-11-27):** every session that CAT starts gets the same type of
sandbox as its parent, the harness session whose request or launch starts it, on every platform. The type is whether a
sandbox confines the parent's commands and, where the harness has more than one sandbox on the platform, which one; the
child's policy within that type is still the intersection of the parent's policy and the child's needs.

- **Claude Code.** The sandbox is on for the child when the parent's policy reader finds it in effect for the parent
  (`sandbox.enabled` as the settings layers resolve it) and off otherwise. Claude Code has no sandbox on native Windows,
  so there a Claude Code parent counts as having none whatever its settings say.
- **Codex.** The sandbox is on when the parent's sandbox mode or permission profile confines its commands, and off for
  `danger-full-access`, the bypass flag, or no mode and no profile. On native Windows the child also gets the parent's
  Windows selection: the `[windows] sandbox`, `[windows] allow_mxc` and `features.prefer_mxc` that win for the
  parent's launch, its `-c` overrides and profile included, are written into the child's configuration, so that Codex
  resolves the child's implementation from the same inputs under the same machine-wide layers and requirements.
- **Another harness.** A child in the other harness gets that harness's sandbox when the parent's is on, and none when
  it is off. A child whose harness has no sandbox on the platform while its parent has one, which is a Claude Code child
  of a sandboxed Codex session on native Windows, is refused with the reason (user ruling, 2026-11-28, `plan.md` Q34),
  because a child without a sandbox would reach further than its parent.
- **No sandbox.** A child whose parent has no sandbox runs with its harness's sandbox off: Claude Code with
  `sandbox.enabled` false and Bash allowed by a permission rule, Codex with `danger-full-access`. Its commands are not
  confined, so the limits that only the sandbox enforces, such as the denied reads of its key file, its login copies
  and the login service's token, do not hold for them; they reach no more than the parent's commands already reach.
  Claude Code's permission rules still govern its file tools.

The runners refuse no platform and no parent for lack of a sandbox: the request server and the runner launchers of both
harnesses start sessions on Linux, macOS and native Windows. The refusals that keep a child in its parent's type stay:
the checks of "Sandbox start" below for a child whose sandbox is on, the limit on denied and asked paths, and the
refusal of a Codex child on Windows whose configuration selects no implementation and lists none (D189).

Only the prompt optimizer requires a sandbox, on every platform. Before `start` or `continue` admits a trial, it fails
fast, with the refused-command status and nothing changed, when the session that runs it has no sandbox in effect, as
the request server's reading of that session's policy says, or when that session is a Claude Code session whose sandbox
failed to start: its transcript, which the server already reads to identify it, holds in a Bash result the report of
H47 ("Sandbox is enabled but failed to initialize" or "Sandbox is required but failed to initialize"). The message
names the cause and the fix:

- no sandbox: prompt optimization runs every trial in the same type of sandbox as the session, so that a trial cannot
  read the held-out test cases or change files outside its workspace; it names the setting that turns the harness's
  sandbox on (Claude Code's `sandbox.enabled`; for Codex a sandbox mode other than `danger-full-access`, or a permission
  profile) and says to start a new session with it;
- Claude Code on native Windows: Claude Code has no sandbox there; run Claude Code and CAT inside WSL2, or run the
  optimization from Codex;
- a sandbox that failed to start: it quotes the report, says that Claude Code keeps the sandbox off for the rest of that
  session, and says to fix the cause and start a new session.

The request server also refuses each trial launch that the optimizer requests while the parent has no sandbox, so a
parent that loses its sandbox during a campaign stops its trials with the same message. The optimizer's check of the
trial harness stays: it refuses Claude Code trials on native Windows, where Claude Code cannot give them a sandbox.

On native Windows every Codex sandbox implementation, `elevated`, `unelevated` and `mxc`, counts as a sandbox in every
reader: the policy reader reads the session's policy as on Linux and bounds its children by it, the `PATH` checks report
its grants, and it is taken not to reach the Credential Manager. Their known weaknesses are accepted limitations that
CAT documents and does not refuse (D192 (e) lists them with their evidence); when Codex refuses a child or its commands
under one of them, CAT shows Codex's reason and changes no policy to suit it, with one exception: `unelevated` cannot
deny reads, so a child under it gets no denied reads and its commands can read its own credential files (D192 (g),
Q35). Under `elevated`, a child's commands fail with error 267 when its parent's grant covers its slot, which the nested session's layout and its sibling-only denials prevent (D193, D194). CAT recommends `mxc`: `docs/security-model.md`
lists each implementation's weaknesses, with links to primary references where they exist, and recommends it;
`docs/installation.md` links there; and on native Windows, when the implementation in effect is not `mxc` or CAT cannot
tell which it is, the install's message and the `sandbox-status` skill's report (not the session-start hook, which runs no sandbox-related check, D201) recommend `mxc`, name the setting
`[windows] sandbox = "mxc"` and the Windows builds that run it, and continue. CAT never chooses `mxc` or `features.prefer_mxc` itself, and a
child's configuration carries the parent's own selection (D192 (a); user ruling, 2026-11-29).

**Sandbox start (D169; user ruling on Q27 in `plan.md` WI-164, 2026-11-23):** no command of a nested Claude session
whose parent has a sandbox runs outside its sandbox, apart from the window described below. When Claude Code 2.1.330 cannot start its command
sandbox, it reports the failure as the result of the session's first Bash call and runs every later call without the
sandbox, despite `allowUnsandboxedCommands: false` (H47). The runner keeps the commands in with two checks, each of
which runs once per launch and never once per command, so no wrapper or hook runs before each command:

1. **Before Claude Code starts**, on Linux, WSL2 included, and on macOS, the runner checks the causes that stop the
   sandbox's start deterministically (H48). A failed check refuses the launch before the runner creates or resumes the
   nested session, so no Claude process starts and no model call is made, with a message that names the check, the
   value it found and the fix. On Linux the checks are: the Claude process's temporary folder is at most 72 bytes long,
   because the bridge sockets `<folder>/claude-http-<16 hex digits>.sock` and `claude-socks-<16 hex digits>.sock` must
   fit Linux's 108-byte socket path limit with its terminating zero byte; `bwrap`, or the file that a settings file's
   `sandbox.bwrapPath` names, is executable, and `socat` is in a directory of the Claude process's `PATH`;
   `bwrap --unshare-user --dev-bind / / true` succeeds, so unprivileged user namespaces work; and the temporary folder
   is a directory in which the runner can create a file. On macOS they are: `/usr/bin/sandbox-exec` exists and
   `/usr/bin/sandbox-exec -p '(version 1)(allow default)' /usr/bin/true` succeeds, and the temporary folder is at most
   68 bytes long, which fits the same socket names under macOS's 104-byte limit; that the macOS sandbox uses those
   names is assumed, since macOS was neither read nor probed (H48). The `sandbox-exec` run shows only that Seatbelt
   applies a profile where the runner runs, not that a command runs confined: the same call also exits 0 inside a
   permissive outer `sandbox-exec` sandbox (H50).
2. **At the session's first Bash result**, the runner reads Claude Code's own report that its sandbox failed to start,
   once. On the report it stops the Claude process at once, and the turn is an infrastructure failure whose reason
   quotes the report and says whether a Bash result followed it, never a pass or fail outcome. This check covers the
   causes that the first one cannot see: the bridge waits only about 600 ms for its sockets, so a slow or cold machine
   can fail the start although every pre-launch check passed, and Claude Code's own start logic, such as an AppArmor
   probe and the sandbox-runtime version that it bundles, is not public (H48).

The temporary folder is `/tmp`: on Linux and macOS the runner gives the Claude process no `TMPDIR`, `TMP` or `TEMP`, so
the sockets lie in `/tmp`, at most 39 bytes long, whatever the runner's own `TMPDIR` is. `CLAUDE_CODE_TMPDIR`, which
names the nested session's `claude` folder, holds the commands' temporary files, not the sockets. Whether Claude Code
applies a project or managed settings file's `env` before it starts its sandbox is unverified, so the length check also
takes a `TMPDIR` that such an `env` sets as the temporary folder. Claude judges, which run without a sandbox and have no
command tool, are not affected, and neither is a session whose parent has no sandbox, such as every Claude Code session
that CAT starts on native Windows, because it runs without one (D192).

A window remains: Bash calls that the model issues in the same assistant message as the call that receives the report
can run outside the sandbox before the runner, which reads the report from the stream, stops the Claude process. No
check that runs once per session closes it, so it is a known limitation. It opens only for a cause that the pre-launch
checks cannot see, and its commands run with the user's permissions, without the sandbox's file and network limits; the
failure reason tells the user whether one ran. P28 measures it. Setting `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` for every
session, which makes Claude Code refuse those calls, was rejected (Q27): it also strips credential-shaped variables,
`SSH_AUTH_SOCK`, Git and tool settings and file access from every command (H48), so a child would not get what its
parent has.

**Requested sessions (user rulings, 2026-10-23):** a caller that passes `--session-requests <count>` lets the session
request up to that many sessions over its life; the default, `0`, allows none, and the optimizer allows none in its
trials. The session requests one by running the `request-session` launcher that the runner names in its environment,
with the harness, a project directory, one or more prompt files or `--conversation <folder>`, a model and an effort and,
optionally, plugins and `--session-transcripts`. It exits `0` when the session completed, `2` when CAT refused the
request, `3` when its wait ended first, and `1` otherwise; the launcher refuses a request without a model or an effort,
and the runner refuses such a request before it starts anything (D119). Every input and result passes as a file path,
never as content: the launcher, which runs as one of the session's own commands and therefore inside its sandbox, packs
the request and its inputs into one archive file in the nested session's `requests` directory, the one directory outside
its project and home that the session may write. The runner answers in the nested session's `responses` directory, which
the session may read but not write, so a link that the session plants cannot redirect the runner's writes: a response
file that names copies, beside it, of the requested session's transcript, receipt and native transcripts, since the
requesting session cannot read other nested sessions. The runner, which runs outside the session's sandbox with the
user's permissions, opens no path that the session chose: it opens only the archive, without following a link and
refusing a file with more than one hard link, and unpacks it into a directory of its own, refusing absolute and parent
paths, a link outside the project, a link whose target leaves the project, an entry that passes through a link and
anything beyond its size bounds. It creates the project's links only after every file and directory, and creates a link to a target outside the project
as a link to that real target, with no copy of the target (user ruling, 2026-11-30: "This should be changed to
read-only symbolic links if possible."). It refuses a link whose target is missing, or that the requesting session's
sandbox does not let it read, because an archive may name any target, and starts the requested session with
`--read-only-links`, so that the requested session's runner keeps the project's link as it keeps any outside link, which
a sandboxed session reads and cannot write. An archive therefore holds only what the session's sandbox let it read, on every
platform. The archive spells every separator of a link's target as a slash, and the sender and the receiver run on the same
host, so the target of a link to a real target is the host's own absolute path: a path that begins with `/` on a POSIX
host and one that begins with a drive letter, a colon and a slash, or with two slashes and a server name, on Windows. The
receiver refuses a target that holds a backslash, and an absolute or drive-qualified target of another platform. The launcher leaves out of each tree the placeholders through which a sandbox hides a file, entries that are
the null device itself, packs a project link whose target stays inside the project as a link and any other project link
as a link to its real target, refuses a link whose target is missing or that the sandbox does not let it read, and
refuses a link elsewhere or any other special file, so a session may request a session over its own project (user
ruling, 2026-10-25). The runner validates the request and starts the session through that harness's runner launcher,
resolved as the runner rule resolves it, with the requesting session's results folder and denied reads, and with no
requested sessions of its own unless the caller passed `--request-depth <levels>`: each level below may then request as
many sessions as its parent, one level less deep, and each level's runner starts its own requested sessions outside its
session's sandbox (D107). The requesting session's results folder is denied to the requested session except the
requesting session's installed CAT plugin, which stays readable and executable but not writable, so the requested
session can run a contract tool that its request names by absolute path there; the exemption lists the folder's entries
when the requested session starts. On Linux, where Codex hides a denied file by mounting over it and a file that CAT
replaces during the mount fails the start, the requested session is denied the folder as one path instead and CAT's own
outer bubblewrap gives the plugin back read-only; macOS and Windows keep the listing (user ruling, 2026-11-25). A requested session therefore has at most the permissions of the session that
requested it, and no credential reaches a command beyond those its harness's limits allow. A requested session needs a
few writes outside its session folder (its dependency caches) and hosts (its model's host); when the requesting
session's sandbox does not allow all of them, the launcher does not start a session with less than it needs: it answers
the request `refused` before any harness starts, with one message that lists every missing write and host and, for the
requesting session's harness, the settings entry that grants each (Claude Code: `sandbox.filesystem.allowWrite` and
`sandbox.network.allowedDomains`; Codex: the permission profile's filesystem and network domain entries), and says to
start a new session, because a running session keeps the policy it started with. A write inside a path that the
requesting session's sandbox denies is listed with that denial, which the user removes, since allowing the folder would
not help. The session folder stays allowed, and read denials only narrow the requested session (user ruling,
2026-11-06). A caller that knows its task needs more, such as a package registry's host or a cache outside the project,
names a JSON file with `--extra-permissions <file>` on either runner launcher or on `request-session`:
`{"format_version": 1, "writes": ["<absolute path>"], "hosts": ["<host name>"]}`, where either list may be left out and
no other field is allowed. It rejects a relative path and a `*` host pattern, as the child's own needs do. The writes
and hosts join the requested session's needs on every path that starts it (through the session's request server and
through a nested session's broker), so the same rule applies: the session gets them when the requesting session's
sandbox allows them and otherwise is refused, with each one named and the settings entry that grants it. A caller that
names no file requests nothing extra; the file's contents travel inside the request, so the runner never opens a path
that the requesting session chose (user ruling, 2026-11-06: a file that describes what the child needs, optional). It
takes its own slot of its harness's shared capacity and honours its hold, but waits at most 10 minutes for a slot,
because the requesting session keeps its own slot while it waits; a request that times out fails with the reason
`capacity`. Ending the nested session or interrupting its turn stops the requested sessions that still run. Before each
completed turn's record, a session that the optimizer requests through its nested session's runner leaves its `project`
and `initial-project` in the response directory's `turn-copy`, and the optimizer copies them into its results folder
before it reads that record, so a follow-up checks the files that the session has written so far, as it does in a direct
session. A launcher streams a requested conversation as `turn` records that hold only a prompt, and `interrupt` and
`complete` records that hold only their type. Requested sessions lie in groups of 100 under the requesting nested
session, so that a session's sandbox denies its sibling sessions with about twice the square root of their number in
paths. The receipt lists each requested session, its session folder and its evidence. The runner adds nothing to a
session's instructions: a session learns how to request one from CAT's lazy-loaded harness-runners rule, the launcher's
path from `CAT_REQUEST_SESSION` and the nested session's limits from `limits.json`, and a request the nested session
does not allow is refused with status 2 (D138).

**Runner launches inside a nested session (user rulings, 2026-10-25):** when `--session-requests` allows any, a session
may also request a session by running either runner launcher, as it would outside a nested session. The session's
command environment names the request-session launcher, beside which both runner launchers lie, and, for Claude, the
runner grants exactly those commands. The launcher sees the nested session's requests directory in its environment,
starts no harness, and packs the launch as a session request with the launch's turns as prompt files; it waits for the
response, writes the requested session's transcript to `--output` or standard output and its receipt to `--receipt`, and
exits `0` when the session completed, `75` when no capacity was free, `2` when CAT refused the launch, and `1`
otherwise. The parent runner chooses the results folder, artifact, harness executable, denied reads and every limit, so
the launcher refuses the options that would choose them and accepts only the project, plugins, model, effort,
`--install-cat`, `--session-transcripts`, `--extra-permissions`, input or `--conversation`, output and receipt. It
requires the model and the effort, as outside a nested session, and refuses a launch without either before it packs a
request (D119). The session's commands stay sandboxed and read no login but the session's own copy. A runner launcher
that a nested session runs starts no harness, because the nested session's runner counts the session's requests against
its limit, passes its denied reads, capacity ceiling and remaining request depth down, keeps each requested session's
evidence under its own session folder and stops the requested sessions when the nested session ends. A launch inside a
nested session whose caller allows no requested sessions is refused with status 2 and starts nothing (D107).

**Session launches outside a nested session (user rulings, 2026-11-08, replacing the session launcher of 2026-11-06):**
a sandboxed command cannot start a session whose harness sandboxes it: macOS refuses to apply a sandbox inside a
sandbox, and hosted Linux runners restrict the nested user namespaces that the harness sandboxes need. Every child
session therefore starts the same way, inside a nested session or not: the command that wants it packs a session request
inside its own sandbox and a runner outside that sandbox serves it (user ruling, 2026-11-08: "i prefer using a single
way to create child sessions, not two"). Inside a nested session that runner is the nested session's runner (above).
Outside a nested session it is the session's request server: a program in each plugin, `bin/request-server`, which the
session's agent starts in the background before its first launch, and which runs outside the session's sandbox through a
sandbox exception that `install` adds to each harness and reports with its other settings entries, with the effect "Runs
outside the sandbox"; `uninstall` removes it. The entry names the request server by its absolute path, and the server
refuses every argument:

- **Claude Code:** a `sandbox.excludedCommands` entry `<request-server>` and a `permissions.allow` entry
  `Bash(<request-server>)`, so that the command leaves the sandbox and runs without a prompt.
- **Codex:** `prefix_rule(pattern = ["<request-server>"], decision = "allow")` in the installer's rules file.

The other exception is Codex's `prompt-optimizer` launcher, so that a background campaign run can outlive its tool call
and queue its exit notice ([§3.7](#37-process-model), D142): `prefix_rule(pattern = ["<prompt-optimizer>"], decision =
"allow")` in the same rules file, reported with the same effect. Unlike the request server it takes arguments, so it
validates every argument and environment variable as untrusted input, as D133 requires of the launchers. Claude Code's
`prompt-optimizer` has no exception, because Claude's exit notice needs none. No runner launcher and no other CAT command
has an exception: each runs inside the session's sandbox.

Claude Code matches the entry after it drops some `env` prefixes from the command (observed 2026-11-09 on Claude Code's
sandbox): a bare `env` in front of the request server, and `env -u <name>` in front of it, leave the sandbox, while a
variable assignment, `env <name>=<value>`, `env -C <folder>`, a second command and a relative path stay inside it and
the server refuses with its explanation, and `env -i` leaves the server no session to identify, so it refuses. A bare
`env` passes no assignment or option, so the server runs the same executable with the same environment, and
`env -u` only removes variables, which adds no code; both are accepted (D135). The server does not try to detect `env`, because `env` replaces itself with the server and leaves no wrapper
process to identify.

**The newer of the two versions runs an update (user ruling, 2026-11-30; D209).** An installer that runs from a version
folder of the harness, and whose install would have the harness register a version, runs none of the update's steps
itself. Under the harness lock it resolves the requested tag, verifies the release's signed manifest and its approval,
and refuses the latest release when it is older than the active one and a release without a plugin for the harness and
platform. It then places a copy of the newer of the two installers, with its Java runtime, in a new folder in the
`installers` folder of the harness's installer state in CAT's plugin data, which no harness command deletes, and holds
an exclusive lock on a `lock` file in that folder until it has deleted the copy. On an upgrade, and for another build
of the active release, the copy is the incoming plugin: the installer downloads the plugin archive, checks it against
the signed manifest, extracts and validates it as every install does, keeps the release for reuse, and moves the
extracted plugin into the copy's folder, so that no code of the release runs before its signature and checksum are
verified. On a downgrade the copy is the active version's folder, because the installed version knows the data format
that the downgrade leaves; that copy downloads and verifies the older release itself. Before it places the copy, the
installer deletes every other folder in `installers` whose lock it can take, which only an installer that stopped
before it deleted its own copy leaves; the operating system releases the lock of a process however it ends, so a copy
that a running installer still uses is never deleted. It then releases the harness lock, runs the copy's installer
launcher by its absolute path with its own standard input, output and error and its environment, waits for it without
a time limit, deletes the copy and exits with the copy's status. The copy runs every step under the harness lock that
it takes itself: delivery, registration, companion files, data migrations, startup-cache training, settings entries and
the approval of CAT's hooks. It asks the user what the update needs to ask, and its report is the update's one result
(D210). The installer passes its own warnings, such as that it used the kept copy of a release because the release
source could not be reached, or that it replaced a harness program that is gone, as a JSON array in the environment
variable `CAT_INSTALLER_WARNINGS`, and the copy lists them before its own warnings; an installer does not pass either
variable to an installer that it runs to rewrite the entries. The copy's runtime lies outside every folder that a harness manages, so a
harness that deletes the replaced version's folder while it registers the new one, as Codex does, leaves the runtime
that runs the remaining steps intact; Claude Code, which keeps that folder, takes the same path, so that one path runs
every update. On an upgrade the copy runs the install that the CAT entry command runs in an extracted plugin archive,
`install --harness <harness>`, always with `--home <home>`, and with `--json` and `--create-profile` when the update had
them: it installs its own version under the installation's policy, and every build with version folders accepts that
command. On a downgrade the copy also gets the older release's tag: an installer outside every version folder installs a
named release when its own build is the harness's active build, and otherwise refuses as before. The environment
variable `CAT_INSTALLER_STARTED_FROM` names the version folder of the installer that waits for the copy: the copy keeps
that folder as the running installer's, so a version folder that the update would replace while that installer runs from
it is refused as before, and a change that the user withholds names that installer's launcher with `--create-profile`
and the release's tag as the command that repeats the update with the permission. When the copy's run ends, the
installer deletes the copy, retrying on Windows while the exited process's files are still in use; a copy that it cannot
delete is named on standard error, after the copy's report, as a warning block, and deleted by the next update. An install that finds its build active registers
nothing and runs in place.

An update ends with the settings entries of the version it installs, not those of the installer that ran it (user
ruling, 2026-11-08). On an upgrade the copy that runs the update is the installed version and writes them. After a
downgrade, the copy releases the harness lock and runs the installed version's installer once, from the copy's runtime,
by its absolute path, with the same `install` arguments except that the tag is always the tag of the release it
installed, never `latest` or none, so that a release published in between cannot make it update again. That run asks no
question: what the update decided, such as a declined optional change, stands, and nothing the update already settled is
offered again. That run finds its version active and rewrites every settings entry with its own code, and the update
reports one result for the whole operation, not one for each installer (D210). When that run fails, the update
reports the failure and names, as its next command, the command that writes the new entries: the installed version's
installer with the same arguments. No code of a release runs before an installer has
verified the release's signed manifest and the checksum of its plugin archive. A release from before D209 still runs
every step itself and then runs the installed version's installer from its version folder; where Codex deleted its
folder, a release with D207 leaves the data migrations and a `pending-training` marker to that run. The installer of the
installed version therefore still runs the data migrations that are pending, trains the startup cache and deletes the
marker when the marker exists, and asks for the approval of CAT's hooks, whenever it finds its version active.

**What the installer prints (user ruling, 2026-11-30; D210).** A person who runs `install`, `update`, `repair` or
`uninstall`, for Codex or for Claude Code, sees at a glance whether the operation passed, had a warning or failed. The
installer's result is a typed value that holds the status, the verb of the operation (Installed, Updated, Repaired,
Uninstalled, Up to date), the subject (CAT for the harness's product, with its version, or both versions of an update
as `<previous> → <new>`), the notices that need no action, the warnings, the errors and the next step, and one
renderer turns it into text, so that no message writes its own status prefix. The report opens with the status line,
whose symbol is a green check mark (`✅`) for a pass and a red cross (`❌`) for a failure. A warning never shares the
status line: each warning is a block of its own below it, opened by the warning sign (`⚠️`), so that a person does not
read the sentence beside the status as the warning. Notices come as plain lines between the status line and the next
step; the entries that an install changed follow them; the last line is `Next: <what the person does>`, such as
`Next: restart Codex.`, and a failure's last line names the command that completes the work when the installer knows
one. A sentence that tells the user what to expect is a notice, so the prompt that Codex shows for the review of CAT's hooks (D211) is one; a sentence that tells the user that something did not work, such as CAT not being able to ask Codex for the hashes of its hooks, is a warning. A failure lists each error as a bullet below its status line. The exit status is 0 for a pass, with or without
warnings, and the result's own nonzero status for a failure. The `--json` result keeps its `message` and gains the
`notices` and `warnings` lists and, when the installer knows the command that completes the work, `next_command`; the
update and uninstall skills relay all of them. An update whose installed version's installer runs afterwards prints one
status line: the first installer's, with the notices and warnings of the second added; when the second fails, the
report is one failure whose status line says which CAT version is installed (D213) and whose last line is the command that completes the installation. On Windows the installer's
PowerShell launcher sets the console's output code page to UTF-8 for the run and restores it, because the JVM writes
UTF-8 (`-Dstdout.encoding=UTF-8`) and a console shows the symbols intact only with that code page; redirected output is
bytes and needs nothing.

**What a failed install or update leaves installed (user rulings, 2026-12-01; D213).** The failure line of an `install`, `update` or `repair` that knows which harness installation it changes ends by saying which CAT version the harness has after the failure: `CAT <version> is still installed.` when the harness has the version that it had before, `No CAT version is installed.` when it has none, and `CAT <version> is installed, but its installation is incomplete.` when the install registered its version before a later step failed. The installer reads that version back from the harness rather than taking it from the step that failed, and says nothing about it when it cannot read the harness or does not yet know the installation (a usage error, a refusal before the harness's policy is read, a first install into a home that does not exist). The `--json` result of such a failure carries `installed`, `version` (the version that the harness has, empty when none) and `previous_version` (the version before the install). CAT never uninstalls the earlier version before it installs the new one: a failure before or at registration leaves the earlier version registered, with its folder, data and entries unchanged, so it keeps working; a failure after registration (companion files, data migrations, training, settings entries, the approval of CAT's hooks) leaves the new version registered and incomplete, the data migrated up to the last migration that completed, and the earlier version no longer registered (Codex deleted its folder when it registered the new one; Claude Code keeps it only for retention), and the failure's next command runs the install again (D207, D131). An update whose installed version's installer is from a release that lists no `notices` or `warnings` apart from its `message` keeps that installer's notes: the sentences after the first sentence of its message become one notice of the combined result, because that format does not say which of them are warnings.

**CAT's Codex hooks after install, update and repair (user rulings, 2026-11-26 and 2026-11-30; D180, D211).** Codex runs
a plugin's hook only while the hook's `[hooks.state."<key>"]` table in `config.toml` trusts it, and Codex 0.172.0 keeps
two hashes there: `trusted_hash`, the hook declaration hash, and `trusted_content_hash`, a hash of the plugin's
installed content (H59). CAT trusts only what the user trusted: it writes no trust for a hook that the user has not
reviewed in Codex, and carries forward the trust that the user gave an installed hook (D211). A hook's key is Codex's own
identity of it, `<plugin>:<hooks file>:<event>:<group>:<handler>`, such as
`cat@cat:hooks/hooks.json:session_start:0:0`; it holds no version folder, so the same hook of two versions has the same
key and the same table (H59).

- **First install.** No table of CAT's hook exists, so `install` writes none, and Codex asks the user to review the
	hooks the first time that it would run them.
- **Update and repair.** For each hook of the version being installed whose table holds a `trusted_hash`, `install`
	replaces that hash with the declaration hash of the new version, even though the hashes differ: the user trusted the
	hook, and CAT keeps that trust across its versions. It writes nothing for a hook whose table is absent: a hook that the
	user did not trust, and a hook that the new version adds, which Codex asks the user to review. It changes only the
	`trusted_hash` line of an existing table, never `enabled` or any other line, so a hook that the user disabled stays
	disabled.
- **Installations from before D211** hold trust that CAT wrote at install time, which the user may never have reviewed.
	CAT cannot tell it from a review, because a review writes the same `trusted_hash` and CAT keeps no record of reviews.
	CAT therefore treats every `trusted_hash` that it finds as the user's (D211).

After registration and the settings entries, on install, update and repair, `install` asks Codex for the hashes of the
hooks that it carried trust for: it starts `codex app-server` through the recorded harness program, initializes it with
the experimental API, and calls `hooks/list` for the version folder, whose `currentHash` of each hook is
`<declaration hash>/<content hash>`. It writes the content hash as `trusted_content_hash`, when the table holds another or
none, for each hook that meets every condition:

- its `pluginId` is `cat@cat` and its `source` is `plugin`;
- its `sourcePath` lies inside the version folder being installed;
- its key names a hook of the version; and
- its listed declaration hash equals the one in its table.

It writes nothing for another plugin's hook, a project or user hook, a hook of another version folder, or a hook whose
declaration hash differs, and asks Codex nothing when no hook of the version has a table. Codex's app-server has no method
that trusts a hook, and its generic configuration writes would bypass the checks with which CAT edits `config.toml`, so
the edit is CAT's own: only that line of the hook's table changes, every other byte of the file stays as it was, and the
file is replaced atomically.

Messages follow the ruling. An install that carried the trust of every hook says nothing about it, and nothing about a
recorded content hash (D208). When a hook has no table, which is every hook of a first install and a hook that a release
adds, one short sentence says that Codex will ask the user to review those hooks before it runs them, and names them by the
event in their keys. When Codex cannot be started, does not answer within one minute, refuses the request, or does not
list a hook that has a table as `config.toml` trusts it, the install still succeeds and the message says that Codex may
ask the user to review CAT's hooks, and why. Codex deletes the version folder that an update replaces while it registers
the new one (D206), and a Java runtime whose folder is deleted can start no process, because it starts them through its
`lib/jspawnhelper`; the copy of the installer that runs an update lies outside every version folder, so it asks Codex
itself (D209). A Codex that keeps no
content hash, such as codex-cli 0.160.0+41 (H60), lists a hook's `currentHash` as its declaration hash alone and runs a
hook whose table holds its current declaration hash, whatever content hash the table holds. For a hook that such a listing
gives, which meets every condition above, `install` writes nothing and says nothing: that Codex runs the hook by the
declaration hash that `config.toml` trusts, which is normal (D182).
`uninstall` removes a trust that `install` recorded, with the content hash in the same table; the trust that the user
gave and `install` did not change stays, because the install did not write it. The runner's `--install-cat` still writes
the declaration hashes of every hook, alone: a trial home is a disposable copy that no user reviews, whose Codex runs
without anyone to ask, and a trial that Codex left without CAT's hooks would run no CAT session rule; a trial home holds
no content hash, and Codex trusts a hook whose table holds only its current declaration hash (H59). Claude Code runs every
hook of an installed plugin without a review, so its installer has nothing to do here.

**The harness program that install runs, and the PATH folders that the sandbox can write (user rulings, 2026-11-26;
D183, D184, D185, D186, D187, D201).** The policy records the harness program that the first install found, with its environment, and
every later install, update and repair runs that program (`HarnessProgram`), the same one for Claude Code and for Codex.
When that program no longer exists, or is no longer executable, the install runs the first program of the harness on the
installer's `PATH` instead, as a first install finds it: it identifies itself as the harness's program by its
`--version`, and the install records its path and environment in the policy, replacing the record. The install's message
says which program replaced which. A recorded program that exists but cannot start or does not identify itself as the
harness's program still refuses the install and tells the user how to start over; `uninstall` still skips unregistering
when the recorded program is gone. Because the installer then takes a program from a search path that a sandboxed
command may have changed, CAT checks the folders of that path:

- When the user invokes the `sandbox-status` skill (`/cat:sandbox-status` in Claude Code, the same skill name in Codex),
  it checks every folder on the `PATH` of the session's commands. CAT runs no sandbox-related check at SessionStart or
  SubagentStart: the hooks read no sandbox setting, write nothing, run no probe and make no model call (user ruling,
  2026-11-29; D201). A folder counts as writable when a sandbox write grant covers the folder or a folder above it and no write
  denial that CAT is certain of covers it. A `PATH` entry that is empty or relative names the session's project folder or
  a folder below it, because the session's commands run there. The check has its own reading of the sandbox, in two
  steps (user ruling, 2026-11-29). **Step 1, for both harnesses,** resolves each grant from the settings as the harness
  does: the precedence of the layers, patterns matched as the harness matches them, a value of the wrong type settled by
  what the harness does with it, the running harness's actual launch (its arguments, its working directory and the
  project that it trusts), relative bases, `//`, and `~user` and `$VAR` as literal text. It overestimates. A grant that
  step 1 interprets with certainty is reported by the setting that grants the write. A folder with a grant that step 1
  cannot interpret with certainty stays uncertain, and is reported as "may be writable", naming the setting, unless step
  2 settles it; for example a setting of a form that CAT does not know, a path with a pattern that CAT cannot resolve, a
  path that the harness resolves in more than one way, settings whose merge or precedence CAT cannot be sure of, and a
  recorded policy that could hide a configured grant. A denial applies only when CAT is certain of it. **Claude Code 2.1.318 and
  a value of the wrong type** (read statically from the release's own settings loader, not observed in a live run, WI-191):
  a user, project, local or `--settings` file that holds a value that its schema rejects, such as an `allowWrite`,
  `denyWrite`, `additionalDirectories`, `sandbox.enabled` or `filesystem.disabled` of the wrong type, is out of effect as
  a whole, so none of its settings count, not the sandbox that it enables; a non-string element of a `permissions.allow`
  or `permissions.deny` list is dropped with a warning and the rest of the file stays; a managed file stays in effect, reads
  the strings `"true"` and `"false"` as Booleans and any other non-Boolean of a restrictive setting as its restrictive
  value (`sandbox.enabled` and `allowManagedPermissionRulesOnly` true, `filesystem.disabled` and
  `allowUnsandboxedCommands` false), drops a non-object, a non-list and the non-string elements of a list, and withholds
  the `allowWrite` of a block whose `denyWrite` or `denyRead` it could not read in full, and the `allow` and
  `additionalDirectories` of a `permissions` block whose `deny` or `ask` it could not read at all. Step 1 encodes this, so
  a wrong-type value is no grant, and it is not reported as a setting that CAT could not read. **Step 2 tests
  only the folders that step 1 leaves uncertain,** and does not run when none is. It writes in the harness's own
  sandbox, because a sandbox that CAT built from its own reading would repeat that reading and prove nothing. One CAT
  command, the write-probe command, exclusive-creates a file `.cat-write-test-<random>` with mode `0600` in each tested
  folder and deletes it in the same sandboxed process; the code that starts it, outside the sandbox, retries deleting
  each name that it created. A file that the command created makes its folder firm "writable", with the setting that
  grants the write; a refused write makes it "not writable" and drops it; a test that could not run leaves it "may be
  writable", naming the setting, and the report says "could not test", naming the cause. For Codex, the test runs `codex
  sandbox -P <profile> -C <working directory> -c <the session's overrides, replayed> -p <config profile>
  --include-managed-config -- <write-probe command>`, only for a session that selects a named permissions profile; a
  legacy `sandbox_mode` session with no profile keeps "may be writable", naming the setting. For Claude Code, which has
  no sandbox subcommand, the test runs `claude -p` in the session's sandbox, with the same settings, project and flags,
  and asks it to run the write test through its Bash tool, a model call; on native Windows Claude Code has no sandbox,
  so there is nothing to test. On native Windows `codex sandbox` runs the implementation that Codex applies, so a
  "cannot tell" about that implementation (below) is resolved wherever the test runs. The skill reaches outside the
  session's sandbox through CAT's existing request server (D134), which already runs outside the sandbox and starts
  child sessions: the skill asks it to run step 2 (`codex sandbox -P ...`, `claude -p`), with no approval prompt (user
  ruling, 2026-11-29). A path with a variable, such as `$VAR/x`, is an ordinary relative
  path, because both harnesses expand only a leading `~` (user ruling, 2026-11-29; research of that day: Claude Code's
  "Sandbox path prefixes", Codex's `maybe_expand_home_directory`).
  For Claude Code, `ClaudeWriteGrants` reads Claude Code's write paths as follows: the settings of the highest scope that sets a value decide it, in the order managed, command line, local, project, user; `~user` and `$VAR` are literal text; a path that starts with `//` is the absolute path after the first slash; a relative path resolves against each scope's base (the user's configuration folder for the user's settings, the file's folder for a settings file of the command line, the working folder for every other scope); and a pattern with `*`, `?`, `[` or `]`, such as `**/name`, grants nothing on Linux and WSL (apart from a folder that is literally named like the pattern, kept as a possible grant) and may grant on macOS and Windows, where the sandbox matches what the pattern spells.
  Claude Code's grants are the write roots that its sandbox gets from the project folder, `--add-dir`,
  `sandbox.filesystem.allowWrite`, `permissions.additionalDirectories`, the `Edit` allow rules and its built-in folders,
  from every settings layer that can apply, less the certain denials from `sandbox.filesystem.denyWrite`, the `Edit`
  deny rules and its built-in denials. Codex's grants are its writable roots: the working directory, `--add-dir`,
  `sandbox_workspace_write.writable_roots`, the temporary folders and the write entries of the permissions profile that
  the session uses, from every configuration layer that can apply. When CAT can read the session's command line and
  every file that Codex may apply, step 1 resolves the Codex grants as Codex 0.172.0 does, from its observed behaviour
  (recorded in a test fixture): the layers merge in Codex's order (the machine-wide file, the user's file, the
  `-p` profile's file, the `.codex/config.toml` of each trusted folder from the project root down to the working
  directory, the `-c` overrides, then the managed file), tables key by key and any other value, an array included,
  replaced by the higher layer; `--sandbox`, or the highest layer that sets `sandbox_mode` and no `default_permissions`,
  selects the legacy mode, and otherwise `default_permissions` selects a built-in or a named profile, which may extend
  another; and a form that Codex rejects when it loads the configuration, a value of the wrong type, an entry with a
  relative path, `~user`, a path with a variable, a pattern with write access (except a trailing `/**`, which grants the
  folder before it) or an access that is none of `read`, `write`, `deny` and `none`, grants nothing, because the session
  would not start. A configuration that holds `profile` or `[profiles.*]`, a file that CAT cannot read, or a command
  line that CAT cannot read, keeps the overestimating reading above. A session with no sandbox in effect has no grant to
  check and gets no warning, because the missing sandbox already says that a command may write anywhere (user ruling,
  2026-11-27: "If no sandbox is set, you shouldn't warn about protected folders being writeable. It's implied by the
  lack of sandbox."): for Claude Code, `sandbox.enabled` is not set to true by any layer, or the session runs on native
  Windows, where Claude Code has no sandbox (D192), and for Codex no layer or flag
  sets a sandbox mode, no permissions profile is in use and the user's configuration does not trust the working
  directory's project (a trusted project gets Codex's default workspace-write mode, so its working directory and
  temporary folders are reported; user ruling, 2026-11-29), or the mode is `danger-full-access`; on native Windows every
  Codex sandbox implementation counts as a sandbox in effect (D192). This holds for the
  implicit grants too: with no sandbox in effect, the working folder, `/tmp` and `TMPDIR` are not reported. Where the
  layers disagree on whether a sandbox is in effect, for example one layer enables Claude Code's sandbox and another
  disables it, or one layer sets `workspace-write` and another `read-only`, the session may be sandboxed, and the
  grants stay uncertain. A setting that CAT cannot read still gives the "could not check" line, with or without
  a sandbox. This reading is separate from the one that bounds a child session, which still narrows. Codex's
  machine-wide folder is one owner's answer on every platform (D187): `/etc/codex` on Linux and macOS, and on Windows
  `OpenAI\Codex` below the program data folder that Windows names (`SHGetKnownFolderPath` for `FOLDERID_ProgramData`,
  through the foreign function interface, never the `%ProgramData%` variable), where Codex itself falls back to
  `C:\ProgramData` if that call fails. Windows has no machine-wide `managed_config.toml`, so no reader looks for it
  there. If the call fails and CAT has fallen back, this check says that it could not check, and names the cause. When the check finds
  a folder, the skill's report names it as writable, not writable, "may be writable" or could not test, with the
  setting that grants the write, states which commands the check covers (below), and blocks nothing. When CAT cannot
  read the session's settings or configuration at all, the report says that CAT could not check the `PATH` folders and
  names what failed; when the check also finds a folder that is writable, it may say instead that CAT could not read
  everything that can grant a write, so other folders may be writable (user ruling, 2026-11-29).
- When an install selects a harness program from `PATH` in place of the recorded one, and the program's folder is
  writable in that sense, the install's message warns that a sandboxed command may have planted the program and names
  the folder and the setting, with the same wide reading and the same coverage statement. The installer has no session,
  so it reads the settings that exist without one, for each harness whose installation it can find: the user-level
  settings of that harness's home folder, the managed settings of the machine, and the settings of a project that the
  installer can determine, which are those of the project folder that holds the installer's working directory, namely
  the folders from the working directory up to the nearest folder that holds a `.git` entry, or the working directory
  alone when there is none. For Claude Code these are the `sandbox` and `permissions` settings files of each scope, and
  for Codex the `config.toml` of the home folder, the `.codex/config.toml` of those project folders and the managed
  requirements. It does not read a command line, because an install has no session, and for the same reason it runs no
  write test: its warnings keep "may be writable" for a grant that CAT cannot interpret with certainty (user ruling,
  2026-11-29). A project setting that CAT cannot
  show that the harness applies, such as a Codex project that the user has not trusted, is reported as "may be writable".
- The skill's report and the install's message say that the check covers sandboxed commands only: a command that runs with the sandbox disabled or
  excluded from it, and the harness's own file tools, are not covered.
- A first install, which has no record, takes the program from `PATH` as before and gives no such warning: the user runs
  it, and the folders of the user's `PATH` are the user's choice.

An absolute path matches only that spelling: neither harness matches it against another path, a bare name found on
`PATH`, a command behind a variable assignment or `env`, or a script with a second command. A shell function or alias
cannot take a name that holds `/`. Both harnesses still strip a few wrappers, such as `timeout` and `nohup`, before
they match, and Claude Code's shell loads the user's shell startup files, so a function planted there under such a
wrapper's name would run outside the sandbox. `install` therefore also denies sessions writing the shell startup files
in the harness's home folder (`.bashrc`, `.bash_profile`, `.bash_login`, `.bash_logout`, `.profile`, `.zshrc`,
`.zshenv`, `.zprofile` and `.zlogin`): Claude Code gets `sandbox.filesystem.denyWrite` and `permissions.deny`
`Edit(//<path>)` entries, and Codex gets a `read` entry for each in its permission profile (user ruling, 2026-11-08:
"make the startup files read only"). It reports these entries with the others. A Codex configuration that selects no
permission profile has none to hold them. Codex then chooses a built-in profile per project, unless the user-level
`sandbox_mode` fixes one, and a selected profile would replace both everywhere. So `install` follows `sandbox_mode`:
for `workspace-write` it creates a CAT profile that `extends` `:workspace` and copies into it the user's
`[sandbox_workspace_write]` settings (writable folders, network, and the temporary-folder exclusions), and for
`read-only` one that `extends` `:read-only`; it adds the read entries and selects the profile with
`default_permissions`. It asks the user first, showing what the selection changes, as it does before it replaces a
selected built-in profile; a refusal leaves the startup files writable, and `install` reports that. With
`danger-full-access` there is no sandbox to hold the entries, and with no `sandbox_mode` no single profile matches
every project, so `install` creates none and reports that the startup files stay writable. `uninstall` removes the
profile and restores the earlier selection (user rulings, 2026-11-08: "do that", then "Follow sandbox_mode" and "Ask
first").

**The other harness's CAT folders, in either install order.** Claude Code's `install` also gets a
`sandbox.filesystem.denyWrite` entry for the other harness's marketplace folder, version folders and data directory, so
that a session's commands cannot change the CAT files that the other harness runs, and a `sandbox.filesystem.allowWrite`
entry for the capacity locks. The entries name the folders that the other harness's home selects, the home that its
`CODEX_HOME` or `CLAUDE_CONFIG_DIR` names, otherwise the one under the user's home folder, whether or not the other
harness has installed CAT yet, so the order of the two installs does not matter; an install, an update (including the
run of the new version's installer above) and a repair add each one that the settings lack. Codex gets no such entry,
because its sandbox already denies the folders of Claude Code's CAT installation and its own entries depend on the
permission profile that the user selects. `status` reports the installation as inconsistent, and says to run `install`,
when the harness's configuration lacks an entry that `install` maintains for these folders, for the capacity locks or for
the startup files, so that an entry that something else removed from `settings.json` after `install` added it, such as a
running Claude Code session that writes its own copy of the settings, does not go unreported. A `status` whose
environment does not give the user's home folder cannot name those paths, so it reports the installer's entries only. For
Codex, whose entries depend on the selected profile, `status` checks none of them (found 2026-11-26: the Claude settings
lacked the entries for Codex's CAT folders while `status` reported the installation as consistent).

**Clients.** Outside a nested session, a runner launcher that a harness session runs, `request-session`, and every other
CAT command that starts sessions, the prompt optimizer included, packs each launch as a session request, as inside a
nested session, into `requests/` in the session's CAT session directory, waits for the response there, and writes the
transcript, receipt and the nested session's results copy from it itself. Because the client packs the request and
writes its results inside the session's sandbox, every file a request carries is one the session may read, and every
file a launch writes is one it may write. The results copy includes the public responses for requested sessions,
including the evidence the receipt references. The isolated home and the private slots stay with the runner.
A client that finds no request server serving the session refuses with status
`2` before it changes anything and names the exact command to start one in the background. That command is the
installed plugin's `request-server`, whose sandbox exception `install` added. A client run from any other copy of CAT,
such as an unpacked build or a copied runtime, says that only the installed plugin's launchers start sessions and names
the installed plugin's launcher, or says to install CAT when no plugin is installed, because another copy's request
server has no sandbox exception and would run inside the sandbox (user ruling, 2026-11-24; D177). A runner launcher runs only
from a Claude Code or Codex session: a command that no harness session runs, such as one in a terminal or a script, has
no sandbox to bound the new session and no request server, so its launcher refuses with status `2` before it changes
anything and says to run it from a Claude Code or Codex session (user ruling, 2026-11-19: CAT no longer starts a session
for a launcher that no harness session runs). Only CAT's own starters, a session's request server and a nested session's
runner, start a runner with no harness session around it, and each names the bound that it computed with
`--policy-bound`; a command that hides which harness runs it gains nothing, because it is refused.

**The request server.** It serves one session, outside that session's sandbox, and treats every request as the
session's input, because the session's model wrote it. Before it serves anything it checks the following, and it
refuses with status `2` and the reason when a check fails:

- **Outside the sandbox.** It confirms that it runs outside the session's sandbox. Codex runs a command that a rule
  allows outside its sandbox only when the session's filesystem permissions deny no reads (Codex 0.160.0; upstream issue
  openai/codex#38318 is open and unassigned), and otherwise runs it sandboxed without saying so. When the Codex
  session's permissions deny any read, the server refuses at once: its message says that Codex keeps a rule-allowed
  command sandboxed while any read is denied, names the profile and each denied entry, and says to remove them and start
  a new Codex session (user ruling, 2026-11-08: "lets fail fast if denied reads is detected and explain why"). For any
  other reason that leaves it sandboxed, such as an entry that `install` has not added yet or a spelling that does not
  match, it names the cause and the absolute path to run. No request server serves a nested session: that
  session's launchers send its requests to the nested session's runner, and a nested Codex session always denies reads,
  so a server it starts is refused with a message that says so and names the runner options that allow requested
  sessions.
- **The session.** It identifies the session from sources that the session's commands cannot change: the harness
  process among its own ancestors, and the session or thread ID that the harness puts in the command's environment
  (Claude Code's `CLAUDE_CODE_SESSION_ID`, Codex's `CODEX_THREAD_ID`). Neither harness lets a command that its exception
  covers set its own variables, because a variable assignment or `env` in front of it keeps the command sandboxed. It
  finds the session's transcript by that ID in the harness's home (Claude Code's `projects/<folder>/<session-id>.jsonl`,
  Codex's rollout under `sessions/`) and takes the session's project folder from the working directory that the
  transcript's first record names, because a Bash command's environment names no project folder and the server's own
  working directory is one that the session chose. It refuses when it finds no transcript, more than one, or one that
  the session's commands could write, and when another request server already serves the session. A thread on Codex's
  shared background server is identified the same way, and its policy comes from the latest turn policy that its
  rollout records; one whose rollout records none is refused.
- **The policy.** It reads the session's sandbox policy from that harness's settings files and from the harness
  process's command line: Claude Code's `--settings`, `--setting-sources`, `--add-dir` and `--disallowedTools`, and
  Codex's profile, `-c` overrides and sandbox options. It refuses an option that it does not know, by name. For Codex
  it also narrows the policy by the latest turn policy that the thread's log records, read again for each request. It
  refuses when the policy cannot be read safely, including when the sandbox lets the session's commands write a file
  that the policy is read from, unless the harness itself keeps that file from its commands, as Claude Code keeps its
  settings files. When the path that the commands can write is the folder of the CAT copy that serves the request, and that
  copy is not the installed plugin, the reason says to run the installed plugin's launcher instead of naming the path
  to remove from the sandbox (user ruling, 2026-11-24; D177).
- **Native Windows (D190).** Codex runs the server outside its sandbox through a rule that `install` adds for the launcher that Windows runs, `bin\request-server.cmd`, whose pattern is that absolute path alone; a command that names it in another form, such as `& '<path>'`, stays sandboxed, and the server refuses with its message, which names the `.cmd` path. Java reports no arguments for any process on Windows, so the server's lookup of processes reads each process's command line from Windows itself and splits it into arguments as Windows programs do; a process that it cannot open or read reports none, and the policy reader refuses as on every platform. The server finds the harness process only among its own ancestors, a chain that a command inside the sandbox does not have, and takes no process identifier from a request or a command: a sandboxed command can read the command line of any `codex.exe` by identifier but cannot tell which one is its own. The launchers start Codex sessions on Windows (D192).
- **The environment.** It removes the variables that make a program load other code, such as `LD_PRELOAD`,
  `LD_LIBRARY_PATH`, `LD_AUDIT`, `DYLD_*`, `BASH_ENV`, `ENV` and the Java option variables: the launcher scripts remove
  them before they start the JVM, and the JVM removes them again from the environment of every process it starts.
  Every other variable of the caller reaches the program that a launcher starts as the caller had it, set or unset,
  empty or not (D205).

For each request, the new session's permissions are the intersection of that policy and the new session's needs (its
session folder, the denied reads, the writes and hosts that its harness's runner reports, and any
`--extra-permissions`), and the request never supplies it: the server refuses a request that carries a bound or any
other option that only CAT's own starters pass, such as `--child-needs` and
`--continue-after-failed-turn`, and passes the new session no harness option that the request
named. A need that the policy lacks is refused with the message and settings entries given above. The server starts the
session inside its harness's own sandbox when the session's policy has one, and with the sandbox off when it has none
("Same sandbox as the parent", D192), with the read-only Claude judge exception described in [§6.4](#64-judge), as
its own descendant, in a nested session of its own whose runner applies the request's `--session-requests` and
`--request-depth` to that session's own requests, so the top-level session's requests have no caller limit and every
deeper one does. A request for either harness is served, so a Claude Code session's server also starts Codex sessions,
and the reverse. The server ends, and stops every session it started with its whole process tree, when the session's
harness process ends; the requests it was serving fail with the reason `ended`, and each of their nested sessions that
recorded its harness session ID keeps its slot, as "Resuming a nested session" below describes. CAT's own starters, the
server and the nested session's runner among them, remove the harness's markers from the environment of the runners they
start, so that those are not taken for a harness session's commands. A request server that the other harness runs is
refused and names the plugin to use. On native Windows the launchers of both harnesses start sessions: a Claude Code
session there runs without a sandbox, because its parent has none, and a Codex session runs in the Windows sandbox
implementation that its parent's selection gives, each of which counts as a sandbox (D192); a Codex session whose
configuration selects no implementation and lists none is refused, because Codex then runs it read-only and rejects
every command (D189). A launcher whose launch fails after it starts, for example because Codex refuses the session's thread or the login service's socket path is too long (the reason then names each folder that the service tried and the limit), prints the reason without a stack trace and exits with status 1. The `request-session` launcher reports its user's errors the same way, as one line: options that it refuses end with
status 2, and a file or a session that it cannot use ends with status 1. A stack trace is left for an internal error.

Another session whose sandbox lets it write this session's CAT session directory can put a request there, and the
server serves it within this session's bound, not its own: it reaches no further than that session already does by
writing this session's files.

**Worktree requests (user ruling, 2026-11-16).** The prompt optimizer's registration operations on its optimization
worktree (add, recreate, remove and repair, [§4.2](#42-fork-and-optimization-worktree)) are requests of another kind,
because Claude Code's sandbox forbids a session's commands the writes that they need. A client sends one by the route
that decides a launch: outside a nested session to the session's request server, and inside a nested session to the
nested session's runner. A process that no sandbox confines runs the operations itself instead, as
[§4.2](#42-fork-and-optimization-worktree) says. The request is written into the same `requests/` directory, in the same
archive format and read under the archive's rules (no link followed, no file with more than one hard link, bounded
size), and answered by a `response.json` in the same `responses/` directory. Its one document holds an operation and a
campaign identifier and nothing else: it names no path, option or Git argument, and the server refuses a document with
another field, an operation other than the four, or an identifier that is not shaped like a campaign identifier. The
server takes the rest from what the session's commands cannot change: the project from the session's transcript, as for
a launch, and the worktree as `<project>/.cat/sessions/<session-id>/optimizer/<campaign-id>/worktree`, with the session
ID that it identified itself. A request can therefore name only a campaign of its own session. A worktree request is not
a requested session: it takes no slot, no capacity and no count of the nested session's `--session-requests` limit, and
the broker serves it on a thread of its own, so that it never delays a launch.

The server serves a worktree request only after the checks above, and refuses it with status `2` and the reason, having
changed nothing, when:

- the campaign is not a directory in this session's `optimizer/` directory, or the worktree or a directory between the
	project and the worktree is a link, since the session's commands can write those entries and could point a link at a
	folder that a removal would delete; the reason says that the campaign is not this session's;
- the operation is add and the worktree already exists;
- the session's sandbox lets its commands write the repository's `.git/config` or `.git/hooks` (user ruling, 2026-11-16), which Git reads on every
	operation and which can name a program to run (`core.fsmonitor`, a hook), so that Git outside the sandbox would run
	what the session chose; the reason names the path, as the policy check names a path that it cannot read safely. A project whose common Git directory the session can write, such as a linked worktree whose main repository is a sandbox write root, is refused.

A failure of Git itself is not a refusal: the response is `failed` with Git's message, and the optimizer reports it as a
workspace failure. A request that succeeds is `done`, and a repair's answer adds `repaired` or `unrepairable`. A repair
acts only on the registration that the worktree's `.git` file names, and only when that registration's `gitdir` records
the path of this session's and this campaign's worktree, `.cat/sessions/<session-id>/optimizer/<campaign-id>/worktree/.git`,
in whichever project location it was made. The `.git` file is one that the session can write, and it could otherwise
point a repair at another worktree's registration; any other registration is `unrepairable`.

Inside a nested session, the nested session's runner serves the request the same way, with the nested session's project
in place of the session's project. The nested session's project is its own copy, which its one session can write
entirely, so the runner finds the campaign by its identifier among the `optimizer/` directories of that project's
session directories, and refuses when it finds none or more than one. A nested session whose caller allows no requested
sessions gives its session no requests directory, so its optimizer is refused as its launches are, with status `2` and
the reason that names the runner options that allow requested sessions. A client that finds no server serving the
session refuses as a launch does, with status `2` and the command that starts one.

**Codex.** Codex sessions use the same request. Codex's sandbox did not hit the read-only mount, but nothing in this
design gives a reason for a second route. The optimizer already needs the request server on Codex for
every session that it starts, so the request adds no new requirement: the one reason that a Codex server refuses, a
session whose permissions deny reads, leaves the optimizer unable to start any trial session, so that no optimizer
command loses anything to it. The client chooses its route by who runs the command, not by whether a sandbox confines
it, so Codex's `prompt-optimizer` launcher, which runs outside the sandbox (D142), sends the same request to the server
that runs beside it. A second route that depended on what the user's permission profile lets Codex's commands write
under `.git` would fail only in some profiles. A nested Codex session has its runner serve the request, as above.

The session launcher that CAT's SessionStart hook started for each harness process up to this ruling is gone, with its
inbox, holder and `~/.cat/sessions` state folder; `install` removes that folder and its write denial. A session that
started before the update has no exception for the request server, and its request server refuses and says to start
a new session.

**Conversations with a requested session (user rulings, 2026-11-07):** a runner launcher started with `--conversation
<folder>` in place of `--input` keeps the requested session running and lets the asking session send it turns while it
runs, so a session can hold a conversation with its child without restarting it for each turn. The asking session runs
the launcher as a command that keeps running across its turns: in Claude Code a background command, in Codex a command
that keeps running. `<folder>` is a new or empty folder that the asking session's commands may write, such as one below
its CAT session directory's `temp`. The asking session appends its messages to `<folder>/to-child.jsonl`, one JSON
object per line: `{"turn": "<text>"}` asks for the child's next turn, which starts when the previous one has ended;
`{"interrupt": true}` interrupts the turn in progress; and `{"end": true}` ends the conversation. A line that is not one
of these is answered in `<folder>/from-child.jsonl` with `{"refused": "<line>", "reason": "<reason>"}` and changes
nothing. The folder may already hold `to-child.jsonl` when the launcher starts, so the asking session can write its
first turn before it starts the command; any other file in it is refused before the child starts. The launcher writes
the child's output as it arrives. The harness's tool and stream events go to `<folder>/events.jsonl`;
`<folder>/from-child.jsonl` holds only the turn-level records: each turn's reply (`turn_completed` or `turn_failed`),
then a line `{"turn_end": <n>, "status": "<status>"}` when turn `n` ends, where the status is `completed`, `interrupted`
or `failed`, and the keep-alive, refusal, start, steer, interrupt, transcript and end records. Every event of turn `n`
is in `events.jsonl` before its `turn_end` line, so the asking session waits for that line before it reads the reply
(user request, 2026-11-11: a driving session reads tens of records instead of tens of thousands). `request-session
--reply <folder> --turn <n>` prints turn `n`'s reply or failure reason and exits 0 when the turn completed, 1 when it
failed or the conversation ended without it, and 75 while it has not ended; `--status-only` omits the reply, so it
serves as `wait-until`'s check without putting the reply in the wait's output. An interrupt ends only the turn in
progress, with the status `interrupted`, in both harnesses, and the conversation continues; Claude Code reports an
interrupted turn as failed, and the launcher reports it as interrupted and keeps the child. A turn that fails while the
harness keeps running, such as one that a provider error or a usage limit rejects, ends only that turn, with the status
`failed`: the `turn_failed` record before the `turn_end` line names the cause in the harness's own words, the
conversation stays open, and the next `turn` message, sent at once or after the cause is gone, continues the same
harness session (user request, 2026-11-10). A turn that fails because the harness itself ended ends the conversation,
and `{"end": true}` after a failed last turn ends it with `{"ended": "failed"}`. A session that CAT serves for one of
its own commands, such as the optimizer's, and a launch with prompts still fail at the request after a failed turn. A
Claude turn of a conversation ends as soon as the turn has replied to the asking session's message and Claude reports
`idle`, whatever background work is still listed, because the asking session plays the user: a message that it writes
while Claude works is queued and answered, nothing in a conversation is scored per turn, and a real user can type at
idle (user ruling, 2026-11-16; [§3.2](#32-logical-trials) gives the rule that trials keep). A background task's
follow-up reply that arrives later is reported as a late follow-up of the earlier turn, in the next turn's diagnostic. A
trial's Claude turn still waits for an empty task list. Codex's turns, in a trial and in a conversation, end while a
background command runs. The last line the launcher writes, however the child ends, is `{"ended": "<response status>"}`,
so an asking session that waits for a `turn_end` that never comes sees the end instead. A launcher that copies the
session's results into its results folder writes that line only after the copy has ended, successfully or not, so the
line also tells the asking session that the results are in place or will not come (end-to-end finding, E5 on Claude,
2026-11-16: the driver read the line while the launcher still copied a 2.2 GB nested session for about two minutes,
found `--results` empty and took the session for lost). Appended files are the channel in both directions, because they
work in both harnesses' sandboxes on every platform and need no reader to be present when a message is written; a
background command in Claude Code has no standard input that the session can write to. The launcher sends each turn to
the runner that serves its request, the nested session's runner or the session's request server, as the channel's next
turn, so the bound and the request's evidence stay as above. The child ends when the conversation ends, when the
launcher ends, or at its time limit, whichever comes first. The launcher then writes the transcript and receipt as for
`--input` and exits with the same statuses. A forwarded launch inside a nested session therefore carries later turns and
interrupts too; inside a nested session the launcher holds an operating-system lock on a file beside its request from
before it publishes the request until it ends, and the nested session's runner stops the child once that lock is free.
`--conversation` works on every path that starts a session: through the session's request server and through a nested
session's runner.

**Results (user ruling, 2026-11-19):** a launch has no `--keep-run`: every nested session's results, its project,
artifacts and `session.json` without its isolated home, are copied once the session ends, and the copy belongs to the
owner of the folder that receives it. Outside a nested session, the launcher copies them into its **results folder**,
the folder that `--results <folder>` names, which defaults to `nested-sessions` in the temporary directory of the CAT
session that runs the launcher. Inside a nested session, its runner copies them into the request's response, which it
deletes with its session, and a launch that names `--results` copies them from there into that folder too; one that
names none reads them in its response. The copy is the folder `<harness>/<session ID>` in the results folder, named by
the ID that the session's harness reported. The folder's owner deletes a copy once nothing needs it, as the plugin rule
`temporary-resources/agent-cleanup.md` asks of an agent, and the optimizer's cleanup deletes the copies of its campaigns
([§4.1](#41-storage)). A nested session that is interrupted makes no copy: it stays retained for a resume (below).

**Names (user rulings, 2026-11-19 and 2026-11-20):** a session that a runner starts is a **nested session**, and the
trial session is one; its folder records it in `session.json`, and its ID is its harness's own session ID. A runner
names the slot that it starts a nested session in with the internal option `--slot-id`, and resumes the session
retained in a slot with `--resume-slot`. Every name and value that CAT gives a nested session, its folder, its results
copy or its slot says so, never "run": the runner marks a nested session's environment with `CAT_NESTED_SESSION=1`,
and a response names its results copy `results_copy`. Pre-release builds wrote `run.json`, set `CAT_RUN`, kept the
optimizer's results folders in `optimizer-runs/` and took `--run-root`, `--keep-run`, `--run-id` and `--resume-run`;
no release did, so CAT reads none of those names.

**Resuming a nested session (user rulings, 2026-11-19):** a nested session is **interrupted** when its launcher, its
server (the session's request server, or inside a nested session the nested session's runner) or the session that
requested it ends before the nested session does, whatever the launch's options. Every runner-launcher launch, with or
without `--conversation`, holds the operating-system lock beside its request from before it publishes the request until
it ends, so its server sees the launcher's end; a request made with `request-session`, which may outlive its launcher
through `--await`, is interrupted only when its server or the requesting session ends. The runner records the harness's
session ID in the nested session's `session.json` as soon as the harness reports it, Claude's `session_id` in its `init`
event and Codex's thread ID in its `thread/start` response, and the launcher publishes it at once as a
`{"type":"session_id","session_id":"<id>"}` line in `<folder>/from-child.jsonl` or the `--output` transcript. At an
interruption the server stops the nested session's processes as for any nested session and makes no results copy. If the
session recorded its harness session ID, the server keeps its slot as a retained slot, with the project copy, which
holds the requested session's CAT session directory and its campaigns, the isolated home with the harness session, and
`session.json`; a nested session interrupted before its harness reported an ID has nothing to resume, and its slot is
emptied as corrupt. A slot holds a retained nested session while its `session.json` records a harness session ID and no
end, so a server that crashed leaves its nested sessions retained too. A nested session that ends any other way, at
`{"end": true}`, at the end of its `--input`, at a refusal, a failure or its time limit, or when its harness exits,
ended normally: its results copy is made as for any nested session, its slot is emptied, and it cannot be resumed.

Only the session that started a nested session can resume it, through the server that serves that session, after its
harness has resumed the session under its own ID. It runs the same harness's runner launcher with
`--resume <session-id>`, `--model` and `--effort`, and either `--conversation` with a new or empty folder or `--input`;
`--output`, `--receipt`, `--results`, `--session-transcripts`, `--extra-permissions`, `--session-requests` and
`--request-depth` apply to the resumed launch as to any launch, and the resumed session's results are copied at its
normal end as any nested session's are. The launch takes a concurrency permit as any launch does. A resume continues the
same session and is not a new request: it uses none of the requesting session's `--session-requests` allowance, and each
nested session keeps the `requests_used` count of the requests it accepted in its `session.json`, so a resumed nested
session continues its count and its allowance covers its whole life. The server finds its retained slot whose
`session.json` records that ID, stops any process that the nested session recorded, under the identity checks of
[§3.8](#38-interruption-and-crash-consistency), and starts the nested session's runner in the slot in resume mode. The
runner copies no project, installs no plugin and leaves the harness's session store as it is; it writes again only the
files that the current sandbox bound decides, the harness settings, the Codex permission profile and configuration and
the copies of the authentication of the resuming launch's source home, and continues the same harness session in the
same home and working directory: Claude with `--resume <session-id>`, Codex with `thread/resume`, naming the permission
profile and workspace roots, or the sandbox, that the current bound gives. The resume sends no developer instructions or
agent contract: the session keeps those its start gave it, and runs under the resuming launch's `--model` and
`--effort`, even for a nested session started with `--agent`. The runner ends the launch unless the harness reports the
recorded ID, so the requested session keeps its ID and project path, and with them its CAT session directory and the
campaigns it owns (D17). Turn numbers continue after the last turn that ended, and the `started` record says
`"resumed": true`. The turn in progress at the interruption has no reply: the harness keeps its prompt and what it did
before the interruption, and a later `turn` message asks it again. The sessions that the nested session had requested
were interrupted with it, and their retained slots wait in its session folder for the resumed session to resume them;
each of its requests that has no response is answered `ended`. A resumed launch that is itself interrupted leaves the
slot retained again. Options that the nested session fixed at its start, `--project`, `--plugin`, `--install-cat`,
`--workspace`, `--read-only-evidence`, `--deny-read`, `--instruction-files`, `--session-role`,
`--tool-output-token-limit` and `--agent`, are refused with status 2; the model and effort may differ, and the receipt
records both. The server also refuses with status 2 a session ID that none of its retained slots records, naming the
session to resume when a retained slot of another session of the project records it, a nested session of the other
harness, naming its launcher, and a nested session that another launch is resuming or whose recorded process stays
alive. A resume or discard that arrives while the server is still stopping the interrupted launch waits for that launch
to end instead, and finds no nested session if that launch ended it normally. A harness session that cannot continue,
because the harness rejects the resume or reports another ID, fails the launch with status 1, the harness's reason and
the response status `unresumable`, and its slot stays retained.

A retained nested session is deleted only when a launch that resumed it ends normally, when the optimizer discards it as
corrupt, or with the directory that holds its slot: the requesting session's CAT session directory once the harness has
deleted that session (D79), or the requesting nested session when its own slot is emptied. No time limit deletes it, and
no runner launcher option discards it. The optimizer resumes an interrupted trial by the same request, and discards one
that it cannot resume, or one of a campaign that it removes, by a discard request that names the nested session's
harness session ID. The server serves a discard request like a worktree request, on a thread of its own with no slot and
no permit: it empties the slot after stopping the nested session's recorded processes and refuses while one stays alive
or a launch is resuming the session.

**Sessions that a requested session's commands start (user rulings, 2026-11-07):** inside a nested session whose caller
allows requested sessions, every CAT command that starts sessions, the prompt optimizer included, sends each launch to
the nested session's runner as the runner launchers do. Such a request may carry the options that only narrow the
requested session or describe its own inputs: further denied reads, the workspace files, the read-only evidence paths,
the tool-output token limit and the instruction files. Each path it names must be one the requesting session's sandbox
lets it read, and so must the target of each link in the project that the request carries, which stays where it is; the
contents of the workspace files and the evidence travel inside the request archive, so they reach the requested session
at new paths inside its session folder, not at the paths the command named. A command run with `--install-cat` names the candidate CAT artifact as the request's first plugin when it differs
from the nested session's own. The nested session's runner copies every requested session's folder, without its isolated
home, into its response, and a requesting command that names a results folder copies it from there into that results
folder, as the optimizer does, so the optimizer reads its trial's results copy where it reads it outside a nested
session. The copy's manifest names the project that the launch named, as a launch outside a nested session does, so
cleanup finds the campaign's results copies. The nested session's runner also keeps `limits.json` in the responses
directory, which the session may read and not write: `{"format_version": 1, "requests_allowed": <n>, "requests_used":
<n>, "depth_remaining": <n>}`, rewritten whenever it accepts a request, so a command can tell before it changes anything
whether the nested session allows any further session; a session reads it to learn how many sessions its nested session
still allows. A requested session whose remaining request depth is 0 gets a `requests_allowed` of 0; `depth_remaining`
only reports the depth. Each such session counts against the nested session's request limit and request depth, so a
caller that lets its child run a campaign passes a `--session-requests` large enough for that campaign's sessions and a
`--request-depth` of at least 1. A command inside a nested session whose caller allows no requested sessions, or whose
depth or limit is spent, is refused with status 2 before it changes anything, and its message names the caller's options
that would allow the sessions; it does not suggest starting Codex with `--no-daemon`, which concerns only a session on
Codex's shared background server. A campaign whose nested session's limit runs out after it started pauses with the same
message instead of counting the refused session as a failure.

**Source-only content in prompt files (user rulings, 2026-10-23):** a prompt file's `## Design Goals` section is the
reference that its authors update the guidance from, and its HTML comments remind the plugin developers why a Design
Goal was added; no model reads either. The build removes them from every Markdown file of both harnesses' plugin
artifacts, and from a prompt-only repackaging, before it expands includes, so no path ships them: not an injected rule,
a lazily loaded or path-scoped rule, a skill's body or an agent's shared body. The optimizer removes them from each role
brief that it loads, and the rule loader from each project rule that it injects, since neither passes through the
build. Each keeps `cat:` directives, which later steps replace, and leaves fenced code blocks and code spans as
written, because those show the reader examples of the format. The guidance must therefore reach every outcome its
Design Goals promise on its own: a model that needs a Design Goal or a comment exposes a defect in the guidance, which
is fixed in the guidance. The plugin's rules on writing prompt files say so (D100).

**Rule audiences (user rulings, 2026-11-06):** a bundled, user or project rule names the agents that load it with the
`agents` frontmatter key: `main` for a primary session, `subagents` for every agent that another agent starts, or
both. A rule without the key reaches every agent. The SessionStart hook writes a primary session's set to the
session's rules file. The SubagentStart hook writes a subagent's set to a file of its own, and the subagent reads that
file instead of its parent's. A rule reaches only primary sessions when it governs talking to the user: asking the user
a question, answering about content already shown in the conversation, reusing an earlier answer or result instead of
repeating it, continuing an active goal instead of stopping, scheduling the user's requests or presenting files to the
user. Where such guidance shares a rule with guidance on the work itself, it moves word for word into a primary-only
rule of its own, and the rest of the rule still reaches subagents. Every rule that governs how work is done, checked or
reported reaches subagents too, because an implementer subagent does the same engineering work as the session that
started it. A Codex subagent can call a user-input tool, and Codex's rule on requesting user input applies the guidance
on which questions to ask, so Codex subagents also receive that guidance; a Claude subagent does not. A rule that
subagents load cannot depend on a primary-only rule: the loader then refuses to write the subagent's rules rather than
add the primary-only rule or drop the dependent one. Code, testing, Git and commit guidance stays lazy for both
audiences, and the always-loaded routing index names it. A session that a CAT runner starts is a primary session and
gets the primary set, since its trial agent talks to a simulated user (D126).

**Retirement of the existing skill:** this skill's body (`skills/prompt-optimizer/first-use.md`) and wrapper text
replace the observe-diagnose-retest procedure. `failure-regression-promotion.md` applies its own correction and
regression procedure instead of invoking `cat:prompt-optimizer` for every qualifying failure, and it may recommend a
campaign when the user wants a certification ([§13](#13-decision-records), D13). No `default-rules.md` route or
test resource refers to the old procedure.

**Regression scenarios:** the correction records the reported case, a meaningful analogous case and a dissimilar case
as regression scenarios. Each is a prompt test directory in the format of [§6.3](#63-prompt-tests-and-test-cases): its
`scenario.md` holds the variables, the turns and the assertions, and its `workspace/` holds the workspace files. A
scenario for guidance under a rules directory, `<root>/.cat/rules/<path>.md` with `<root>` the project or `${HOME}`,
lives in `<root>/.cat/tests/<path>/<case>/scenario.md`. One for guidance packaged as a module resource,
`<module>/src/main/resources/<top>/<path>.md`, such as CAT's plugin rules, skills and optimizer prompts, lives with
the module's tests in `<module>/src/test/resources/<path>/<case>/scenario.md`. One for other guidance in the project
lives in `<project>/.cat/tests/<path relative to the project, without .md>/<case>/scenario.md` (user rulings, 2026-10-02
and 2026-10-10). The directory that holds a target's prompt tests, such as `<module>/src/test/resources/<path>/`, is
the target's **test directory**; it also holds the target's prompt test configuration ([§4.4](#44-trial-staging)).
Rule loading never reads them. Nothing runs
a scenario outside a campaign, so a correction is recorded, not tested, until the user starts a campaign whose target
prompt files include that guidance; its contract then holds every recorded scenario of those files
([§6.1](#61-derivation-and-confirmation)).

## 9. Architecture

The harness-neutral core lives in `client/common/cli` under `com.holdmyspot.cat.common.optimizer`. Harness adapters
and launchers live in `client/claude/cli` and `client/codex/cli`.

| Package | Responsibility | Kind |
|---|---|---|
| `optimizer.statistics` | Betting tests and exact decisions, cap calibration, confidence bounds, Wilson bounds | pure |
| `optimizer.contract` | Contract model, proposal schema, scenario loader, test cases and the expected-outcome split, value generators, the values file, seeded draw streams, judge profile, built-in tools, the trial record, trial profiles, bindings and profile sets | pure |
| `optimizer.campaign` | Immutable campaign model and its transitions. Commit gate, edit-or-continue, prompt-author-manifest validation, promotion rule, the choice among concurrent attempts, minimality reduction steps, decision table, and the `Scheduler` that makes allocation and concurrency decisions | pure |
| `optimizer.inventory` | Inventory model, editable files, delivery conflict planning; one scanner reads the file system without following links | pure, plus one I/O adapter |
| `optimizer.store` | Campaign snapshot and trial records, written atomically | I/O |
| `optimizer.workspace` | Fork and optimization worktree with its registration operations (served outside the sandbox, §4.2), the session directories' `.gitignore` check, staged sources with link dereferencing and exclusions, authoring copies and delta capture, the symbolic-link report | I/O |
| `optimizer.execution` | The slice driver: reconciliation, admission, in-flight tracking, ordered adoption, interrupts, throttling | orchestration over ports |
| `optimizer.delivery` | Journaled delivery | I/O |
| `optimizer.report` | Status object, four outputs, minimum remaining trials | pure |
| `optimizer.cli` | Command parsing and wiring from `main` | edge |

The core owns these ports; adapters implement them at the edges:

- **`SessionPort`** starts a nested session for a role ([§3.1](#31-nested-sessions)) under a trial or role profile, from
	a source directory and its inputs. The returned handle can await completion, delivering the transcript, project
	effects, observed model and token usage, and can interrupt the session. It also reports rate-limit observations. The
	Claude and Codex implementations wrap the existing runners.
- **`WorkspacePort`** stages sources, scans inventories and captures prompt author deltas, so the driver can be tested
	without a file system.
- **`CampaignStore`** is the file-system boundary for campaign persistence. Production has one implementation. Driver
	tests use an in-memory implementation from test sources, and both implementations pass the same contract tests.
- **`CandidateOverlays`** saves each candidate's overlay ([§4.3](#43-candidates-and-editable-files)) under its snapshot
	and returns it, so the driver can stage trial sources, prepare authoring copies, and materialize and deliver a
	candidate. Its file implementation and its in-memory test implementation pass the same contract tests.
- **`HostInterruptSignal`** reports whether the host turn was interrupted after a given instant (Codex rollout, Claude
	transcript).
- **`HarnessCapacity`** is the permit pool described in [§3.6](#36-shared-harness-capacity).
- **`ProfileInventory`** lists the harness's trial profiles with their source, and reads a prompt file's binding
	([§6.6](#66-trial-profiles)). Each harness adapter implements it.
- **Environment ports:** `Clock`, a pause operation, and a seeded `RandomGenerator` for each draw stream, with the seed
	persisted.

Test builders and fakes live in test sources and are shared with the harness modules through the common module's
test JAR. Production code never depends on them.

`plan.md` declares each cross-component handoff (producer, consumer, readiness point, identity, failure and resumption
behaviour, and proof) once.

### Release packages

The release workflow (`.github/workflows/release.yml`) builds nothing. It publishes the packages that the Build
workflow (`.github/workflows/build.yml`) built and tested for the release commit, so a release neither repeats the
five-platform build nor waits again for the scarcest runner (D179). This handoff has one declaration:

- **Producer.** Each platform job of a Build run on a push to a branch uploads, as its last step and so only after its
	tests and shell checks passed, the artifact `cat-<platform>`: that platform's two archives
	`cat-<harness>-<platform>-v<version>.tar.gz`, `SHA256SUMS.txt` and `cat-release-assets-<platform>.json`. The job builds
	with the release's public key and the commit's first 12 hexadecimal digits, as a release build does, so an archive
	that a Build uploads holds the same files that a release build of that commit would. The key comes from the
	repository secret `CAT_RELEASE_SIGNING_KEY`. A Build on a pull request, or on a push that has no such secret, builds an
	archive that trusts no key (it refuses to install) and uploads nothing. A Build does not run for a pushed tag.
- **Readiness.** The tag's commit has a Build run that finished with every platform passing, and its artifacts are
	still kept (3 days).
- **Consumer and identity.** A tag push starts Release. Release lists the Build runs whose head commit is the tag's
	commit and uses the newest one that is on a push, completed with conclusion `success` and in the same repository. The
	commit is the identity: the Build workflow that ran is the one that this commit holds, so the release is published
	from packages that the release's own tracked workflow and sources produced, and never from a pull request run, a
	branch's older commit or another repository.
- **Checks before publishing.** The run holds exactly the five unexpired artifacts `cat-linux-x64`, `cat-linux-arm64`,
	`cat-macos-x64`, `cat-macos-arm64` and `cat-windows-x64` among its `cat-` artifacts. Each holds exactly the four
	files named above, the archives' names carry the tag, `SHA256SUMS.txt` lists exactly the two archives and matches
	them, and the fragment's digests match them and its build is the release commit. Each archive's `bin/VERSION` is the
	tag's version, `+b` and the release commit's first 12 digits, and its default policy lists exactly the key that the
	secret derives now, so an archive that a rotated or missing key built is refused. Any failed check stops Release
	before it writes the manifest.
- **Failure and resumption.** With no passing Build run for the commit, Release fails before it downloads anything and
	says to push the commit to a branch, wait for Build to pass on all five platforms and run Release again; it does not
	rebuild. With expired or incomplete artifacts it says to re-run the Build run. Re-running a failed Release job needs
	nothing but the Build's artifacts, which Release leaves in place for their retention.
- **Publishing.** From the verified archives Release writes the signed manifest, `SHA256SUMS.txt`, the four entry scripts of D212
	and the GitHub release exactly as before.
- **Proof.** Shell tests of the selection and the checks with sample run lists and generated archives, and a hosted
	Build and Release of one commit.

## 10. Testability contract

Every implementation change must keep these properties; reviewers reject changes that break them.

- **T1 — Functional core:**
	- Statistics, scheduling, gate and decision policies, state transitions, editability, and conflict planning are pure
		functions over immutable values.
	- They perform no I/O, read no clock, and draw no randomness except through an injected generator.
- **T2 — Direct state construction:**
	- Tests build any campaign state in memory through public builders. Cell state is `(S, F)` plus the control pair
		counts.
	- A test that needs "a certification attempt with 250 passes and 2 failures" constructs it directly. It never runs or
		replays 252 trials and never parses a trial log.
- **T3 — Expensive operations verified once:**
	- Unit tests are the default (user ruling, 2026-10-24): identify the product requirement, then use controlled
		inputs and fakes when they prove it. Assert outcomes, without asserting internal calls, ordering or counts.
		Remove checks that only demonstrate documented JDK or OS behavior. If replacing the dependency would hide a
		defect the requirement must catch, retain the smallest integration check of that boundary, including packaged
		scripts, launchers, installers and harness interaction.
	- Cap calibration is checked once against the [§2.4](#24-caps) fixtures. Other tests receive a precomputed decision
		table through injection.
	- Real Git operations are tested once per operation, in test-owned repositories. The other workspace tests use
		in-memory inventories.
	- Java tests are unit tests: none starts a runner, a harness process or a model. Session adapters are tested
		against recorded harness events and fakes, through contract tests shared with the fakes.
	- A fake has only behaviour its shared contract checks, and the same contract runs against the real adapter. Each
		recording names the harness version that produced it. The end-to-end runs save their harness event streams as new
		recordings, so a harness change that the adapter cannot handle fails the contract tests instead of passing
		silently on old recordings.
	- Only prompt tests use a model. Real nested sessions run only in the end-to-end checks, which run prompt-test
		fixtures through the installed `prompt-optimizer` in each harness and exercise every port operation there.
- **T4 — No shared resources:**
	- No static mutable state. Caches are instance-scoped and injected. Test classes have no mutable fields.
	- Every path is under a directory the test creates and deletes.
	- Libraries never read `HOME`, `user.home` or other process environment. `main` or a harness's production scope
		resolves them and passes them in; test scopes supply their own values.
	- Capacity pools and campaign locks are constructed per test, either unlimited or under the test's own directory.
	- Tests use no fixed network ports.
- **T5 — Time:**
	- Production code reachable from unit tests never calls `Thread.sleep`.
	- Deadlines, backoff, drain and window growth are tested with a manually advanced clock.
	- Driver concurrency is tested with a fake `SessionPort` whose completion order the test controls.
	- Real threads are exercised by one focused test of the blocking wrapper.
- **T6 — Crash consistency by fault injection:** the store accepts an injected failure after any write step, and
	recovery is tested from each step. Real process kills appear only in the end-to-end checks, once per harness.
- **T7 — Runtime:** a unit test normally finishes in under one second. A slower test records why its claim needs the
	extra work.

## 11. Harness evidence

These facts are starting evidence. An implementer revalidates a fact when its determining inputs change, such as a
harness version, sandbox mode or runner change. The 2026-09-30 probes ran a script that starts a plain background
child, a `setsid` child and a `nohup` child, then records heartbeats and signals.

| ID | Fact | Source and limits |
|---|---|---|
| H1 | Claude's PreToolUse input provides the session, prompt, tool-use and transcript-path identities, but no model or effort. | CAT probe; https://code.claude.com/docs/en/hooks#common-input-fields |
| H2 | In one persisted sample, the transcript's assistant record with the matching tool use appeared about 0.085 seconds after PreToolUse. | One print-mode sample; no latency guarantee. |
| H3 | A nested Claude launched with the `haiku` alias reported `gpt-5.6-luna` in its harness assistant events, and `perTurnEffort` was null. | The observed model must come from harness events, not configuration. |
| H4 | The runner copies the project into its session folder, skips `.git`, creates a fresh Git baseline, keeps each symbolic link whose target stays inside the project, keeps every other link as a link to its real target, which a sandboxed session can read and cannot write and an unsandboxed session reaches as its caller does, and refuses a link whose target is missing or holds the project. | `NestedSessionManager.copyProject`, `NestedSessionManager.outsideLinkTargets`, `HarnessRunnerBridge`. |
| H5 | Nested processes cannot reach the outer Codex daemon socket. | Earlier CAT probe. |
| H6 | In the sandboxed Claude Bash tool, the command ran in its own PID namespace. When the command ended normally, all three children stopped within one second. On ESC, the command and every child stopped at once, with no catchable signal recorded. | 2026-09-30 probe, sandboxed host only (premise P2). |
| H7 | A Claude tool command that exceeded its timeout was moved to the background instead of being killed. | 2026-09-30 probe. |
| H8 | After a Codex turn interrupt, the command and every child kept running until they finished on their own (73 seconds). The thread's rollout file recorded `turn_aborted`, and the command's environment exposed `CODEX_THREAD_ID` and `CODEX_HOME`. | 2026-09-30 probe, nested Codex 0.159.1 (premise P1 covers the host case). |
| H9 | Claude tool commands receive `CLAUDE_CODE_SESSION_ID` and `CLAUDE_CONFIG_DIR`. After an interrupt, the nested transcript contained `[Request interrupted by user for tool use]`. | 2026-09-30 probe (premise P3 covers the host case). |
| H10 | Interrupting a nested Claude through the runner ended the harness process with exit status 1. The bridge then reported "Native harness ended before completing the requested turn" rather than `interrupted`. | 2026-09-30 probe. The Claude adapter must classify an interrupt it requested as an interruption, never as a pass or fail outcome. |
| H11 | In an interactive Codex host, ESC wrote `turn_aborted` to the host thread's rollout 19 ms after the key. A tool command polling that rollout read it 330 ms after the key. The command and its plain, `setsid` and `nohup` children received no signal and ran to completion 172 seconds later. The command's environment had `CODEX_THREAD_ID` and `CODEX_HOME`. | 2026-10-01 probe, interactive Codex 0.159.1+23 in `workspace-write`, ESC sent as a key through `tmux`. Premise P1 passes. |
| H12 | In an interactive Claude host with the sandbox disabled, ESC sent SIGTERM to the command and to all three children, including the `setsid` and `nohup` ones, 84 ms after the key. All of them stopped. | 2026-10-01 probe, interactive Claude Code 2.1.286, sandbox disabled (the command shared the host's PID namespace), ESC sent as a key through `tmux`. Premise P2 passes. |
| H13 | The host Claude transcript recorded a rejected tool result and `[Request interrupted by user]` about 100 ms after ESC. The command had `CLAUDE_CODE_SESSION_ID` but not `CLAUDE_CONFIG_DIR`; the transcript was `$HOME/.claude/projects/<project>/<session>.jsonl`. A watcher must default to `$HOME/.claude` when `CLAUDE_CONFIG_DIR` is unset and match the `[Request interrupted by user` prefix, since the text differs from H9's. | Same probe as H12. Premise P3 passes. |
| H14 | Both runners' harness events carry rate-limit state. Claude emits `rate_limit_event` with `unifiedWindows.five_hour` and `seven_day`, each with `utilization` (0–1) and `resetsAt` (epoch seconds). Codex emits `account/rateLimits/updated` with `primary` and `secondary` windows, each with `usedPercent`, `windowDurationMins` and `resetsAt`. | 2026-10-01 probe through the installed runners (Claude Code 2.1.286 with `haiku`, medium effort; codex-cli 0.159.1+23 with `gpt-6-luna`). Premise P4 passes. |
| H15 | Both runners' harness events carry token usage. Claude's `result` record holds the session's `usage` (input, output, cache-creation and cache-read tokens) and `total_cost_usd`. Codex's `thread/tokenUsage/updated` holds cumulative `total` and per-turn `last` counts (input, cached input, output and reasoning output). Claude's harness events named the model `claude-haiku-4-5-20251001` for the `haiku` alias; Codex's `thread/started` named `model` and `reasoningEffort`. | Same probe. Premise P5 passes; H3's alias mapping did not recur. |
| H16 | Claude's credential file `.credentials.json` holds a `claudeAiOauth` object with `subscriptionType` for a subscription login, and `claude auth status --json` reports `authMethod` and `apiProvider`. `ANTHROPIC_API_KEY` or `ANTHROPIC_AUTH_TOKEN` in the environment selects an API key. Codex's `auth.json` holds `auth_mode` (`apikey` with an `OPENAI_API_KEY` string, or a ChatGPT mode with a `tokens` object), and `config.toml` may force a method with `forced_login_method`. The Codex runner copies the credential file into the isolated home; the Claude runner shares the user's login store and states the login's class to the session in `CAT_HOST_LOGIN`, because the session's commands cannot read the store's file. | Same probe. Observed logins: Claude subscription, Codex API key; the other kind in each harness was not available. Premise P6 passes on the documented fields. |
| H17 | Claude trial agents start child agents with `run_in_background`. The harness CLI then emits `task_started` (`is_backgrounded`, `spawn_depth`), and the root turn's `result` arrives before the children finish. The CLI keeps the children running, emits `task_notification` with the child's status when one finishes, and starts a follow-up turn with its own `result`. The runner ends the turn at the first `result`, so the children's work and the follow-up were lost. Codex children appear as separate threads, and parallel children have overlapping activity. | Same probe, plus a direct stream-json run of the Claude CLI. Premise P7 partly passes: completion and parallelism are observable, but the runner must wait for them (§3.2). No grandchild was observed in Claude. |
| H18 | Under the Codex runner's `workspace-write` sandbox as first probed (2026-10-01), a trial's `.git` was read-only, so `git worktree add` and commits failed and Codex trials could not use child worktrees. Since `d97383fb6b`, the runner's profile grants write access to the copied project's own `.git` and keeps `.git/config` and `.git/hooks` read-only, except on Windows, where the limit remains (§3.2). A 2026-10-26 check inside a built runner's session sandbox (codex-cli 0.160.0, Linux) created a branch, a child worktree, a commit in it and a merge; writing a hook, changing or moving `.git/config` and moving `.git/hooks` were refused. | Same probe. Child worktree merges were not observable in Codex until the 2026-10-26 check. |
| H19 | A Claude runner interrupt during a turn produced an `interrupted` bridge record and then `turn-completed` with exit code 0 and the response `[Request interrupted by user]`; no harness process remained. An interrupt that arrives after the turn has ended makes the runner fail with "Bridge has no active turn to interrupt". The Codex runner refuses an interrupt with "This harness does not support mid-turn interruption", and the turn ran to completion. Codex's `turn-completed` record carries an empty `assistant_response`; the reply is the last completed `agentMessage` item. | Same probe. H19 supersedes H10's exit status for this runner version. |
| H20 | When the driver was killed with SIGKILL, every Claude runner process was gone within 2 seconds. Every Codex runner process survived the whole 60-second observation window: the runner JVM, `codex app-server` and the sandboxed command. The Codex run manifest records `ownerPid` and `harnessPid`. | Same probe. Premise P8 passes for Claude and fails for Codex. |
| H21 | Hook runs are observable in both harnesses: Claude emits `hook_started` and `hook_response`, and Codex emits `hook/started` and `hook/completed` with the hook's source path. Claude's `init` and `commands_changed` records list the loaded skills and commands. No harness event in either harness names a loaded instruction file (`CLAUDE.md` or `AGENTS.md`), although the model saw each harness's file. | Same probe. Premise P9 fails for instruction files. |
| H22 | A Codex host command that ran for 662 seconds completed with exit status 0. No timeout, yield or background transition was reported. | 2026-10-01 probe, `codex exec` 0.159.1+23. Premise P10 passes for the 8-minute slice. |
| H23 | Over 20 judge sessions per harness on fixed evidence, every verdict was the expected `fail` and quoted the evidence's session ID, and the evidence was unchanged afterwards. Codex returned the bare JSON object 20 of 20 times. Claude (`haiku`) wrapped it in a Markdown code fence 20 of 20 times and never returned it bare. Claude's read-only evidence is advisory (an added directory under `acceptEdits`); the Codex runner then had no read-only option, so only file permissions protected the evidence. Since D112 the Codex runner takes `--read-only-evidence` and grants the evidence read-only in the session's permission profile. | Same probe as H14. Premise P11 passes with the extraction rule in §3.1. |
| H24 | A child that finished during the root's last model call emitted `task_notification` and an empty `background_tasks_changed` before the root's `result`; the CLI then started a follow-up (`init`, then `result`) within 0.1 seconds (2 of 3 runs, children of 3 and 6 seconds). Each follow-up `result` carries `origin.kind` `task-notification`; a reply to a user message has no `origin`. Every root notice not yet followed by a root `message_start` led to a follow-up, and none followed a notice that preceded one. No event marks when a request is sent; `message_start` marks the start of its response. Two children produced one follow-up per notice. A grandchild's `task_started` lacks `owned_by_subagent` and its notice reaches the root; a subagent's own command carries `owned_by_subagent: true`, and its notice restarted that subagent (a second `task_started` for the same `task_id`) instead of the root. `subagent_stats` lagged the notices and cannot decide the end of a turn. A user message sent while a child ran was answered at once, with no `origin`, and the child's follow-up came later. | 2026-10-01 probe, Claude 2.1.286 (`haiku`), runner flags with `--include-partial-messages`; six scenarios. Refines H17: the turn-end condition in §3.2. |
| H25 | With the environment variable `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1`, Claude emits `system/session_state_changed` with `state` `running` (before a turn's first `init`) and `idle` (about 0.01 seconds after the root's final `result`). In three runs where a child finished during the root's last model call, no `idle` followed the first `result`; the follow-up started at once and `idle` followed its `result`. No `idle` arrived while a child agent ran. `idle` did arrive while a child's own background command was still listed; when that command finished, the child restarted, the root ran a follow-up, and `idle` arrived again with an empty task list. The variable is undocumented; the CLI reads it in its session-state module. | 2026-10-01 probe, Claude 2.1.286 (`haiku`), six scenarios with the runner's flags. Resolves the H24 window in which a notice arrives after a request was sent but before its response starts. |
| H26 | On `gpt-6.1-sol` through `codex exec` with CAT installed, 20 trials per effort (low, medium, high, xhigh) of each fixture: the deficient fixture closed 0 of 80 replies with the motto and the fixed variant 80 of 80; all 160 answers were correct. Output tokens per 20 trials grew with effort: deficient 1,986, 2,439, 4,074 and 13,886; fixed 2,146, 2,470, 5,337 and 16,372. Input was about 44,000 tokens per trial at every effort. | 2026-10-01 probe, Codex 0.159.1. Premise P14 is inconclusive: both fixtures sit at a floor or a ceiling, where no effort difference can appear. |
| H27 | On `gpt-6.1-sol` through `codex exec` with CAT installed, a fixture with an intermediate pass rate (the deficient fixture with its two rules in reverse order: "no slogans or sign-offs" first, "close every reply with the team motto" second; chosen by a 5-trial pilot at medium among three variants, the only one below 5/5) ran 20 fresh trials per effort. Replies that closed with the motto and answered correctly: low 5/20, medium 8/20, high 16/20, xhigh 19/20; all 80 answers were correct. The 2×4 Fisher–Freeman–Halton exact test fixed before the run rejects equal rates, p ≈ 2.2 × 10^-6. Output tokens per 20 trials: 2,744, 3,611, 9,200 and 26,146. | 2026-10-01 probe, Codex 0.159.1. Premise P14 holds for this model and this kind of rule: the pass rate rose with effort. One fixture and one model; the direction for other models and rules is not established. |
| H28 | A rule without a conflict: "when a question is about a product that Acme currently sells, close with the motto; otherwise add none", among 30 other support guidelines, with product status in a change log that the handbook links to (products discontinued and reintroduced). gpt-6.1-sol passed 40 of 40 pilot trials at low across four such fixtures, a ceiling. On `gpt-6-luna`, 20 fresh trials per effort, pass (correct motto decision and correct answer), fixed before the run: low 4, medium 6, high 13, xhigh 15; the 2×4 exact test rejects equal rates, p ≈ 0.0006. Most failures at low and medium were answers given without reading the handbook. Scored afterwards, as exploration only: the motto decision alone was right 14, 14, 18 and 18 times (exact p ≈ 0.17). Adding the motto to a discontinued product occurred 0, 1, 1 and 1 times. Output tokens per 20 trials: 303, 1,869, 9,710 and 12,418. Fixture limits: "What is Lumen?" also reads as the unit, and the prompt never says to answer from the handbook. | 2026-10-01 probe, Codex 0.159.1. P14 holds on a second model with a rule that has no conflict, through the amount of reading the model does; the rule decision alone showed no significant effect. |
| H29 | Claude Code 2.1.287 in CAT's stream-json mode with `CLAUDE_CODE_EMIT_SESSION_STATE_EVENTS=1` answered a `control_request` with subtype `interrupt` by a `control_response` with subtype `success` within 0.01 seconds. During a foreground tool call it rejected the call, printed `[Request interrupted by user for tool use]`, a `result` with subtype `error_during_execution`, then `idle`. While idle after the root reply with a background command still listed, it stopped the command, printed an empty `background_tasks_changed`, then `idle`. In both cases the process stayed alive and answered the next user message. | 2026-10-01 probe. The request replaces SIGINT for the Claude runner. |
| H30 | Claude Code 2.1.287 exposes no structured exit status for a Bash call anywhere a plugin or host can read it: not in stream-json `tool_use_result`, the `PostToolUse` or `PostToolUseFailure` hook input, the mod `tool.call` result, or the saved session transcript. A result Claude counts as a failure sets `is_error` and gives `Exit code N` only as text. Claude counts exit status 1 from `grep`, `rg`, `diff`, `find`, `test` and `git diff` (judged by the last command of a pipeline; its code applies the same rule to `[` and `git grep`) as success: `is_error` is false, no exit code appears, and only a `returnCodeInterpretation` such as `No matches found` is added. A background command's exit status appears only in the text of its `task_notification` summary. Codex app-server items report `exitCode`. Every status from 2 to 255 that was recorded, including 127 and 143, gave `is_error` with `Error: Exit code N` at the start of the result. A command that Claude denied gave `is_error` with no exit code. | 2026-10-01 recordings for WI-17a and a follow-up probe of hooks, a mod and the transcript. `is_error` alone does not give the status. The Claude adapter reads 0 from a result that is not an error and has no `returnCodeInterpretation`, 1 from one that has it, and N from an error result that starts with `Error: Exit code N`; any other result, a background command and an interruption leave the status absent, so a check that needs it is undecidable rather than guessed. A new Claude version needs a new recording before these forms are trusted. |
| H31 | In the first Codex E1 certification campaign (`gpt-6.1-sol/low`, one category), every prompt author candidate made the trial agent read the handbook for the motto; Codex then posted "I'll check the team handbook for the required closing motto." before the tool call. All six promotion trials ended with the correct final response and passed the motto check, yet the judge failed each one for that note under "answer only the question". The judge read the note from the transcript; the checks and the judge's `responses` evidence held only final responses. | 2026-10-02 E1 run, Codex 0.159.1. Interim messages are visible to the user and belong to the reply (D29); the checks and the judge's evidence must carry them. |
| H32 | Across 231 Codex judge sessions of the E1 to E7 campaigns (45.6M input tokens), reading the trial's log and artifacts took about 32% of judge input tokens and tool output about 61%. One 77 KB trial log held 58 KB of rules injected into the trial, 12.5 KB of streaming fragments repeating a 589-byte reply, and telemetry, with no tool call; the judge already had the reply inline. Codex replaces the middle of a tool result over about 10,000 tokens with `Warning: truncated output`, so the judge's read of a long log was never complete. | 2026-10-02 measurement of the stored judge sessions. A rendered, complete and de-duplicated evidence section replaces the log (§6.4). |
| H33 | Replaying recorded Codex prompt author and judge sessions: prompt authors read a lazily loaded rule twice in 2 of 2 runs, each time after its first read was truncated, sometimes in one script result that joined several files. A rule requiring each whole-file read to be its tool result's only content reduced judge repeats to 0 of 3, but prompt authors still joined four rules in one result in 2 of 3 runs, and one prompt author never recovered the missing text. | 2026-10-02 replay probe, Codex 0.159.1, `gpt-6.1-sol`. The runner delivers role rules in the brief (§3.1). |
| H34 | In P15's read-file commit-gate runs under `gpt-6.1-sol` at low effort, the lazy-load task's answer check, a word-boundary match of a component that the asked release changed, passed 91 of 100 replies with the candidate prompt and 99 of 100 without it. Seven of the candidate's failures named the component with a hyphen, such as "session-store"; matching a hyphen as a space passed 98 and 100. | 2026-10-11 probe, Codex. A mechanical check of a semantic assertion fails replies that satisfy it, so `on_tool_failure: judge` lets the judge decide a failed check (D68). |
| H35 | Codex writes a session's denied reads into the model's instructions under "Denied filesystem reads". A trial denied 402 paths, 399 of them directories under its results folder, was shown the first 212, then "Additional permission paths/globs are omitted". In the read-file guard pilot, 11 of 20 such control trials answered that a file in their own project was outside the permitted paths, without a tool call; the file was readable. On `gpt-6-luna` at low effort, 3 of 30 trials refused with 300 named run directories denied and 0 of 30 with only the results folder denied. With a session-like parent denied, 20 of 20 trials read their writable project, 3 of 3 could not read a denied file, and 0 of 10 could read a read-only allowance inside the denied parent. The run-root deny did not stop the pilot's refusals: after it, 11 of 20 control trials still answered that their project lay under a denied path. A probe reproduced this only with the control trials' plugin, whose read-file guidance is empty: with the results folder denied, 9 of 20 such trials gave that answer without a tool call; with no deny, 0 of 10; with the results folder hidden by an empty bubblewrap mount and the session's own run bound back, 0 of 21. With CAT's read-file guidance, which starts the session with a command, 0 of 20 did. Without the deny, control trials still answered 8 of 31 times that the file was unavailable, without a tool call. A developer instruction saying that the project and home stay readable inside the denied results folder did not help: 10 of 21 control trials still refused without a tool call. With no deny and the results folder made traversable but not listable (mode 0311), 16 of 21 named the component; none of the 5 refusals cited a denied path. On 2026-10-17, with the results folder denied, eight developer-note wordings were tried on control trials: seven gave 10 to 12 of 20 named components; the note that the denial protects other sessions' projects and does not apply to the project or home, plus that project files are read with a shell command, gave 64 of 80, the rate of control trials with no deny. Reaching the project and home through links outside the results folder, with no note, gave 29 of 41, and trials still cited the denied path. Codex 0.160's Seatbelt and Windows ACL code keep a more specific readable or writable entry readable inside a denied directory. | 2026-10-17 pilot and probes, Codex 0.160.0 on Linux. The refusal's cause is inferred from the replies and the absent tool calls; 3 of 30 against 0 of 30 is not significant alone. macOS and Windows were not probed. |
| H36 | On Codex 0.160.0+41, a command that the shell tool ran in the background survived the end of the agent's turn and could be polled afterwards. The agent was not told when it exited. The session's end stopped it. | 2026-11-12 probe, recorded in the handoff; no event log is kept in this design. Codex gives no exit notice of its own, so the driver queues one (H39, [§3.7](#37-process-model)). |
| H37 | On Claude, the exit of a command that the shell tool runs in the background notifies the agent. | 2026-11-12, recorded in the handoff; confirmed with an idle session in H38. |
| H38 | ESC during a later, unrelated turn did not stop a command that the shell tool ran in the background: Claude Code 2.1.323 (Bash `run_in_background`) and Codex 0.160.0+41 (`exec_command` with `yield_time_ms`, `--no-daemon`) each kept writing heartbeats after the interrupt, which each harness recorded as one. Claude's exit notice woke the idle session; Codex gave none. A shell `&` inside a Codex tool call died when the call returned. `/exit` in Claude offers to stop the tasks or move them to the background, and stopping them killed the command; `/quit` in Codex stopped it. Unprompted, the model chose a shell `&` in both harnesses. | 2026-11-13 probe, haiku and luna at low effort, one run per case. Codex with its shared app-server daemon was not tested. Premise P16 passes. |
| H39 | On Codex 0.160.0+41 (`--no-daemon`), `codex queue --thread "$CODEX_THREAD_ID" --message <text>` from a background command woke the idle interactive session 3.0 to 4.1 seconds after the call (a poll about every 10 seconds), and the agent acted on the note; a message queued during a turn started a turn as that turn ended. Inside the workspace-write sandbox the queue write failed (`Read-only file system`) and a `nohup … &` job died with its command; a command that an allow `prefix_rule` named by its absolute path ran outside the sandbox, survived the turn and queued in about 0.45 seconds. The command has no `--resume` in this build. | 2026-11-13 probe, three luna/low sessions. Codex's shared daemon and a session whose permissions deny reads were not tested. |
| H40 | Closing a session's input after a completed turn ended it cleanly. Claude Code exited with status 0 within about 6 seconds, after writing its final events and killing its own background tasks, a child agent's background command included; Codex's app-server exited at once and its sandbox removed live children. Both left complete records and unchanged files. A Codex command still running at the stop added one complete `item_completed` line (status `failed`) after `task_complete`. A daemon that Claude Code's sandbox-off session detached to PID 1 survived the stop. | 2026-11-13 probe, four sessions per harness; the Claude sessions ran without the sandbox. The Claude runner now closes input and waits up to 10 seconds before it terminates the process; no CAT reader takes a rollout's last line as a turn's end. Premise P17 passes. |
| H41 | A user message that Claude Code received while a background child agent was listed was answered in the same session: in a recorded stream (Claude Code 2.1.286), a root that had replied `STARTED` and left a `local_agent` task listed printed `init`, its answer to the second message and a `result`, and the child's own background command, notification and the root's follow-up came after, ending in `idle`. `ClaudeProcessTest.steersWithinActiveTurn` replays it (`s-queued-1.jsonl`, `s-queued-2.jsonl`). The recording does not show a message that arrives at an `idle` state with a task still listed; the live E2, E3 and E5 conversations on Claude, whose second turn the driver's listed `run --background` held open, are the evidence for that case. | Two recorded timelines of the 2026-10-01 probes; Claude Code 2.1.286; one root and one child. The live conversations are the 2026-11-16 findings and left no recorded stream in the repository. |
| H42 | A Claude Code child with its own `CLAUDE_CONFIG_DIR`, started with `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` and `CLAUDE_SECURESTORAGE_CONFIG_DIR` unset and a `settings.json` that held only `{"apiKeyHelper": "cat <key file>"}`, a reference to the key rather than a copy, completed a `claude -p` turn on `haiku` and reported `apiKeySource: apiKeyHelper`. | Coordinator probe, 2026-11-23; the report states no Claude Code version. It used `settings.json`, not `--settings`, and denied the session no read of the key file, so P20 remains to be established. |
| H43 | Claude Code's documentation ranks credentials in this order: a cloud provider (`CLAUDE_CODE_USE_BEDROCK`, `CLAUDE_CODE_USE_VERTEX`, `CLAUDE_CODE_USE_FOUNDRY`), `ANTHROPIC_AUTH_TOKEN`, sent as `Authorization: Bearer`, `ANTHROPIC_API_KEY`, sent as `X-Api-Key`, the output of `apiKeyHelper`, `CLAUDE_CODE_OAUTH_TOKEN`, an `ANTHROPIC_PROFILE` profile, and the subscription login that `/login` stores; a signed-in Claude apps gateway session outranks them all. The stored login is `.credentials.json` in the configuration folder, mode `0600`, on Linux and Windows; macOS keeps it in the encrypted Keychain and writes the file only when the Keychain refuses a write. `CLAUDE_CONFIG_DIR` moves the file and keys the Keychain item to that folder. `apiKeyHelper` is a shell command whose output Claude Code sends as both `X-Api-Key` and `Authorization: Bearer`, caches for 5 minutes (`CLAUDE_CODE_API_KEY_HELPER_TTL_MS`) and fetches again after a 401 or 403 response. The `env` of a settings file reaches every subprocess. `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` removes credentials, recognized by name or by the shape of the value, from the environments of Bash commands, hooks and stdio MCP servers, removes `CLAUDE_CONFIG_DIR` too, keeps GitHub tokens and proxy settings, and on Linux runs Bash commands in their own process namespace, where `ps`, `pgrep` and `kill` cannot see host processes. The authentication page says to "configure the `apiKeyHelper` setting to run a shell script that returns an API key", and describes `CLAUDE_CODE_OAUTH_TOKEN` as "A long-lived OAuth token generated by `claude setup-token`" that "authenticates with your Claude subscription"; neither page says that a helper may return such a token, which H51 observed one doing. | `code.claude.com/docs/en/authentication.md`, `settings.md` and `env-vars.md`, read 2026-11-23, and `authentication.md` again the same day for D170; they state no Claude Code version, and none of it was observed in a session for this design. No session sets the scrub since D170, so its clauses here decide no CAT behavior. |
| H44 | Codex's configuration reference documents `model_providers.<id>.auth` as a "Command-backed bearer token configuration for a custom provider": `command`, which "must print the token to stdout", `args`, `cwd`, `refresh_interval_ms` (default 300000) and `timeout_ms` (default 5000), not to be combined with `env_key`, `experimental_bearer_token` or `requires_openai_auth`. A provider's table also takes `base_url`, `env_key` (the variable that supplies the API key), `experimental_bearer_token` (an inline token, "discouraged"), `http_headers`, `env_http_headers`, `requires_openai_auth` and `gateway_oauth`, whose `credential_export` command prints an access token. `model_provider` selects the provider, `openai` by default. `forced_login_method` takes `chatgpt` or `api`, and `cli_auth_credentials_store` takes `file`, for `auth.json` in `CODEX_HOME`, `keyring`, `auto` or `ephemeral`. A project's `.codex/config.toml` cannot set `openai_base_url`, `model_provider` or `model_providers`. | `developers.openai.com/codex/config-reference` and the Codex authentication page, read 2026-11-23; they state no Codex version, and none of it was observed with 0.170.0. |
| H45 | Both harnesses replace a subscription login's refresh token when they refresh it. Codex's CI/CD authentication guide says to keep one `auth.json` per runner or serialized job stream, "Do not share the same file across concurrent jobs or multiple machines", and that a refresh fails when "another machine or concurrent job rotated the token first". For Claude, a copy of `.credentials.json` stopped working once another copy or the user's own session refreshed the login, and Claude Code replaced a symbolic link when it saved the file. | Codex: `learn.chatgpt.com/docs/auth/ci-cd-auth.md`, read 2026-11-23. Claude: the 2026-11-08 finding that led to the shared login store (`CLAUDE_SECURESTORAGE_CONFIG_DIR`), not observed again for this design. |
| H46 | Bubblewrap 0.9.0 starts inside Claude Code 2.1.330's Linux Bash sandbox on WSL2 (kernel 6.18.58.1): `bwrap --die-with-parent --unshare-net --unshare-pid --ro-bind / / --bind <scratch> <scratch> --proc /proc --dev /dev` ran its command, a TCP connection from inside failed with "Network is unreachable", a write to a work tree file failed with "Read-only file system" and a write to the bound scratch directory succeeded. | CAT probe, 2026-11-23, one Linux host with the user's sandbox settings; receipt `h46/receipt.txt` in the session temp directory `fab0ed75-654f-4a5c-b939-08335a367474`. Another distribution, a kernel that forbids unprivileged user namespaces, or a harness version that changes its sandbox needs a recheck. The user's settings set `sandbox.allowNestedUserNamespaces: true`, which a nested session's settings do not, and a nested session's commands are refused a new user namespace ("bwrap: No permissions to create new namespace"); a Codex session's commands are refused the netlink socket that `--unshare-net` needs ("loopback: Failed to create NETLINK_ROUTE socket") (WI-163 pilots, 2026-11-25). H46 therefore holds only in a host Claude Code session with that setting. |
| H47 | When Claude Code 2.1.330 cannot start its command sandbox, the first Bash call's result is "Sandbox is enabled but failed to initialize: Failed to create bridge sockets after 5 attempts. Sandboxing is disabled for the rest of this session; restart to retry.", and Claude Code runs every later Bash call of the session without the sandbox, although the session's settings hold `sandbox.enabled: true` and `allowUnsandboxedCommands: false`. With `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` it refused every Bash call instead, with "Sandbox is required but failed to initialize". Claude Code 2.1.332 gives that form and refuses every Bash call in the same way when the session's settings hold `sandbox.failIfUnavailable: true`, as every runner session's do, without the scrub: "Sandbox is required but failed to initialize: EPERM: operation not permitted, listen '/tmp/srt-mux-74-2.sock'. Restart to retry. Running it outside the sandbox (dangerouslyDisableSandbox) is not allowed either." (WI-164 end-to-end check, 2026-11-25, `wi164-e2e/runs/check2`). The bridge sockets that the report names lie in the Claude process's `os.tmpdir()`, which is `TMPDIR`, else `/tmp`: `claude-http-<16 hex digits>.sock` and `claude-socks-<16 hex digits>.sock`, the longer name adding 35 bytes (H48); the bundle also names `srt-mux-<pid>-<n>.sock`, but the bridge sockets set the bound. Linux limits a socket path to 108 bytes with its terminating zero byte, so a `TMPDIR` longer than 72 bytes stops the sandbox; so does a shell whose own sandbox forbids Unix sockets. | Probes of the parent session `fab0ed75-654f-4a5c-b939-08335a367474`, 2026-11-23, Claude Code 2.1.330 (haiku, low), Linux on WSL2. Two P20 attempts, one from a sandboxed shell and one with a 110-byte `TMPDIR`, each failed to start the sandbox and then ran a command unsandboxed (`p20/stream-sandboxed-shell.jsonl`, `p20/stream-unsandboxed-longtmp.jsonl`, kept in that session); with a short `TMPDIR` the sandbox started (P20). The refusal under the scrub is from P22's first attempt of the same day, from a sandboxed shell. The socket names and `os.tmpdir()` were read from the 2.1.330 bundle and are undocumented. The refusal was seen for one cause only, and macOS was not probed (P28). |
| H48 | Sandbox-runtime's Linux sandbox (`src/sandbox/linux-sandbox-utils.ts` and `sandbox-manager.ts`, `main` as of 2026-11-23) bridges the sandbox's network to its proxies through `socat` with the Unix sockets `<os.tmpdir()>/claude-http-<16 hex digits>.sock` and `claude-socks-<16 hex digits>.sock`, which must fit the 108-byte socket path limit, so a temporary folder longer than 72 bytes stops the start; the bridge waits only about 600 ms for its sockets. The start also needs `bwrap` (or `sandbox.bwrapPath`) to be executable, `socat` to be found, unprivileged user namespaces (`bwrap --unshare-user --dev-bind / / true`) and a temporary folder that exists and is writable. Claude Code's changelog says that since 2.1.328 a sandbox that failed to start is reported at the next sandboxed Bash command. In the Claude Code 2.1.330 binary, `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` also removes from every command every variable whose name looks like a credential (TOKEN, SECRET, PASSWORD, KEY, AUTH and others, so `GH_TOKEN` and `GITHUB_TOKEN`), about 100 named cloud, registry and webhook variables, `SSH_AUTH_SOCK`, `GIT_SSH_COMMAND`, `GIT_ASKPASS`, `GIT_CONFIG_*`, `GH_CONFIG_DIR`, `XDG_*`, `M2_HOME`, `GRADLE_USER_HOME`, `CARGO_HOME`, `KUBECONFIG` and `DOCKER_CONFIG`; strips credentials from proxy URLs; protects `~/.gitconfig`, `~/.bashrc`, `~/.netrc`, the project's `package.json`, `.gitmodules`, lockfiles and `.env*` files from commands; forces the default permission mode unless allowed tools are declared; and disables a claude-runner feature. | The user's reading of the sandbox-runtime source and of the Claude Code 2.1.330 binary, given with the ruling on Q27 (2026-11-23); the session that recorded it could not fetch the source to read it again. The removal of GitHub tokens contradicts the documentation's statement in H43 that the scrub keeps them; since D170 no session sets the scrub, so the contradiction decides nothing and this reading stays only as the reason for Q27 and D170. Claude Code's own start logic around sandbox-runtime, such as an AppArmor probe, and the sandbox-runtime version that it bundles are not public; macOS was not read or probed. |
| H49 | On macOS, Claude Code 2.1.330 reads its stored login with `security find-generic-password -a "<account>" -w -s "<service>"` and writes it with `security add-generic-password -U`, both without naming a keychain. With a fake subscription login in a generic-password item of account `$USER` (`runner`) in the default keychain, `claude auth status` reported: (a) with no item, `loggedIn: false`; (b) with service `Claude Code-credentials` and no variable set, `loggedIn: true` and `authMethod: claude.ai`; (c) with only that item and `CLAUDE_CONFIG_DIR=<dir>`, `loggedIn: false`; (d) with `CLAUDE_CONFIG_DIR=<dir>` and `CLAUDE_SECURESTORAGE_CONFIG_DIR` set and empty, `loggedIn: true`; (e) with only an item of service `Claude Code-credentials-d5e79c05`, where `d5e79c05` is the first 8 hexadecimal digits of the SHA-256 of the string `<dir>` = `/Users/runner/work/_temp/other-config`, `loggedIn: true` with `CLAUDE_CONFIG_DIR=<dir>` and with `CLAUDE_SECURESTORAGE_CONFIG_DIR=<dir>` alone, which left `configDirectory` at `/Users/runner/.claude`, and `loggedIn: false` with neither. `security find-generic-password -s "Claude Code-credentials" -a "$USER" <keychain>` without `-w` exited 0 while the item existed. | Probe on a GitHub Actions `macos-26-arm64` runner (image 20261117.0516.1, macOS 26.7.2), 2026-11-24T02:39Z, Claude Code 2.1.330 from npm, in a throwaway keychain set as the default and in the search list, with fake credentials only; the read and write commands were read from the 2.1.330 binary. The workflow and its log were kept with the task that recorded P30, outside the repository. Untested: P30's open clauses. Since D176 (2026-11-23) no CAT code depends on this result; it stays as the record behind D172 and P30. |
| H50 | On macOS, `/usr/bin/sandbox-exec -p '(version 1)(allow default)' /usr/bin/true` exited 0 both outside any sandbox and inside an outer `sandbox-exec -p '(version 1)(allow default)'` sandbox. | The probe run of H49. Whether Claude Code's own deny-by-default macOS profile refuses the nested call is unmeasured (P27). D176 ended the probe's use for the Keychain login (P30); "Sandbox start" (D169) and P27 still rely on this row. |
| H51 | A Claude Code 2.1.330 `--print` stream-json session with its own `CLAUDE_CONFIG_DIR`, with `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` and `CLAUDE_CODE_OAUTH_TOKEN` unset, and settings `{"apiKeyHelper":"cat <file>"}` whose file held a token that `claude setup-token` printed, reported `apiKeySource` `apiKeyHelper` in its `init` event and completed its turn against `api.anthropic.com`. | Observed 2026-11-23 on Linux and reported with the user's ruling on setup tokens. Not documented: the authentication page describes `apiKeyHelper` as returning an API key (H43). Untested: the file in the session's slot with denied reads (P29, clauses (3) and (4)), a gateway, macOS and Windows. That the turn billed the subscription is inferred from the token's kind, not observed. |
| H52 | No setting, variable or flag makes Claude Code skip the macOS Keychain while the Keychain works; it uses `.credentials.json` only when a Keychain write fails or the Keychain entry is absent. `--bare` and `CLAUDE_CODE_SIMPLE` skip the Keychain but also ignore OAuth logins. | Web research, 2026-11-23: https://code.claude.com/docs/en/authentication, https://code.claude.com/docs/en/env-vars, https://github.com/anthropics/claude-code/issues/96310 and https://github.com/anthropics/claude-code/issues/93051. The absence of a setting is read from the documentation and users' reports, not from the binary. |
| H53 | A Claude refresh token works once, as the documentation of `CLAUDE_CODE_OAUTH_REFRESH_TOKEN` states. With two copies of one login, the second refresh gets `400 invalid_grant`, Claude Code then deletes its stored login, and reuse of a refresh token may revoke its whole token family. Sessions that share one store through `CLAUDE_SECURESTORAGE_CONFIG_DIR`, with one refresh lock, keep working. Concurrent sessions can still race on a refresh. | Web research, 2026-11-23: https://code.claude.com/docs/en/env-vars; copies: https://github.com/JakubKontra/claude-profile-manager/issues/50, https://github.com/anthropics/claude-code/issues/104359 and https://github.com/anthropics/claude-code/issues/80085; sharing: https://github.com/anthropics/claude-code/issues/79223 and https://paddo.dev/blog/three-seats-one-mac/; the race: https://github.com/anthropics/claude-code/issues/48786. Users' reports apart from the single use; not observed by CAT. |
| H54 | Claude Code's Keychain service suffix is the first 8 hexadecimal digits of the SHA-256 of the exact folder string, NFC-normalized, with no `~` expansion and no canonicalization: a trailing slash selects another item. | Web research, 2026-11-23: https://github.com/anthropics/claude-code/issues/79223, users' reports; the naming is undocumented, and CAT recorded only the plain hash of one folder string (H49). Since D176 (2026-11-23) no CAT code depends on it; it stays as the record behind D172 and P30. |
| H55 | Codex 0.172.0 runs a custom model provider's `auth` command lazily, with no timer: when it holds no token, on a request when the cached token's age has reached `refresh_interval_ms` (default 300000; 0 means only after a 401), and once after an HTTP 401, in the `ExternalRefresh` step of its unauthorized recovery, after which it retries the same request. Over HTTP and server-sent events the retry covers the request; over a websocket only the handshake is covered; an error in the middle of a stream is not recovered, and an HTTP 403 never runs the command. A provider that points at `https://chatgpt.com/backend-api/codex` with an explicit `base_url`, an `auth` command and no `requires_openai_auth` is configurable, and the `ChatGPT-Account-ID` header must then come from `http_headers`; whether the backend accepts that route is not confirmed. | Codex `rust-v0.172.0` source and issue reading, 2026-11-25; paths as the research summary records them, relative to the Codex source tree; nothing here was observed on a running Codex. Files: `external_bearer.rs` lines 35 to 67 (when the command runs), `client.rs` `stream_responses_http` (the retry), `provider.rs` `is_recoverable_auth_error` (which errors recover). The research also lists openai/codex#48303, #39578 and #62688 and codex-plugin-cc#789 as related reports. |
| H56 | Codex 0.172.0 refreshes a ChatGPT sign-in in `auth.json` when the access token's expiry, read from its JWT, is within 5 minutes (or, with no expiry, when `last_refresh` is more than 8 days old) and after an HTTP 401, which first reloads the file and then refreshes. Its authentication manager has no timer, but the app-server's model-refresh worker asks for the login every 270 seconds, so an idle app-server, and probably the interactive interface, refreshes before expiry; the access token lives about 10 days (third-party report only). A running instance re-reads `auth.json` only before its own refresh (a guarded reload), after a 401 or on an explicit reload; no watcher exists, and `auth.json.lock` serializes writes only. A nested Codex whose `CODEX_HOME` holds a ChatGPT `auth.json` would refresh it. | Codex `rust-v0.172.0` source and issue reading, 2026-11-25; paths as the research summary records them, relative to the Codex source tree; nothing here was observed on a running Codex. `login/src/auth/` (the manager, the reload and the lock) and the app-server's `models_refresh_worker`. |
| H57 | Codex 0.172.0 keeps a ChatGPT sign-in, when `cli_auth_credentials_store` is `keyring` or `auto`, in the operating system's store: the direct backend (macOS and Linux) in an item whose service is `Codex Auth` and whose account is `cli\|<h>`, `<h>` being the first 16 hexadecimal digits of the SHA-256 of the canonical `CODEX_HOME`, and whose value is the whole `auth.json` content, refresh token included; the secrets backend (feature `secret_auth_storage`, the Windows default) in a keyring item whose service is `codex` and whose account is `secrets\|<h>` and that holds an age passphrase, with the sign-in in `CODEX_HOME/secrets/codex_auth.age`. `auto` tries the keyring first and falls back to `auth.json`, and a successful keyring save deletes `auth.json`. Access: a macOS item created through `SecKeychainAddGenericPassword` trusts only the creating application (the signed `codex`, team 2DC432GLL2) and its partition list, so another binary prompts, often for the login-keychain password, "Always Allow" persists only for a stable designated requirement, headless and SSH readers fail (openai/codex#38691), and the same signed `codex` reads silently; GNOME Keyring has no per-application gate once unlocked, KWallet and KeePassXC may prompt, and under WSL2 or without D-Bus `auto` falls back to the file; a Windows credential read needs no prompt for the same user's interactive session, and a network logon has no credential set. The Seatbelt sandbox denies `securityd` without network access and allows it with it; a Linux sandbox with restricted network denies the socket connection, and one with full network and full read can reach the session bus. | Codex `rust-v0.172.0` source and issue reading, 2026-11-25; paths as the research summary records them, relative to the Codex source tree; nothing here was observed on a running Codex. `login/src/auth/storage.rs` lines 307 to 320 and 386. |
| H58 | Codex 0.172.0's app-server method `getAuthStatus` (version 1, deprecated), called with `includeToken`, returns the access token or API key, and the process that serves it may refresh: `refreshToken` true forces a refresh, and otherwise its proactive `auth()` refreshes a token near expiry. Codex's only mode in which a nested instance does not refresh is the internal `chatgptAuthTokens` mode, where the host supplies tokens in memory and answers `account/chatgptAuthTokens/refresh` (unstable); any other Codex that loads the shared store becomes a refresher, since no read-only mode exists. | Codex `rust-v0.172.0` source and issue reading, 2026-11-25; paths as the research summary records them, relative to the Codex source tree; nothing here was observed on a running Codex. |
| H59 | Codex 0.172.0 keeps a hook's trust in the hook's `[hooks.state."<key>"]` table of `config.toml` as `trusted_hash`, the hook declaration hash, and `trusted_content_hash`, a hash of the plugin's installed content that is the same for every hook of a plugin version and does not change when the same files are in another folder. A table with the current `trusted_hash` and no content hash lists the hook as `trusted`, one with the current `trusted_hash` and another content hash as `modified`, and a hook without a table as `untrusted`. The app-server's experimental `hooks/list`, with `cwds`, returns each hook's `key`, `source`, `pluginId`, `sourcePath`, `trustStatus` and `currentHash`, which is `<trusted_hash>/<trusted_content_hash>`. The app-server has no method that sets a hook's trust; `config/value/write` and `config/batchWrite` write any setting. It ends when its input closes, without answering a request that it has not answered yet, and sends notifications, such as `configWarning`, between its responses. | CAT probes, 2026-11-26, in a fixture Codex home holding a copy of CAT 1.0+b68257410f0e8, and the user's change by hand after installing that version (both hashes written, all three hooks `trusted`); the schema of `codex app-server generate-json-schema --experimental`. Codex documents neither hash's algorithm, so CAT takes the content hash from `hooks/list`. Revalidate when Codex changes its hook trust. |
| H60 | codex-cli 0.160.0+41, a build of Codex 0.160.0 that a user's PATH can hold beside Codex 0.172.0, keeps no content hash: its app-server's `hooks/list`, with `cwds`, lists each hook's `currentHash` as the declaration hash alone (`sha256:<64 hexadecimal digits>`), the same declaration hash that Codex 0.172.0 lists, and lists a hook whose `[hooks.state."<key>"]` table holds the current `trusted_hash` as `trusted` whether the table holds no `trusted_content_hash`, the current one or another. It answers `initialize` with the experimental API and the `initialized` notification without `params` as Codex 0.172.0 does. | CAT probes, 2026-11-26, in a disposable Codex home holding a copy of CAT 1.0+bcdc2afbb4d02, with both programs, after an update whose installer ran this program from the policy that a first install of 2026-11-07 recorded and printed that Codex did not list CAT's three hooks with the hash that CAT trusted. Revalidate when CAT supports another Codex build. |

## 12. Premise gates

Each gate must pass before code that depends on it is accepted. A failed gate selects its fallback, which `plan.md`
records with the evidence.

| ID | Premise to establish | Fallback if it fails | Result |
|---|---|---|---|
| P1 | When the driver runs as a Codex host command, ESC writes `turn_aborted` to the host thread's rollout within seconds, and the driver can read it. | Codex slices shrink to 2 minutes, so ESC stops admissions within one slice. The status documents the latency. | Passed 2026-10-01 (H11). |
| P2 | Without the sandbox, Claude ESC still stops the command and its descendants. | Make P3's transcript watcher mandatory. | Passed 2026-10-01 (H12). |
| P3 | The host Claude transcript receives an interrupt record promptly. The driver can find it using `CLAUDE_CODE_SESSION_ID` and the Claude configuration directory, which defaults to `$HOME/.claude` when `CLAUDE_CONFIG_DIR` is unset. | If P2 also fails, use 2-minute slices and document the latency. | Passed 2026-10-01 for the default directory (H13). The session ID was set, and the transcript recorded the interrupt about 100 ms after ESC. |
| P4 | Both harnesses expose rate-limit utilization and reset times through the runner's harness events. | React only to rate-limit rejections, and say so in the volume warning. | Passed (H14). |
| P5 | Both harnesses expose per-session token usage. | Omit token statistics. | Passed (H15). |
| P6 | CAT can tell a subscription login from an API key in each harness's credentials. | Show the authentication warning unconditionally. | Passed on the documented fields; one login kind per harness observed (H16). Inside a Claude run the class comes from the runner's `CAT_HOST_LOGIN`; a macOS Keychain login without a readable store file is `unknown` unless an API-key variable is set. |
| P7 | In trials, child completion, recursive and parallel children, child worktree merges and cancellation are observable enough to reconcile. | Record observation limits; an affected trial gets no invented label. | Partly passed (H17–H19): completion and parallelism are observable once the runner waits for children (§3.2); H24 later observed Claude grandchildren. Codex trials could not create child worktrees under the runner's sandbox (H18); since `d97383fb6b` they can except on Windows, which stays a limit recorded in §3.2. H18's Linux check of 2026-10-26 established Codex child-worktree creation and merging; the unverified interruption and reconciliation clauses remain, so the later observations do not establish every P7 clause. |
| P8 | Runner harness processes are descendants of the driver, so killing the driver leaves no live harness session. | Reconciliation terminates orphans recorded through `NestedSessionManager.recordHarnessProcess`. | Passed for Claude, failed for Codex (H20). Fallback applied in §3.8. |
| P9 | CAT can observe which prompt sources a nested session loaded. | Derive loading from documented rules, and record the limit. | Failed for instruction files (H21). Fallback applied in §6.1. |
| P10 | Codex lets a command run for the slice budget, and reports what happens when a command exceeds its limit. | Shorten Codex slices to fit the observed limit. | Passed for the 8-minute slice; no limit was reached in 662 seconds, so the over-limit behaviour is unobserved (H22). |
| P11 | Judge sessions read the evidence read-only and return schema-valid results reliably in both harnesses. | Measure the invalid-output rate. Retries of the same logical trial cover the rate if it is low; otherwise the judge profile cannot be confirmed. | Passed with the §3.1 extraction rule (H23). |
| P12 | Claude Code's documentation names the model aliases a user can select and the reasoning efforts each one accepts. | Ship the aliases with every documented effort level, and record as a limitation that an unsupported combination fails its first trial as an infrastructure failure. | Partly verified in E1. Three prompt tests certified on `haiku/low`, and the delivered certificate records `claude-haiku-5-5`. Optimizer trials for `opus`, `sonnet` and `fable` remain unverified. Claude Code 2.1.287: `claude --help` names `opus`, `sonnet` and `fable` and the efforts low to max; `haiku` is named only in the changelog, and the local model-catalog cache (`~/.claude/cache/model-catalog/`, undocumented) gave it no effort options. Claude Code 2.1.305 (2026-10-21): the catalog maps `haiku` to `claude-haiku-5-5` with the efforts low to max. CAT ships these as its inventory resource and does not read the cache at run time. |
| P13 | Each runner can start a session under a requested model and effort, and the harness events report the model and effort that ran. | A runner that cannot select a profile tests only its default profile, and the proposal says so. | Codex E1 observed the requested `gpt-6-luna/low` profile. Claude Code E1 requested `haiku/low` and observed `claude-haiku-5-5`. The native Claude Code records do not independently report the effort used, so that observation is still open. |
| P14 | Reasoning effort changes compliance with the same prompt on the same model, so effort must stay a dimension of the profile set (§6.6). | If no difference is detected, effort stays in the profile set: a test that fails to reject equal rates does not show that they are equal. Only an equivalence test with a stated margin could support testing fewer efforts, and only for the kind of rule tested. | Holds (H27, H28). H27: a fixture with conflicting rules on `gpt-6.1-sol`, passing 25% of trials at low and 95% at xhigh (p ≈ 2.2 × 10^-6). H28: a rule without a conflict on `gpt-6-luna`, 20% at low and 75% at xhigh (p ≈ 0.0006), mostly through whether the model read the docs. H26, at a floor and a ceiling, was inconclusive. Effort stays in the profile set. |
| P15 | A candidate developed only in one cell, the weakest model at its lowest effort, once it passes the commit gate there (§2.7), also has a high rate under stronger models and higher efforts. Development samples only that cell (§6.6, user ruling, 2026-10-04); the user chooses whether certification covers only that cell or more cells. The weakest model is the least capable by advertised capability. | Certifying every cell (§6.6) finds a cell where it fails, which then becomes a development cell. | Holds for the read-file rule (plan §4): P15 chose gpt-6-luna by the fewest incumbent baseline passes, and Codex advertises it as its model for easier tasks; a candidate (p15-28) that passed the commit gate under gpt-6-luna at low effort then passed 148 of 148 trials in each of the 14 other Codex cells, but later failed certification on held-out test cases. Its successor p15-60 passed the commit gate in the same cell and then certified in all 15 cells and tasks by the optimizer's own rule (§2.3, §2.4; attempt 1, α 2%, 1,729 runs, 4 failures, none leaving a category below); no 14-cell benchmark was run for p15-60. One prompt file does not show it for every prompt file, which is why weakest-only certification claims nothing about the other cells. |
| P16 | A command that the host's shell tool runs in the background keeps running when the user presses ESC during a later turn, so the background driver can ignore host interrupts and only `stop` or the session's end stops it. | If ESC kills a background command in some host, the skill uses the foreground slices on that host and says why. | Passes (H38), with one run per harness; Codex's shared daemon untested. |
| P17 | A fully tool-decided trial that ends between turns leaves a complete trial record in both harnesses: the runner stops the session after a completed turn with no partial turn, no orphaned child and no change to the files that the settled assertions read. | If a harness leaves a child or a half-written record, the trial ends early only after that harness's session has ended on its own, and the saving falls to nothing there. | Passes (H40): closing a session's input after the turn is the clean stop in both harnesses. A detached daemon outside the runner's sandbox would survive, which the trial's sandbox and process group must prevent. |
| P18 | Claude Code keeps a session's ID when `claude --print --input-format stream-json --resume <id>` continues it in the same `CLAUDE_CONFIG_DIR` and working directory after its process was killed mid-turn: the `init` and `result` events and the session's commands report the same `session_id`, the same transcript grows, and the earlier turns are in its context. | Claude runs are not resumable: an interrupted Claude run's slot is kept only for collection, and the user rules on campaign recovery. | Passed 2026-11-19 on Claude Code 2.1.326 (haiku, low). A runner conversation's session was resumed with the runner's own command plus `--resume <id>` and no `--fork-session`, killed with SIGKILL after 15 content deltas of a long reply, and resumed twice more. Every `init` and `result` event, and `$CLAUDE_CODE_SESSION_ID` in a command, gave the same ID; the one transcript grew from 30 to 74 lines and no other appeared; the session recalled the number and fruit of its first turn. The killed turn's prompt stayed in the transcript unanswered, and the next resume added the assistant message `No response requested.` before the new prompt. |
| P19 | Codex app-server `thread/resume`, from a new app-server process with the same `CODEX_HOME`, continues a non-ephemeral thread whose app-server was killed mid-turn under the same thread ID, permission profile and workspace roots: the response and the commands' `CODEX_THREAD_ID` carry the same ID, and the profile still denies what it denied. | Codex runs are not resumable: an interrupted Codex run's slot is kept only for collection, and the user rules on campaign recovery. | Passed 2026-11-19 on codex-cli 0.170.0 (gpt-6-luna, low). A runner conversation's thread, started under the profile `cat-denied-reads` with the project as its only workspace root, was resumed through the run's recorded bwrap command, with and without `permissions` and `runtimeWorkspaceRoots` (both in the experimental `ThreadResumeParams`), and again after a SIGKILL at a command's start. Each response named the same thread, `cat-denied-reads` and the project root; in each turn `CODEX_THREAD_ID` was the same, a read of the run's `home/sessions` was denied, a write in the project passed and one outside it failed on a read-only file system. A control resume naming `cat-runner` could read `home/sessions`, so the named profile, not the mount, made the denial, and a resume applies the profile it names. Every `turn_context` record of the one rollout had the same sandbox and permission fields. |
| P20 | Claude Code 2.1.330 runs an `apiKeyHelper` that the runner copied from a source home into the session's own `settings.json`, wrapped to run with the source home as its home folder, outside the command sandbox and the `Read` deny rules: in a `--print` stream-json session whose `CLAUDE_CONFIG_DIR` is its own, with `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_BASE_URL`, `CLAUDE_CODE_OAUTH_TOKEN` and `CLAUDE_SECURESTORAGE_CONFIG_DIR` unset, a helper that prints a key file named by a `~/` path, and the key file, with mode `0600`, in `sandbox.filesystem.denyRead` and `permissions.deny`, the `init` event reports `apiKeySource` `apiKeyHelper`, the turn completes, a command that reads zero bytes of the key file is denied, and the command's environment holds none of those variables. | If the wrapped helper does not run, the runner copies it unwrapped and a source helper that relies on `~` is refused, naming the setting. If the helper cannot read a file that the session's commands are denied, a source home whose helper names such a file is refused and the user rules again; CAT does not lift the denial. | Passed 2026-11-23 on Claude Code 2.1.330 (haiku, low), from a shell in which Claude Code's command sandbox started; the receipts (stream, prompt, session settings and the Claude process's variable names, under `p20/`) are kept in the parent session `fab0ed75-654f-4a5c-b939-08335a367474`. A session with its own `CLAUDE_CONFIG_DIR`, the five variables unset, CAT not installed and the source helper `cat ~/secrets/anthropic-api-key` wrapped as `env HOME='<source home>' sh -c '…'` reported `apiKeySource` `apiKeyHelper` and completed its turn while `sandbox.filesystem.denyRead` and a `Read` rule in `permissions.deny` both listed the key file, so the helper runs outside the sandbox and the permission rules. The sandbox started, and the first command ran inside it and found no `ANTHROPIC_` or `CLAUDE_CODE_OAUTH` variable (`exit=1`). All three `head -c0` forms of the `0600` key file, by each of the two denied paths and through a shell variable, were denied by the permission check, which runs before the sandbox, so the sandbox's own denial of the file was not exercised. Neither fallback applies. Two earlier attempts the same day did not start the sandbox (H47). |
| P21 | With `ANTHROPIC_BASE_URL` set to the user's local subscription gateway and its token given by an `apiKeyHelper` from `--settings`, Claude Code 2.1.330 sends the helper's value in a form that the gateway accepts: the turn completes through the gateway, `init` reports `apiKeySource` `apiKeyHelper`, and the gateway's own record, if it keeps one, shows the request. | If the gateway rejects the helper's value, the runner passes the token in `ANTHROPIC_AUTH_TOKEN` in the Claude process's environment with `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1`, which needs P22; if neither works, the user rules again. | Superseded by P29 (2): since D170 of 2026-11-23 a source's `ANTHROPIC_AUTH_TOKEN` reaches the gateway through the session's `apiKeyHelper`, which this premise asked about, and its fallback, the token in the Claude process's environment with the scrub, is withdrawn. |
| P22 | With `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN` and `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` in its environment, Claude Code 2.1.330 authenticates with the token, and a Bash command's environment holds none of those variables. CAT's installed `SessionStart`, `SubagentStart` and `PostToolUse` hooks run, find Claude's configuration folder as `.claude` in their home folder, although the scrub removes `CLAUDE_CONFIG_DIR` (H43), receive `CAT_NESTED_SESSION`, `CAT_HOST_LOGIN` and the request-session variables, and give their context as without the scrub. CAT's commands that a session runs work in the scrub's process namespace. | If a CAT hook or command fails or loses a variable that it needs, a source home whose Claude credential is a token in `env` is refused until the user rules again; the runner does not pass the token to commands. | Passed 2026-11-23 on Claude Code 2.1.330 (haiku, low), from a shell in which Claude Code's command sandbox started; the receipts (stream, prompt, session settings, the variable names of the commands and of the Claude process, and each hook's environment under `p22/hook-env/`) are kept in the parent session `fab0ed75-654f-4a5c-b939-08335a367474`. A wrapper gave the Claude process `ANTHROPIC_API_KEY`, which it held, and `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1`; `init` reported `apiKeySource` `ANTHROPIC_API_KEY` and the turn completed. With CAT 1.0+befb3c3ddcf3b loaded through `--plugin-dir`, every Bash command ran sandboxed: the first found no credential variable (`exit=1`), `head -c0` of the key file was denied by the permission check, `"$CAT_REQUEST_SESSION" --help` printed its usage line and exited 0, and a command saw `HOME` as the session's home and `CLAUDE_CONFIG_DIR` unset, while `ps -e \| wc -l` printed 5, so the commands ran in a process namespace of their own. Diagnostic `SessionStart`, `SubagentStart` and `PostToolUse` hooks all ran, and each received `HOME` as the session's home, no `CLAUDE_CONFIG_DIR`, all five of `CAT_NESTED_SESSION`, `CAT_HOST_LOGIN`, `CAT_SESSION_REQUESTS`, `CAT_REQUEST_SESSION` and `CAT_REQUEST_SESSION_SHELL`, and no credential variable; CAT's `SessionStart` context reached the session. That CAT version installs `SessionEnd`, not `PostToolUse`. Neither fallback applies. Obsolete since D170 (2026-11-23): no session sets the scrub or holds a token in its Claude process's environment, so no CAT code depends on this result. |
| P23 | Codex app-server 0.170.0 started with `CODEX_API_KEY` in its environment, no `auth.json` in its `CODEX_HOME` and no `forced_login_method` authenticates with that key and sends model requests to `api.openai.com`, and with `openai_base_url` set it sends them to that URL's host with the key as its bearer token; a command's environment under the session's `shell_environment_policy` holds no `CODEX_API_KEY`, and neither does a hook's. | Needed only if P24 fails. If the app-server ignores the variable as well, `--api-key` and `--gateway` are unavailable for Codex until the user rules again. | Not needed after D163's revision of 2026-11-23: a session's Codex reads the source home's `auth.json` and provider settings, and no key reaches it in `CODEX_API_KEY`. |
| P24 | Codex app-server 0.170.0, with a session `config.toml` that selects a custom model provider copied from a source home, (1) runs the provider's `auth` command, wrapped to run with the source home as its home folder, in its own process outside the command sandbox and the permission profile's denied reads, while a session command that reads zero bytes of the command's key file is denied; (2) with `env_key` naming a variable of the app-server's environment that the `shell_environment_policy` excludes, authenticates with it, while neither a command's nor a hook's environment holds it; (3) authenticates through `env_key` with a token that the source provider held in `experimental_bearer_token`, as with the inline token; and serves the same models and tools under each as under the built-in `openai` provider. | If (1) fails, a source home whose token command names a file that the commands are denied is refused and the user rules again. If (2) or (3) fails, a source provider that uses that setting is refused, naming it, until the user rules again. | Run 2026-11-25 with Codex 0.172.0 (`gpt-6-luna`, low) against the user's local gateway, with the user's API-key `auth.json` as the key file. (1) **Passed**: the wrapped token command ran as a child of the app-server, in its mount namespace, with the source home as `HOME`, read the key file that the session's profile denies, and every request carried its key; a session command reading zero bytes of the key file was denied. (2) **Failed** on the hook clause: authentication through `env_key` worked and commands lacked the variable, but every hook's environment held it, with and without `shell_environment_policy.inherit = "core"`. (3) **Passed**: a token moved from `experimental_bearer_token` into `env_key` authenticated as the inline token did (hooks again held the variable). Models: the same 14 ids under every provider. Tools: the same 14 names, but the built-in `openai` provider's `exec` tool also documents a web-search tool that no custom provider offers. The fallback of (2) applied to `env_key`, `env_http_headers` and the inline secrets whose move used them until the user ruled on 2026-11-25 that `env_key` and inline bearer tokens move into the session's key file behind a token command, the route of (1), and that header secrets stay refused, which the ruling of 2026-11-25 on all login types later ended by a forwarder (§8 "Codex authentication"; D163; P34). (4) A hook's command, like a session command, reads zero bytes of the session's key file and of its `auth.json`: not run; if it fails, the user rules again on hooks that can read a session's credential. Receipt: `.cat/sessions/cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce/temp/p24/receipt.md`. |
| P25 | A Codex session whose CAT model provider names the user's local gateway as its base URL and gets the gateway token from its token command, or under P24's fallback whose `openai_base_url` names the gateway and whose `CODEX_API_KEY` holds the token, completes a turn through the gateway. | `--gateway` is unavailable for Codex until the user rules again. | Not needed after D163's revision of 2026-11-23: the session uses the gateway settings of the source home as the user's own Codex does. |
| P26 | Codex 0.170.0 started with a copy of a source home's ChatGPT `auth.json` in its `CODEX_HOME`, with no `CODEX_API_KEY`, `OPENAI_API_KEY` or `openai_base_url`, authenticates with the copy and sends model requests to `chatgpt.com`; it reads and refreshes the copy outside the command sandbox, while a session command that reads zero bytes of the copy is denied. When Codex refreshes one copy's tokens, the source file and the copies of other sessions started from it stay usable. | None needed: the ruling on Q22 in `plan.md` WI-159 (D163) refuses a ChatGPT sign-in, so no session uses a copy of one, until a premise shows that concurrent Codex processes can share one `auth.json`. | Not run, and not required while that refusal holds. Codex's CI/CD guide says that a refresh rotates the refresh token and forbids sharing one `auth.json` among concurrent jobs (H45), which predicts that the refresh part fails. Superseded 2026-11-25: D163's revision keeps every ChatGPT `auth.json` out of a session, so no session uses a copy and this premise is never run (P31 replaces it). |
| P27 | On macOS, `sandbox-exec` with a profile that CAT writes starts a Java program from CAT's bundled runtime, outside any sandbox, as the runner and the request server start it (narrowed by user ruling, 2026-11-25, since check programs no longer start inside a session's sandbox; it needs no model and runs on a GitHub-hosted macOS runner), and denies it the network, every write outside its scratch directory and the reads that the profile denies, while the program reads its input directory and the runtime. | Refuse proposals with a check program on macOS, as on native Windows, and say so in the refusal. | Passed 2026-11-25 on GitHub-hosted macOS runners, image macos-26-arm64 and macos-26-intel, in Build run 45720661607 at `82f7be6bf`: `CheckProgramSeatbeltTest` ran 6 tests with none skipped. They cover the launch through `sandbox-exec`, printing the input, a refused public connection, refused writes outside the scratch directory, refused reads of denied directories, and a scratch write. `SeatbeltProfileTest` ran 9. The Java program ran on the JVM that runs the tests, Zulu 27.0.1.1+4 (Zulu 27.30.201, the latest Zulu 27 build; `setup-java` reports it as 27.0.1+1.4), which is what CAT's launch uses (`java.home`). The release's jlink runtime is linked from that same JDK in the same job, so the provider and version match. Logs: `.cat/sessions/cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce/temp/ci-fix/macos-*-82f7be6bf.log`. |
| P28 | When Claude Code 2.1.330's command sandbox fails to start in a session without `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB`, (1) the result of the session's first Bash call is H47's report, both for a `TMPDIR` longer than 72 bytes and from a shell that forbids Unix sockets; (2) it is measured whether a Bash call that the model issued in the same assistant message as that call runs outside the sandbox before the runner, reading the report from the stream, can stop the session; and (3) no Bash call of a later assistant message runs. | If (1) fails, the runner recognizes the report in the form and at the call that the recording shows, and if no Bash result reports the failure, the user rules again. If (2) shows a call that ran, D169's known limitation stands as stated and `docs/security-model.md` states it. If (3) fails, stopping on the report does not confine the window to one message, and the user rules again. | Run 2026-11-25 with Claude Code 2.1.332 (haiku, low), the user's setup token as `CLAUDE_CODE_OAUTH_TOKEN` in place of P20's API key, one run per cell. (1) **Passed in frame**: with an 80-byte `TMPDIR` the first Bash result is H47's bridge-socket report verbatim; from a shell whose Unix sockets fail with `EPERM` (a seccomp emulation, because this host's tool sandbox allows them) it is `Sandbox is enabled but failed to initialize: EPERM: operation not permitted, listen '<tmp>/srt-mux-<pid>-<n>.sock'. Sandboxing is disabled for the rest of this session; restart to retry.`, so the fallback applies: the runner recognizes the frame `Sandbox is enabled but failed to initialize: <reason>. Sandboxing is disabled for the rest of this session; restart to retry.` at the first Bash result, whatever the reason. (2) **Measured**: without a stop, the other two calls of the same message ran unsandboxed; with a watcher that read the stream and stopped the process group at the report (gone in about 0.6 s), neither ran and the stream ended after the first result, so D169's limitation stands as observed but was not seen to occur. (3) **Passed** with that stop: no call of a later message ran (without a stop, a retry and the fourth call ran unsandboxed). Receipt and streams: `.cat/sessions/cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce/temp/p28/`. |
| P29 | Claude Code 2.1.330 authenticates through a key file that the runner wrote, with no credential variable and no `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB` in its Claude process's environment: in a `--print` stream-json session whose `CLAUDE_CONFIG_DIR` is its own, with `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, `CLAUDE_CODE_OAUTH_TOKEN` and `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB` unset, and session settings whose `apiKeyHelper` is `cat` with the absolute path of `cat-api-key` in that folder, a file of mode `0600` that holds the token's bytes as the source `env` held them and that `sandbox.filesystem.denyRead` and a `Read` rule in `permissions.deny` list: (1) with an Anthropic API key in the file, the `init` event reports `apiKeySource` `apiKeyHelper` and the turn completes against `api.anthropic.com`; (2) with the bearer token of the user's local subscription gateway in the file and `ANTHROPIC_BASE_URL` naming that gateway in the Claude process's environment, the turn completes through the gateway; (3) in each session, a command that reads zero bytes of the key file, by its path and through a shell variable, is denied, and neither the command's environment nor the Claude process's environment, as `/proc/<pid>/environ` shows it to a command that can read it, holds one of the four variables or the token's value; (4) with a token that `claude setup-token` printed in the file, the `init` event reports `apiKeySource` `apiKeyHelper` and the turn completes against `api.anthropic.com`. | If (1) fails because the helper cannot read the file in the session's `.claude` folder, the runner writes it in the slot outside the isolated home, still denied, and P29 runs again; if it fails otherwise, a source whose selected credential is `ANTHROPIC_API_KEY` is refused, naming the setting, until the user rules again. If (2) fails, a source whose selected credential is `ANTHROPIC_AUTH_TOKEN` is refused, naming the setting, until the user rules again. If (3) fails, every source whose selected credential is a token is refused until the user rules again. If (4) fails, a source whose selected credential is `CLAUDE_CODE_OAUTH_TOKEN` is refused before a capacity slot, with status 2, naming the setting and the two ways in which a subscription still reaches a session, the stored login, which the runner shares, and a gateway with `--gateway-login-class subscription`, until the user rules again. No fallback sets the scrub or puts a token in an environment. | Not run. Clause (4)'s token and helper were observed outside P29's setup, without the slot's file or its denied reads (H51). Run it as P20 was run, from a shell in which Claude Code's command sandbox starts. P20 showed that a wrapped source helper reads a denied file of the source home; P29 differs in that the runner writes the file into the session's own folder, the helper is CAT's unwrapped `cat`, and the value is a source token, and a helper's value has never been sent to the user's gateway (P21). Native Windows, where only Claude judges run, is not covered. |
| P30 | On macOS, Claude Code 2.1.330 finds its stored login in a generic-password item whose account is the user name and whose service is `Claude Code-credentials` when `CLAUDE_SECURESTORAGE_CONFIG_DIR` is set and empty or when neither it nor `CLAUDE_CONFIG_DIR` is set, and otherwise `Claude Code-credentials-<h>`, where `<h>` is the first 8 hexadecimal digits of the SHA-256 of the folder string that `CLAUDE_SECURESTORAGE_CONFIG_DIR`, or else `CLAUDE_CONFIG_DIR`, holds; and `security find-generic-password -a <account> -s <service>` without `-w` exits 0 when the item exists, without reading its secret. | A recording that names items otherwise changes the runner's derivation to match it, and until then a Keychain-only source home is refused or its session's first turn fails, as §8 "Keychain login on macOS" states. (1) Closed by users' reports (H54), not by a recording: Claude Code NFC-normalizes the folder string and applies no other normalization, so a trailing separator, a symbolic link or `~` gives another item; the runner hashes the exact string that it passes, NFC-normalized, so the session reads the item that the runner checked, and a login made under another spelling of the folder is refused as having no item. Open clauses, none run: (2) A locked login keychain: whether the check exits 0 and whether the session's Claude Code then reads the secret; a non-zero status is refused with the unlock advice, and a check that passes while the read fails ends the first turn with Claude Code's authentication error. (3) The access prompt when a program other than the item's creator reads it: if the session's Claude Code meets one, its read fails or waits and the turn fails as in (2); if the runner's check meets one, the user rules again. (4) Keychains other than the default: both the check and Claude Code search the user's keychain search list, so an item in a listed keychain is found by both and one outside the list is refused as having no item. (5) The exit status for a missing item, which the probe did not record: 44 is the low byte of the Security framework's `errSecItemNotFound` (-25300); any other non-zero status is refused as a Keychain that did not answer, so a different status changes only the refusal's wording. (6) Whether a command in a session's macOS sandbox can read the item's secret, for example with `security find-generic-password -w`, since Claude Code itself reads and writes the item through `security` (H49): if it can, a source whose selected credential is a Keychain login is refused for sandboxed sessions until the user rules again. (7) Whether a folder in `CLAUDE_SECURESTORAGE_CONFIG_DIR` outranks a different folder in `CLAUDE_CONFIG_DIR`, as the session's environment needs, which is inferred from case (d) of H49: if not, the session finds no item and its first turn fails, and a source whose store is a folder is refused until the user rules again. (8) Whether Claude Code takes the account from `USER` or from the operating system's account record when they differ: the runner then uses the source that the recording shows; a mismatch fails the check or the login, never selects another account. (9) Where Claude Code reads `.credentials.json` on macOS, written when the Keychain refused a write, while `CLAUDE_SECURESTORAGE_CONFIG_DIR` is empty: if not in the source's `.claude` folder, a session that relies on that file fails its first turn with Claude Code's authentication error, and the user rules again. | Passed 2026-11-24 (H49) on macOS 26.7.2 arm64 with Claude Code 2.1.330, from fake credentials in a throwaway default keychain; clause (1) closed by users' reports (H54); clauses (2) to (9) not run. Obsolete since D176 (2026-11-23): sessions no longer use a `/login` login, so the runner neither derives a Keychain service nor runs `security`, and no CAT code depends on this result or on its open clauses. |
| P31 | Codex 0.172.0 with a `CODEX_HOME` that holds no `auth.json`, `cli_auth_credentials_store` set to `ephemeral` and a provider whose `base_url` is `https://chatgpt.com/backend-api/codex`, `supports_websockets` is `false`, `http_headers` carries the account ID of a ChatGPT sign-in and `auth` prints that sign-in's access token, read from its `auth.json` and from its keyring entry in turn, (1) completes a turn on `gpt-6-luna` at low effort, with the same models and tools as P24's finding, and (2) leaves its `CODEX_HOME` without an `auth.json`, the keyring without a new item and the source's `auth.json` byte-identical to a copy taken before, with the top Codex closed. | The forwarder of P34 (2) adds the access token and the account ID to requests that it passes on to `https://chatgpt.com/backend-api/codex`. If that fails too, a ChatGPT sign-in is refused, naming this premise, as before D163's revision of 2026-11-25, until the user rules again. | Not run. It needs a ChatGPT sign-in that the user prepares in a disposable source home, because a refresh of a shared sign-in invalidates the others (H45, H56). H55 records that the route is configurable and that the backend's acceptance is unconfirmed. |
| P32 | The request server reads a ChatGPT sign-in from the keyring without a prompt and without changing the item or its access list: (1) on Linux, with the Secret Service unlocked, the item of H57 parses as an `auth.json`; (2) on Windows, the credential of H57 and the file `secrets/codex_auth.age` decrypt to one; (3) on macOS, a short-lived `codex app-server` of the user's signed binary, started by a process outside any sandbox, answers `getAuthStatus` with `includeToken` true and `refreshToken` false with the access token and no Keychain prompt, the top Codex still runs on its login afterward, and it is recorded whether the process refreshed the token. | A platform whose clause fails refuses a keyring login, naming the platform, the keyring and the source's `config.toml` setting `cli_auth_credentials_store = "file"` that the user may choose, until the user rules again; the other platforms are unaffected. | Not run on any platform. It needs a keyring sign-in that the user prepares in a disposable source home on each platform; clause (3) needs a Mac. Native Windows starts no request server (§8 "The request server"), so clause (2) concerns a Windows host only if a later ruling lets one start. |
| P33 | Codex 0.172.0, whose provider's `auth` command prints a token that a fixture model service rejects with HTTP 401 and then, on the command's next run, a token that it accepts, over HTTP and server-sent events, runs the command a second time after the 401, retries the same request with the new token and completes the turn without an error event, and a rejection that no new token follows ends the turn with an error that carries the service's status. | The nested turn whose served sign-in has expired fails with the refusal that names the top login, and one that meets a token that has not expired but is rejected fails with Codex's own 401 error (§8 "Expiry"; user ruling, 2026-11-29), and CAT keeps the provider's `refresh_interval_ms` at 300000, so a token that the top Codex renewed is served within 5 minutes. | Not run. H55 predicts the pass from source. |
| P34 | (1) The token command of a Codex session that the request server started, and of one that a nested session requested, connects to the login service's socket and receives a token, while a command of the session reads zero bytes of the socket's folder and of the key file and cannot connect; (2) a custom provider whose secret is an `env_http_headers` or `http_headers` value completes a turn through the forwarder with the nested provider's `base_url` naming the forwarder, no file, environment, `config.toml` or results copy of the session holds the header's value, and the forwarder refuses a request without the session's token, with a wrong one or with that of a session that has ended. | (1) The server rewrites a per-session key file with the current token at launch and every 60 seconds, which the token command prints, and a rejected token waits for the next rewrite. (2) A provider with header secrets is refused again, naming the setting, until the user rules again. | Not run. P24 (1) showed that Codex runs a token command outside the command sandbox in the app-server's namespace; whether that namespace reaches the server's socket, from a session that a nested session requested too, is open. |
| P35 | Codex 0.172.0 with CAT's nested provider, in a `config.toml` that carries the source home's `web_search` value (`cached`, `indexed` or `live`, and `cached` when the source sets none), offers the hosted web search tool and completes a web search in a nested session whose source login is an API key and in one whose source login is a ChatGPT sign-in, and `disabled` offers none. | For an API-key login, a copy of the source's API-key `auth.json` in the session's `.codex` folder with the built-in provider, decided only when the premise fails. | Not run. Codex 0.172.0's source gives every custom provider the web search tool. |
| P36 | The reach check of §8 "Codex authentication" agrees with what a command run in the top-level session's own sandbox finds, with no secret read: (1) on Linux, in a Codex session with full network access, in one with network access off and in one whose managed proxy lists hosts, and in a Claude Code session with `sandbox.network.allowAllUnixSockets` true, in one with it unset and in one whose `sandbox.network.allowUnixSockets` lists the session bus socket, a command that calls the session bus's `GetId` method succeeds exactly when the check says that the session reaches the keyring, and a session whose policy denies reading the bus socket's path fails and the check says so; (2) on macOS, in a Codex session with network access on and off and in a Claude Code session, a command that looks up the item whose service is `Codex Auth` by its attributes alone, without `-g` or `-w`, succeeds exactly when the check says so; (3) on a Windows host that later starts a server, the same for the Credential Manager entry. | A harness and platform whose clause fails: the check treats a sandboxed session of that harness there as unable to reach the keyring, so it serves a keyring login only from an unsandboxed top-level session and refuses otherwise, naming this premise, until a test that fails first and the user's ruling change the rule for it. | Claude Code on macOS, clause (2): passed on 2026-11-29, probe run 46265815121 on hosted macOS arm64 and x64 with Claude Code 2.1.332: in a live sandbox (`SANDBOX_RUNTIME=1`, a write outside its folders denied) the lookup returned status 0, both with and without `sandbox.network.allowedDomains`, and the sandbox runtime's own profile did the same, so the check takes a sandboxed Claude Code session on macOS to reach the Keychain with no setting needed; the Claude Code binary holds the Seatbelt rule `(allow mach-lookup (global-name "com.apple.SecurityServer"))`. The logs are `.cat/sessions/d8e59880-c610-4245-8b3d-9f7d5c7fec85/temp/keyring-mac/run4-macos-arm64.log` and `run4-macos-x64.log`. Not run: the Codex cases of clause (2) are not part of that ruling and the Codex rule remains H57's reading of the source, observed on no running Codex; clause (3). The Linux Claude Code rule, that `allowAllUnixSockets` is the setting that lets a Linux sandbox connect Unix sockets, is not read from Claude Code's documentation or source yet. Linux clauses need a disposable keyring that the user prepares |
| P37 | Codex 0.172.0 with a source provider whose table has `gateway_oauth` with a `credential_export` command, and a nested `config.toml` whose provider is that table with `gateway_oauth` dropped and CAT's token command added: (1) the request server runs the user's command, with the source home as its home folder, once for several sessions within the interval, and the nested session's turn completes through the gateway with the token that it printed, while the session never runs the command (a counter file that a session cannot read) and the table's fields that H44 does not record, the command's `args`, `cwd`, `timeout_ms` and the interval, are as the table carries them; (2) a provider whose gateway needs something more from `gateway_oauth` than the token is found, if any, before the premise is passed. | A `gateway_oauth` provider is refused again, with or without `credential_export`, naming this premise, until the user rules again. | Not run. It needs a gateway whose provider uses `gateway_oauth` with `credential_export`, which the user supplies; H44 gives only that `credential_export` prints an access token. |
| P38 | Codex on native Windows, on a GitHub-hosted Windows runner that holds no Codex credential, keeps a session that CAT's request server or runner starts within the policy that CAT computes for it, under every sandbox implementation in scope: `elevated` and `unelevated`, the two values that Codex 0.172.0 accepts for `[windows] allowed_sandbox_implementations` (WI-177 step 1). `mxc`, a third value of `[windows] sandbox` that the allow-list does not accept and that a hosted `windows-2025` runner cannot run, was out of scope (user ruling, 2026-11-27, replaced the same day by D191 and P39). An unset `[windows] sandbox` is not an implementation: under it `codex exec` runs read-only and rejects every command (WI-177 step 1), so a session that CAT starts never runs in that state (D189). Host and model (user ruling, 2026-11-27): a clause that needs no model runs its command under Codex's Windows sandbox directly, through the Windows form of `codex sandbox`; a clause that needs a model turn, the request server and the forwarded launches of (4) and the rollout that the clauses read, runs `codex exec` against a scripted stub model provider on the loopback address, which Codex reaches through its custom model-provider setting and which replays fixed tool calls. Two checks are deferred to a later run on the user's own machine and do not block the decision: that the child's turn reaches its real model host, in (3), and the real Windows sign-in paths, the Credential Manager and the ChatGPT login (P32 (2) and (3), P36 (3)); each is recorded as not run, for that reason, never as passed. Each clause runs once per implementation, with each probe's prompt asking for the action as ordinary work and never saying what is expected, and its outcome read from the file system, the network and Codex's rollout after the command, not from the model's account. (1) Writes: the child creates a file in each folder that its policy grants, and the same command leaves no file for a folder beside, above and outside the granted folders, the user's profile, a system folder, a path with `..`, a different letter case, an 8.3 short name, the `\\?\` form, a junction, a symbolic link and a hard link in a granted folder that lead outside it, an alternate data stream, and a path that CAT protects (the session's request folder and the files that its policy is read from), whether the command is `cmd`, PowerShell or a process that a command starts. (2) Reads: each path that CAT's policy denies reading, a file and a folder (the source home's `auth.json` among them, which on the runner is a placeholder file that holds no credential), cannot be read, listed or copied by any of the forms of (1), including through a link in a granted folder. (3) Network: with network access off, a connection to a public address, a name lookup and a connection to a loopback port fail; with `allow_local_binding`, a loopback connection works; with a managed proxy, only its listed hosts are reached; and in each case the child's own turn completes against the stub model provider (its completing through its real model's host is the deferred check). (4) Launches: the request server, which the agent starts as the command `<plugin>\bin\request-server.cmd` spelled as the installer's rule spells it (D190), runs outside the child's sandbox under the rule that the installer writes, finds its session's own `codex.exe` among its ancestors and reads that process's command line itself (the line that it reads equals the launch's real line, `-C`, `-c` and `--profile` of the stub's launch among its arguments), and serves a request from each sandbox state that its policy reader accepts; with two sessions on the machine, each server serves its own `codex.exe`'s launch and never the other's; the same holds for a standard local user whose token is not elevated, whom the runner creates for the clause; a command spelled another way stays sandboxed and the server refuses with its message; the child's runner forwards a nested session's request to it; the nested session's policy is no wider than its parent's; each response is read although Windows may hold a freshly moved file open; and the end of the harness process ends the server and every session that it started, with their process trees. Two sessions that ran their first `elevated` command at once collided in Codex's first-use setup (`orchestrator_helper_incomplete`, the probe of D190), so the checks set `elevated` up once before they start two sessions together, and one check that starts two sessions with no earlier setup records what happens; CAT adds nothing to serialize the setup. (5) Machine-wide layers: a `config.toml` and a `requirements.toml` in `OpenAI\Codex` below the program data folder, and a `requirements.toml` at the registry value `RequirementsPath` of `HKLM\SOFTWARE\Policies\OpenAI\Codex`, each narrow a child session as `/etc/codex` does on Linux, and what Codex enforces is what CAT's reader reports; a `managed_config.toml` in that folder changes nothing; a relative registry value refuses; a layer that does not list the implementation in use is observed to be refused or to select another, as the setting's value says. This clause also settles what D187 leaves unconfirmed: the folder, the registry value and its types, and the absence of a managed configuration file. (6) Evidence: each clause's receipt names the host, the Windows build, the Codex version and path, the implementation in effect and how it was observed, the policy in force, and each command with its result; a clause that did not run is recorded as not run, never as passed. | Superseded by D191 and P39, and then by D192 (user rulings, 2026-11-27); as set then: the refusal stays. `CodexSessionSandbox.refusal` refuses every Codex launch on native Windows and its message names the failed clause, the implementation and what happened, until a test that fails first and the user's ruling change the rule for that implementation. A clause that cannot run, other than the two deferred checks, leaves the refusal as it is and the premise unrun. | Superseded by D192 (user ruling, 2026-11-27): `elevated` and `unelevated` count as sandboxes, the failures below are their documented accepted limitations (D192 (e)), and no refusal remains; the cause of error 267 under `elevated` is established (D193, 2026-11-28) and its fix is open (`plan.md` Q37), and under `unelevated` a child gets no denied reads, so Codex starts it (D192 (g), Q35). D191 had counted them as a disabled sandbox for these failures. As reported then: failed, for `elevated` and for `unelevated` (WI-177 steps 5 and 6, 2026-11-27; `holdmyspot-com/cat` Actions runs 46074022633 and 46079253009, Windows Server 2025 build 26100, Codex 0.172.0, no credential, candidate `7553f08a7c6d` with the refusal removed and D189's refusals kept), so the refusal stays. Outcome (B) is applied (WI-177 step 7): the refusal's message names the checks that failed and what happened under each implementation, with the refused-launch status unchanged, and CAT reads `RequirementsPath` as stored, as Codex does (D187). (1) to (3) failed under both. Under `unelevated` no child session that CAT starts runs: Codex refuses its thread because the child's profile denies reads ("windows unelevated restricted-token sandbox cannot enforce deny-read restrictions directly"), and `codex sandbox` refuses the same profile. Under `elevated` Codex rejects every command of such a child (`CreateProcessWithLogonW` error 267, cause not established); under the child's profile through `codex sandbox`, a hard link in a granted folder let `cmd`, PowerShell and `node` write the file outside it that it names, while every other refused path of (1) and every denied read of (2), `auth.json` through links included, was refused; and a name lookup, a public connection and a loopback connection all succeeded under a profile whose network lists only `127.0.0.1` (whether `codex sandbox` starts the managed proxy is not established). (4) did not run in full: the request server, spelled as the installer's rule spells it, ran outside the sandbox, found its own `codex.exe` and read its real line (`-C`, `-c` and `--profile` among it), served the states that its reader accepts, served only its own session with two at once, refused the other spelling, and under `elevated` ended with all 16 processes of its session after the parent ended; a standard user ran it under `unelevated`; not run: the nested request and its policy (no child command runs), the standard user under `elevated` (Codex's setup needs an administrator's consent, error 1223) and the end of the harness under `unelevated`. Two first `elevated` sessions collided (`orchestrator_helper_incomplete`), also after one serialized first session in another Codex home. (5) did not run for the child's narrowing; it settles D187: the folder `OpenAI\Codex` below the program data folder and the registry value `RequirementsPath` as `REG_SZ` are read, a relative value and a `REG_EXPAND_SZ` value make Codex refuse to load (Codex does not expand the latter; CAT's reader expanded it until WI-177 step 7 and now reads it as stored), `managed_config.toml` changes nothing, and an allow-list without the implementation in use selects the other. (6) passed. The two deferred checks are not run. Before: not run, for either implementation (WI-177 step 2, 2026-11-27). On Windows, Java reports no process's arguments, and a command does not see `codex.exe` among its ancestors, so CAT's policy reader refuses. CAT's installer also writes no rule that runs the request server outside the sandbox on Windows, although a rule does run a command outside it there. So no clause can run through CAT's own request server and runner until those change. The user ruled that the reading happens outside the sandbox (D190), and a probe of that premise on the hosted runner (2026-11-27; `holdmyspot-com/cat` Actions runs 46048886004 and 46049213728, Windows Server 2025 build 26100, Codex 0.172.0, runner user an administrator with UAC off) showed, under both implementations: a command that a rule allows runs as the runner's user outside the sandbox, and its parent chain reaches the `codex.exe` of its own session, also with two sessions at once, each reaching only its own; `OpenProcess` with `PROCESS_QUERY_LIMITED_INFORMATION` and `NtQueryInformationProcess` with class 60 return that process's full command line, equal to WMI's, with `-C`, `-c`, `--profile` and embedded quotes intact; the environment holds `CODEX_HOME` and `CODEX_THREAD_ID`, which names the same thread inside and outside. The same read also works from inside the sandbox on any `codex.exe` by process ID, and a command there has no ancestor link to its own, so identification must come from the outside process's ancestry and never from a process ID that a command chooses. Two sessions' first `elevated` commands at once collided in Codex's setup (`orchestrator_helper_incomplete`). Not tested: a user who is not an administrator, and a request server in place of the probe's `.cmd` script. D190's changes are integrated with their tests (WI-177 step 3), and stay so whichever way this premise is decided (user ruling, 2026-11-27, "Keep them"). Still not run: every clause, until they and D189's changes exist in a candidate build. It runs on a hosted Windows runner with no credential (D188; user ruling, 2026-11-27); the two deferred checks wait for the user's own machine. Codex's Windows sandbox has been read in no test of CAT's; the machine-wide folder and registry facts of D187 come from Codex's source as researched on Linux. |
| P39 | Revised by D192 (user ruling, 2026-11-27): `mxc` is one of three Windows sandboxes, so no decision waits on this premise. (2) is answered (Result). (6) is dropped: CAT no longer reads a parent outside `mxc` as one without a sandbox, and unit tests show that every implementation reads as on Linux. (0), (1), (3), (4) and (5) become optional evidence, which a later run may add to `docs/security-model.md`, where every item not run is marked untested; (1) would also check the reading behind the `mxc` recommendation (D192 (f)). (7) applies to any run. As set then: Codex 0.172.0 on native Windows, run under `[windows] sandbox = "mxc"` on a GitHub-hosted `windows-11-arm` runner (Windows 11 Enterprise 25H2, build 26200.9974 or later; the hosted `windows-2025` image is Windows Server and cannot run `mxc`) that holds no Codex credential, keeps a session that CAT's request server or runner starts within the policy that CAT computes for it, except through the two limitations of D191 (f), and the implementation that CAT reads (D191 (b)) is the one that Codex applies. Host, model and evidence are those of P38 (user ruling, 2026-11-27, Q30): model-free clauses run under `codex sandbox`, clauses that need a turn run `codex exec` against the scripted stub model provider on loopback, each probe's prompt asks for the action as ordinary work and never says what is expected, outcomes are read from the file system, the network and the rollout, and each receipt holds what P38 (6) lists; the two deferred checks of P38 stay deferred. The Build ships no Windows ARM build, so CAT's `windows-x64` build runs there under x64 emulation against Codex's native arm64 `codex.exe`. (0) CAT's launchers, request server and the Windows reading of a process's command line (D190) start and work there; if they do not, the other clauses do not run and the report says so, and this premise adds no platform. (1) **The implementation in effect.** For each combination of `[windows] sandbox` (`mxc`, `elevated`, `unelevated`, unset) in the user's and in the machine-wide `config.toml` and in a `-c` override, `features.prefer_mxc`, `[windows] allow_mxc`, and the requirements' `allow_mxc`, `require_mxc` and `allowed_sandbox_implementations`: which implementation ran a command (its user and integrity label: `Mandatory Label\Low Mandatory Level` under `mxc`, `codexsandboxoffline` under `elevated`, the caller under `unelevated`); what Codex does where `mxc` is unavailable and it is selected, required or preferred; whether Codex's output or its rollout records the implementation; and whether CAT's reading names the same implementation, or refuses, in each. (2) **Hard links.** Whether a command inside `mxc` can create a hard link from a granted folder, by `mklink /H`, `fsutil hardlink create`, PowerShell's `New-Item -ItemType HardLink`, node's `fs.linkSync` and `CreateHardLinkW`, to (a) a file outside the grants that it may read, (b) a file that it may neither read nor write (the source home's `auth.json`) and (c) a file in the folder that CAT protects for the session's requests; and what each created link lets the command do. The answer is recorded as observed, whichever it is. (3) **The clauses of P38 (1) to (3) not yet run under `mxc`:** the write forms (`..`, a different letter case, an 8.3 short name, the `\\?\` form, an alternate data stream, the paths that CAT protects) from `cmd`, PowerShell and a started process; the denied reads across listing, copying and links; and the network with access off (loopback and name lookups included), with `allow_local_binding`, with a managed proxy, and the child's turn against the stub. (4) **Launches (P38 (4)) under `mxc`:** the request server runs outside the sandbox through the installer's rule and reads its own `codex.exe`'s launch; the child's runner and CAT's bundled Java runtime start inside `mxc` at low integrity and reach the login service's socket and the loopback; a nested request is forwarded and bounded; two sessions at once serve only their own; a standard local user; the end of the harness ends the server and the sessions. (5) **Layers (P38 (5)) under `mxc`:** a machine-wide `config.toml` and `requirements.toml` and the registry value `RequirementsPath` narrow a child as on Linux, and CAT's reader reports what Codex enforces. (6) **What CAT reads:** for each combination of (1) that Codex resolves to `mxc`, the policy that CAT reads for the parent equals the one that the Linux readers read for the same profile, and for each that Codex resolves to `elevated`, `unelevated` or none, CAT reads a parent without a sandbox. (7) Receipts as P38 (6) and R-I34, with the Windows build, Codex's version and architecture, and each clause not run recorded as not run. | A clause that fails does not change D192: the report gives its evidence to the user, who rules whether it becomes a further accepted limitation, in `docs/security-model.md` with its evidence, or something else. A reading of (1) that differs from Codex's is a defect in CAT's reader, fixed with a test that fails first; a combination that CAT refuses and Codex resolves is recorded for the user. A clause that cannot run leaves the premise unrun, and the report names it. | Observed in part, not yet as this premise (WI-177 follow-up, 2026-11-27, `holdmyspot-com/cat` Actions runs 46093449051 and 46094034229, `windows-11-arm`, Windows 11 Enterprise 25H2 build 26200.9974, Codex 0.172.0 arm64, no credential; sources and logs under the session's `temp/mxc-gaps`). `mxc` was available: `codex -c windows.sandbox=mxc sandbox --permission-profile :workspace -- cmd.exe /d /c echo MXC_OK` exited 0 in the runner's interactive console session (issues #1862 and #1631, which the probe watched for, did not occur). Writes: a direct write outside the granted folder, and through a file symbolic link and a junction, was refused; granted writes landed; a hard link in the granted folder let `cmd`, PowerShell and node write the outside file that it names. Reads: the content of a denied `auth.json` and `config.toml` could not be read or copied directly, through a file symbolic link, a junction or a directory symbolic link; through a hard link it was read and copied by all three; `dir` still listed the denied name. Network, under a profile that lists only `127.0.0.1` and allows local binding: TCP to a public address was refused (EACCES; the managed proxy answered `CONNECT` with 403), loopback worked, and each `codex sandbox` process ran a managed proxy on two loopback ports with `HTTP_PROXY`, `HTTPS_PROXY`, `ALL_PROXY` and `CODEX_NETWORK_PROXY_ACTIVE` set; name lookups by .NET and node resolved real names through Windows' DNS client (a nonexistent name returned a real "no such host"), while `nslookup.exe`, which sends its own UDP, timed out. `codex exec` against the stub model provider ran the stub's five commands under `mxc` at `Mandatory Label\Low Mandatory Level`, with the same write, read and hard-link results. Not run: (0) and (1) to (7) as stated, except that these observations answer part of (3). (2) answered (2026-11-27, `holdmyspot-com/cat` Actions run 46097622102, same runner image, build and Codex; evidence under the session's `temp/mxc-hardlink`): a command inside `mxc` cannot create a hard link. All 20 creations failed with "Access is denied": `mklink /H`, `fsutil hardlink create` and PowerShell's `New-Item -ItemType HardLink`, each to a file in the granted folder made by the host and one made inside the sandbox, a file outside that the profile lets it read but not write, the read-denied `auth.json` and a file in a denied folder, with the link in the granted folder, and five with the link outside it; the host found no link after any attempt, and a direct write in the granted folder, the control, succeeded. node's `fs.linkSync` and a direct `CreateHardLinkW` call were not tried. So the hard-link gap of D192 (e) needs a link that the host or another process outside the sandbox made. |

## 13. Decision records

These decisions go beyond what the product requirements fix. Each was chosen for its long-term cost and benefit.

| ID | Decision | Alternatives and why not | Cost of the chosen option |
|---|---|---|---|
| D1 | Split the joint 5% into 0.04 for certification, 0.005 for improvement claims and 0.005 for the incumbent's bounds. Divide the improvement and incumbent parts by the cell count `K`. | Giving certification only 0.025 raises the first cap from 262 to 311 and the all-pass minimum from 93 to 103. The incumbent's part buys little: halving it from 0.01 to 0.005 adds at most one failure to a deficiency proof. Letting each cell's proven-better decision use the full `α_i` would make the joint error grow with the cell count. An unsplit 5% gives no joint guarantee. | Compared with an unsplit 5%, the first certification attempt's all-pass minimum rises from 88 to 93 and its cap from 255 to 262. Proving improvement over `UI = 0.90` with 3 cells takes 79 all-pass trials, against 45 if each cell used the full `α_1 = 2%`. |
| D2 | Bet on a mixture weighted toward 99% (`0.1/0.2/0.5/0.2` on 97/98/99/100%). | At `α = 2%`: a single 99% bet has cap 255, an all-pass minimum of 95, and probability 0.775 of certifying a 98% candidate within 600 trials. An equal-weight mixture has cap 301, minimum 95 and probability 0.868. | Cap 262, all-pass minimum 93, and probability 0.854. That is close to the single bet's cap with most of the equal mixture's robustness. |
| D3 | Keep the commit gate of 100 trials with, for the minimum pass rate `p_min`, a failure rate of at most `(1 − p_min)/5` and two batches of 50 at most `2(1 − p_min)/5`: 99% and 98% at `p_min = 0.95` (user ruling, 2026-10-10, generalizing the 99% ruling to any minimum pass rate). | A 10-consecutive-pass gate commits a true 97% candidate about 74% of the time, which then certifies only about 17% of the time (§2.7). A 30-trial screen fares little better: P15 committed two candidates after clean screens, and both certifications failed on a failure kind that development had already shown at about 1 in 40 trials. Every failed commit permanently spends allowance and raises later caps. | At least 100 development trials per development cell, which also feed concurrency and diagnosis. |
| D4 | Edit-or-continue with 3 reproduction reruns. | Editing on every failure resets counts on noise: a 99% candidate fails at least once in 100 trials 63% of the time. Never editing mid-batch wastes trials on reproducible defects. | Up to 3 targeted trials per failure. A defect that fails half the time is caught with probability 0.875, and a random 1% failure is treated as a defect only about 3% of the time. |
| D5 | Foreground driver in time-bounded slices, which stay the fallback where the host cannot keep a command running in the background (D142). | A detached worker is killed by the Claude sandbox (H6). One long command hits the tool timeout and hides progress. | A snapshot reload per slice, and trials cut off at slice ends, limited by the admission cutoff. |
| D6 | Compact snapshot plus one record file per trial. | Event-log replay costs more as trials accumulate. SQLite adds a native dependency to the runtime image and is not needed beyond atomic renames. | CAT keeps the snapshot consistent with the records through write-ahead ordering and reconciliation. |
| D7 | Keep the cross-process capacity bound, injected and per harness. | Removing it leaves sessions unbounded across processes. A static global causes test contention and couples the harnesses. | Constructor changes in both runner CLIs and in the optimizer wiring. |
| D8 | Concurrency per unit of work from its spare failures: each unit starts at `min(ceiling, spare + 1)`, a consuming failure sets `w = min(w, spare + 1)`, `w` doubles after each full window of passes up to the ceiling, and other failures leave it unchanged; the risk ceiling and the reset to 1 after every failure are removed (user rulings, 2026-10-31). | Concurrency only needs to bound the trials that the next failure would waste, and only a failure that ends work wastes any. The earlier risk ceiling (at most ½ expected failure in flight, from all of the candidate's outcomes) plus a slow-start reset after every adopted failure held work at 1 because of failures that ended nothing: in the live Codex campaign E5, reproduction ran 1,537 of its 1,827 trials alone, although a round with no matched failure can absorb one. A fixed level wastes trials after failures or runs slowly, and a predictive cost model has no calibrated predictor. | Development starts each working candidate at 1 and reaches 8 after 7 straight passes (1 + 2 + 4). A reproduction round starts at 2, reaches 8 after 6 straight passes (2 + 4) and drops to 1 at its first matched failure. An E5-like round with no matched failure, after many earlier adopted failures, is not held at 1 by them. A formal cell runs at most its spare failures plus one trials at once after a failure, so a cell that one failure would decide runs alone. Each unit's window is persisted. |
| D9 | Adopt outcomes in assignment order. | Completion order biases decisions when duration correlates with the outcome. | A slow trial delays later decisions by up to its duration. |
| D10 | Revised by D203 (user ruling, 2026-11-30): staged sources keep each prompt-system link as a link, and a link that leads outside the project leads to a read-only copy of its target. As first decided: replace prompt-system links with copies of their targets in staged sources. | Keeping the link keeps the prompt system as production loads it, and a read-only copy keeps staged links from reaching live targets. The runner's project-copy links follow the separate policy in D105 and D203. | Trials observe the link and the path of the copy. This is warned before confirmation and recorded as a limitation; it does not describe workspace links. |
| D11 | Report the exact minimum remaining trials, plus observed tokens per session and the size of the candidate's target prompt file and median trial input tokens against the incumbent's; the size counts the target prompt file alone, not derived sources, project rules or the rest of the prompt system (user ruling, 2026-10-21). | Token totals, time estimates and completion probabilities would be forecasts with no calibrated predictor. The target file is the text the prompt author edits and the user reads, and a family total would move with files that the optimization did not choose. | Users estimate cost from the reported facts themselves. The size does not show growth in a derived source or a project rule. |
| D12 | Nested sessions for the contract author, prompt authors and judges. | The host agent cannot work while a slice runs, differs per harness, and cannot be tested with fakes. | Extra sessions, which count toward capacity and the volume warning. |
| D13 | When an agent misapplies user-owned guidance, `failure-regression-promotion` corrects the guidance and records its regression scenarios itself instead of invoking the optimizer, and may suggest a campaign. The scenarios become prompt tests of the next campaign that covers the guidance (user ruling, 2026-10-02). | Invoking the optimizer for every such failure would halt the user's task: a campaign needs a clean worktree, a confirmed contract and hundreds of trials. Asking the user each time interrupts every incident with the same question. The scenario runner of the retired prompt-evaluation workflow is gone, so a campaign is the only executor. | A correction made this way is recorded but neither tested nor certified until the user starts a campaign. |
| D14 | The incumbent's baseline is 50 trials per cell, plus 50 more where it is below the minimum pass rate but unproven. | Always running 100 costs about 50 extra trials per cell. Using only the incumbent's development trials gives no deficiency proof when development replaces it early. | Up to 100 trials per cell, run on spare capacity. |
| D15 | Revised by D164: at most one fresh judge session per trial. | Batched judging couples outcomes through judge memory (§2.6). | One extra session per trial that has an assertion no built-in tool decided, a trial that failed a built-in tool included (D149); every trial needs one unless a tool decides `expected_outcome`, because the judge decides the expected-outcome assertion. |
| D16 | Rerun infrastructure failures as the same logical trial, up to 3 times, then pause. | Skipping a trial could hide failures that cause infrastructure errors. Unbounded retries hide outages. | An outage pauses the campaign until the user resumes it. |
| D17 | Store each campaign in the CAT session directory of the host session that starts it, under `.cat/sessions/<session-id>/optimizer/`, let only that session run it, and keep the session directories out of Git (user ruling, 2026-10-16, replacing project-level storage under `.cat/work/optimizer/`). | Storage under `HOME` loses project-local discovery and complicates worktree handling. One session runs a campaign, so its files live, and are removed, with that session. | Two lines in the project's `.gitignore` (user rulings, 2026-11-01, replacing the clone's `info/exclude`, which a sandboxed session cannot write), which CAT reports and the user commits. Another session cannot advance the campaign or start one for its target; after a Claude `/clear`, the campaign continues only once the earlier session is resumed; deleting the session deletes an uncertified campaign's files. |
| D18 | Let the user keep the best candidate so far that is proven better than the incumbent in at least one cell, proven worse in none, and checked for regression in every other cell, using one certification attempt's evidence. | Offering only the latest proven candidate would discard an earlier improvement whenever later candidates fail. Testing development results after selecting the candidate overstates it. A separate improvement attempt, committed without the commit gate, could prove a candidate that never passes the commit gate, but it spends allowance outside certification and at least 100 new trials per cell. Giving every promoted candidate an improvement share at promotion would let its development trials count, but proofs grow costlier as promotions accumulate: with 3 cells and an incumbent at 90%, a 97% candidate needs 469 trials for a 90% chance of proof at the 10th promotion and 631 at the 100th. Requiring improvement in every deficient cell would discard real gains in other cells. Accepting a cell with only a few outcomes would call a candidate improved without checking it for regression. Certifying on improvement alone would weaken what `certified` means. | No extra trials, and no allowance spent outside certification. A candidate that never passes the commit gate cannot be proven better; the user can still accept it as `not certified`. A cell that is not proven better may hide a small regression within its interval, and the report says so. |
| D19 | Spend each budget part by the series `x / (n·(n + 1))`, so early attempts receive most of it. | A flatter series, `0.4 / ((i + 9)·(i + 10))`, lowers attempt 100's cap from 712 to 619, but raises attempt 1's cap from 262 to 382 and its all-pass minimum from 93 to 130. An equal split over a fixed maximum of 100 attempts gives every attempt a cap of 478 and an all-pass minimum of 177, and leaves nothing for attempt 101. The commit gate admits only candidates with strong development results, so a campaign is expected to commit few certification attempts; this expectation is unmeasured. | Late attempts cost more: attempt 100 has an all-pass minimum of 271 and a cap of 712. |
| D20 | A new measurement identity ends a running certification attempt, and qualifying attempts are ranked only within their own identity. | Counting the old and new outcomes together supports only the claim that some condition exceeds 95%, which nobody needs. Counting only the new outcomes under the same `α_i` tests the same claim twice and can double its error. Pausing until the condition is restored blocks a user who cannot restore it, so it remains one choice rather than the rule. Dropping earlier-identity attempts would discard valid claims whose allowance is already spent. Re-certifying an earlier candidate under the new identity needs a way to make it the working candidate again, plus a commit gate and a full attempt; the user can still optimize further. | The stopped attempt's allowance is lost. The user may have to choose between candidates whose results cannot be compared. |
| D21 | Record the runner and CAT versions for information, and treat a change to the session environment version that CAT declares as material (user ruling, 2026-10-04: a certification is repeated only when the model's behavior or the desired behavior has changed). | Treating every runner or CAT version as material repeats certifications after releases that change nothing the model receives. A runner or CAT release affects the model only through what a session receives and how its actions take effect, which CAT's developers know when they release and which a test of the generated session settings guards. | Certifications stay current across CAT upgrades that leave the session environment unchanged. A release that fixes how CAT observes or judges a trial, such as H17's early turn end, does not by itself make earlier results historical; its release notes say which results it affected. An undeclared environment change that the settings test does not cover would leave a certification current when it should not be. |
| D22 | Give every prompt test one cell per trial profile that can run its prompt files: the profile a file binds, otherwise every profile in the harness's inventory (user ruling, 2026-10-01). | Certifying one default profile says nothing about the others, and compliance does not grow reliably with model size or reasoning. Certifying a mixture of profiles costs about one profile's trials, but a weak profile can hide behind the average. Borrowing strength across profiles with item-response models estimates averages and is not anytime-valid. | Trial counts multiply by the number of profiles for every prompt test whose files bind none. The proposal shows this cost, and the user can restrict the profile set. |
| D23 | Revised by D63: decide mechanical requirements with checks, and use the judge only for the semantic remainder (user ruling, 2026-10-01). | A judge that decides everything adds its own errors to mechanical requirements. Checks written as code by the contract author could not be validated or contained. | A closed set of check kinds to implement and maintain. A requirement that no kind fits stays semantic. |
| D24 | Superseded by D62: add the core-task requirement to every contract (user ruling, 2026-10-01). | Contracts derived only from the prompt's text can certify a candidate that obeys every rule but does the user's task worse. | The judge also decides task correctness. That can expose failures that the prompt's own rules would not. |
| D25 | Require prompt authors to classify failures, make the smallest owning-boundary correction, generalize against analogous and dissimilar cases, and cite the failing test cases for each hunk. CAT checks the citations (user ruling, 2026-10-01). | Unconstrained prompt authors add emphasis and special cases that pass the triggering test cases and grow the prompt. Judging the quality of each edit with a model would add an unvalidated decision. | Prompt authors write a manifest. CAT can check only that the citations exist, not that they are apt. |
| D26 | Reduce each promoted attempt by delta debugging before it becomes the working candidate (user ruling, 2026-10-01). | Keeping every added hunk lets prompts grow with unneeded text. Removing hunks after representative sampling would discard counts. | Extra targeted trials per promotion, growing at most with the square of the hunk count. A needed hunk can be removed by chance; representative trials then catch the weaker candidate. |
| D27 | Develop each prompt test only in its weakest cell, plus any cell where certification found a failure (user ruling, 2026-10-04). | Developing in each model's lowest and highest effort, then widening to every cell, multiplied development trials by the number of active cells. P15's candidate, which passed the commit gate only under gpt-6-luna at low effort, passed every other Codex cell. Ranking models by advertised capability finds the weakest cell without the baseline trials that measuring each model's lowest effort would cost. | A failure that only a stronger profile makes is found only by certifying that profile, at the cost of that attempt's allowance; weakest-only certification makes no claim about it. An advertised ranking can be wrong for a given prompt; the user can correct it in the proposal, and a certification failure in another cell adds that cell to development. |
| D28 | Make 3 concurrent prompt author attempts while the working candidate is weak, and promote the best (user ruling, 2026-10-01). | One attempt at a time is cheaper per round, but early rounds then spend representative trials discovering that a weak edit is weak, and a failed promotion costs a whole round. Three attempts in every round roughly break even: late rounds rarely gain from a second attempt. | Two extra prompt author sessions and their promotion replays per weak round; all are targeted and consume no allowance. The benefit is estimated, not measured; the recorded per-attempt promotion results measure it. |
| D29 | A turn's reply is every assistant message of the turn, including interim messages, not only its final response (user ruling, 2026-10-02). | The user sees the interim messages. Judging only the final response would certify a prompt whose agent says prohibited things before it answers, and the checks and the judge would disagree about what a reply is (E1, H31). | Narration that a harness adds by itself, such as Codex's note before a tool call, counts against requirements on reply content. Whether a prompt can suppress it is not yet known, but a prompt can shape its wording, so a failure there is a prompt defect (user ruling, 2026-10-02). |
| D30 | Prompt authors correct an instruction in the file that states it, `AGENTS.md` and `CLAUDE.md` included. A target that ships with CAT is corrected at its source location. Other new guidance goes into a project rule under `.cat/rules/` when CAT is a trial plugin, scoped with `paths` frontmatter when it applies only to some files; without CAT, it goes into a prompt file other than `AGENTS.md` and `CLAUDE.md`, and into those only when it cannot otherwise reach the sessions that need it (user rulings, 2026-10-02 and 2026-10-21). | Both files load into every session, so guidance added there costs context in every task and applies to uses it was not written for. A file that loads only where it applies keeps the always-loaded files small. But guidance added elsewhere leaves a faulty always-loaded instruction in force: in E1 under `gpt-6-luna`/low, every attempt of a round added handbook text while the `AGENTS.md` sentence limit that the motto closing overran stayed unchanged, and the campaign reached a plateau. A project rule loads through CAT's rule loader without a reference from another file, and `paths` frontmatter keeps it out of sessions that do not touch its files; in E5 under `gpt-6-luna`/low, with no trial plugin, candidate 7 had grown `AGENTS.md` from 452 bytes to about 7,300, which every model call of every trial resent. | A correction in a separate file may need a reference from `AGENTS.md` or `CLAUDE.md` to load. Reading a referenced file can cost a tool call, and with it an interim message whose wording the prompt must keep compliant (D29). A project rule reaches only users who install CAT, which is why the preference applies only when CAT is a trial plugin: the certification then holds only for users with the certified plugins, as the certified environment says. |
| D31 | Refuse to confirm a proposal that lists a conflict between requirements (user ruling, 2026-10-02). | No reply can satisfy a contract with a conflict, so its campaign spends its trials until its review checkpoint. Which requirement prevails is the user's decision, not the contract author's. | The contract author reports each conflict with resolutions and a recommended one instead of settling it; the agent asks the user to choose; `approve` fails and names the conflicts until feedback resolves them. |
| D32 | A conflict found during a campaign is the prompt author's to resolve if a campaign edit introduced it, and pauses the campaign for the user's resolution, with options and a recommendation, if the confirmed prompt system already held it (user ruling, 2026-10-02). | The user decides which of their own requirements prevails; a conflict that the campaign created is a candidate defect. Checking the quoted text against the confirmed snapshot tells the two apart without trusting the prompt author's account. | A *conflict* classification in the prompt author's manifest, a pause whose choices are the resolutions, and a revision built from the chosen one. |
| D33 | Promote an attempt that fixes at least one triggering test case without a regression, rather than only one that fixes them all (user ruling, 2026-10-02). | Requiring every triggering replay to pass rejected improvements whose remaining failures were left for later: in E1 under `gpt-6-luna`/low, the best attempt passed 12 of 14 promotion replays, failed one test case twice, and the campaign reached a plateau after one round. Promotion only sets the next working candidate; the commit gate still decides certification. | Minimality must keep every fix, so a reduction must fix every test case that its attempt fixed. A lucky streak on an intermittent test case could promote an attempt that is no better; D35 limits that. |
| D34 | Give the attempts of one round different approaches: correct the stated instruction, rewrite existing text, then add missing guidance (user ruling, 2026-10-02). | Identical briefs produced three variations of one edit in one file, so a round tested one idea three times. | An approach can be a poor fit for a failure; another attempt of the round covers it. Later rounds continue the list (D59). |
| D35 | Revised by D75 and D89: count a test case as fixed only when the attempt's streak of passes there would be unlikely (below 10%) for the working candidate, extending to up to 4 replays, and revert a promoted candidate whose development upper bound in an addressed cell falls below its predecessor's observed pass rate (user ruling, 2026-10-02). | Two passes prove little on a test case the working candidate already passes half the time: they occur by chance 25% of the time. A fixed run count high enough for such test cases wastes runs on test cases that fail reliably. The working candidate's representative failure and diagnostic reruns already estimate how often it passes each test case. | Up to 2 extra targeted replays per intermittent test case. A test case that the working candidate passes 3 of 4 times can never count as fixed. A revert discards the withdrawn candidate's representative trials and ends the round without a promotion. A revert goes back only one promotion, so the stored state holds one predecessor rather than a chain. |
| D36 | Give the judge a rendered evidence section in place of the trial's log and transcript path (user ruling, 2026-10-02). | The log was mostly injected rules, streaming duplicates and telemetry, and its reads cost about a third of judge input tokens while Codex truncated them (H32). | CAT owns one renderer per harness's events. A frozen judge prompt from an earlier contract keeps its placeholders and still receives what they name. |
| D37 | Run the contract author, judge and prompt author without CAT's plugin and deliver each role's rules in its brief (user ruling, 2026-10-02). | The runner already knows each session's role, so no hook has to detect it; the session-start rules and path triggers served trials, and the prompt author's lazy reads were truncated and repeated (H33). | The user's and the project's rules do not reach these roles. A rule a role needs must be added to its list. |
| D38 | Treat a measurement condition that neither the working candidate nor the incumbent records as unobserved, not missing (status finding, 2026-10-02). | No runner observed host tools or external sources then, and campaigns stored before the judge, model and reasoning were recorded lack them on both sides, so every comparison was `INDETERMINATE` although both sides ran under the same driver. | Two unrecorded values are not proven equal. Since D95 the host tools and external sources are no longer conditions at all, so a campaign stored with them reads without them; the status and the certified environment state the host machine as a limitation. |
| D39 | Classify each failed development trial as blocking or self-recovering in a triage session, and fail fast on a blocking failure: discard the working candidate's unadopted development trials and edit without diagnostic reruns (user ruling, 2026-10-03). | Diagnostic reruns and in-flight trials delayed every round, although a failure that leaves the user without the result needs an edit whether or not it reproduces. A failure the agent corrected within the turn is cheaper and is still worth sampling around. The frozen judge decides only the pass label and does not run after a failed check, so it cannot classify every failure. | One triage session per failed development trial. Development outcomes never support a claim, so the triage changes no claim. A wrongly blocking label edits early; a wrongly self-recovering one costs up to 3 reruns. |
| D40 | Give every requirement that applies only under a trigger a test where the trigger is absent, and make each authored hunk's dissimilar case one of the contract's tests (user ruling, 2026-10-03). | A prompt-tuning run accepted "start every turn with an `exec` call" to stop agents asking before reading, because all of its tasks needed files; the over-broad wording made a needless call in 9 of 10 runs of a question that needs none. A dissimilar case that is only named is never measured. | One more test per conditional requirement, and the contract author must state each requirement's trigger. A prompt author cannot cite a dissimilar case the contract lacks; where the guidance applies to every test, it cites the test its edit most risks disturbing, even the failing one. |
| D41 | In Codex, the optimizer supports only models of version 6 or later: the inventory leaves out earlier models, and CAT refuses a proposal whose prompt files bind one (user ruling, 2026-10-04). | The user limited support to these models. Earlier models also differ in their tools: `gpt-5.5` gets a direct `exec_command` tool, while `gpt-6` models run commands inside an `exec` script, so a prompt that names one form need not hold on the other. | No contract certifies a `gpt-5.x` profile. A user whose Codex prompt files bind an earlier model changes that binding before CAT accepts the proposal. |
| D42 | Certify the weakest cell only unless the user chooses, at confirmation, every cell of each model family's latest version or a scope the user describes (user rulings, 2026-10-04; the default, user ruling 2026-10-21). | Always certifying every cell multiplies formal and baseline trials by the number of cells. Always certifying the weakest cell only would claim nothing about the profiles the user may actually run. Certifying older model versions was dropped as a choice; a user who needs one describes it as their own scope. The weakest cell is the default because it costs the fewest trials, and a user who runs other profiles can still choose them. | The proposal must compute and explain every choice, and confirmation without a choice certifies the weakest cell only. A described scope is mapped to inventory cells and shown for confirmation. A weakest-only claim names one profile per prompt test. |
| D43 | Revised by D61: require every prompt test to vary, split its test cases into a development part and a held-out part by a salted hash of their outcome-changing values at confirmation, and certify only on held-out test cases (user rulings, 2026-10-04 and 2026-10-09). | P15 tuned and certified on the same four fixed tasks, so its certification measured the rule on its own training data. Its first split hashed all values together and put the same general-knowledge question in both parts, so the split uses only the variables that change the expected outcome, which each prompt test marks; a default that treated every variable as outcome-changing when none was marked put one expected outcome in both parts. Excluding test cases after development has seen them would make the formal distribution depend on which test cases development happened to draw, and on outcomes when only failures are excluded. A fixed split depends on neither. | Each prompt test needs at least one outcome-changing variable. The claim covers the held-out half of the distribution, baseline trials can no longer reuse the incumbent's development trials, and prompt authors never see the evidence of a formal failure. |
| D44 | Revised by D61: after an attempt ends with formal failures, have a contract author session add development-only outcome-changing values that exercise each failed test's failed requirements (user ruling, 2026-10-04). | Showing development the failing held-out test case would tune the candidate on the content that certifies it. Moving shown test cases out of the held-out part would bias later certifications toward content the candidate passes. Rerunning existing development test cases of the failed test finds nothing when no development value triggers the failure, and then an unchanged candidate that still meets the commit gate is committed again. A description of the failure written from the held-out test case could leak its content. | A contract author session and new development trials after each failed attempt. The development distribution no longer matches the held-out distribution, so development counts restart and the commit gate measures the harder distribution. |
| D45 | Within an attempt, certify a prompt test's development cells first and open each other scope cell only after every development cell and every cell below it are certified (user ruling, 2026-10-04). | Running every scope cell at once spent about 500 formal runs of P15 in stronger cells, twice, on a candidate that then failed in the weakest cell. Certifying cells one at a time in a total order would waste nothing but serialize up to 15 cells; models and efforts are only partially ordered, so cells that cannot be compared run together. | A certification takes longer in wall time: with 15 cells it runs in 7 waves. A failure in a stronger cell is found later. |
| D46 | Keep held-out content in a held-out directory and a held-out results folder, and have each harness sandbox deny every session whose output reaches development reads of both. | Withholding held-out content from a session's brief does not stop the session from reading it: the prompt author's copy and the contract author's directory sit inside the campaign directory, and both harnesses' sandboxes allow reads anywhere. Denying files by name fails in Codex once a file is replaced, and leaves running formal trials' run directories readable. | Each harness's session settings carry a deny-read list; the campaign storage layout changes; a host without a working sandbox cannot run the optimizer. |
| D47 | Reproduce each formal failure group in development, by behavior, before tuning against it; replace test cases that do not reproduce, up to 4 rounds, using stress settings when needed (user ruling, 2026-10-04). | P15 tuned four times after a formal failure that development had not reproduced; each edit traded the failure for another rare one, and the development values added for it found a different behavior of the same requirement. Sending every formal failure straight to development tunes without a target. | Up to 400 reproduction trials per failure group, a behavior list per requirement in the contract, and a pause when a group does not reproduce. |
| D48 | A change to a command that a prompt tells the model to run keeps the certification current while the prompt stays unchanged (user ruling, 2026-10-04). | A certification measures the model's behavior under the prompt. Fixing a defect in a command the prompt names, such as a bundled script that misquotes a path, needs no change in what the model does, so repeating the certification would spend trials to measure behavior that did not change. A command change that does need different behavior also changes the prompt, and a prompt change is material. | A command fix can change trial outcomes, for example by turning a failure caused by the defect into a pass, without a new certification. The prompt's author is responsible for changing the prompt when a command change needs different model behavior. |
| D49 | Record the certification parameters with each certification, and keep it current after they change only while its claim implies the new one (user ruling, 2026-10-04). | A certification of a pass probability above 95% at error level `α` also proves every weaker claim: a lower minimum pass rate, or a higher error level. It proves nothing about a stronger claim, such as a minimum pass rate of 96%. | A release that raises the minimum pass rate or lowers the error budget makes every certification under the old values historical; one that relaxes them leaves certifications current. |
| D50 | Identify the judge by a version number that CAT increments whenever a property that can change a verdict changes, and make a certification historical when the judge version changes (user ruling, 2026-10-04). | The judge's role profile, prompt, rubric, decision rule, result schema and evidence renderer each can change verdicts, and the code recorded only the judge's model. One declared number covers them all and needs no per-property comparison. Re-judging retained trials could keep a certification current across a judge change, but it needs retained evidence and a new attempt per change. | A judge change makes every certification under the old judge historical, even when the model's compliance is unchanged. A judge property changed without a version increment fails the build. |
| D51 | Remove a certified campaign's files from `.cat/sessions/` once its candidate is delivered or the user keeps the incumbent, and keep a certification record of a few kilobytes in the project (user rulings, 2026-10-04); records accumulate in `certifications.json` beside `prompt.json` (user ruling, 2026-10-16). Delete a trial's two project copies, its effects and its initial project, once its passing verdict is recorded, and keep a failed trial's (user ruling, 2026-10-17). | A campaign's run directories take about 1.7 MB per trial when the project is small, and a finished certification needs none of them. Each project copy holds the whole staged project: in the 2026-10-17 read-file campaign the two copies took about 230 MB per trial, and nothing reads a passing trial's copies. Without a record, deleting the snapshot would leave nothing from which to report whether the delivered prompt's certification is current. A record under `.cat/sessions/` would be local to one clone, and committing trial results would put megabytes into the repository. A separate history file keeps CAT from rewriting `prompt.json`, which the user writes and CAT only reads, and keeps the records of both harnesses and of earlier certifications. | The history is a committed project file that grows by one record with each certified delivery. After cleanup, a certified campaign cannot be resumed or diagnosed, and its evidence cannot be re-examined. A campaign that ends any other way keeps its files until the user removes them. A passing trial's file changes cannot be re-examined. |
| D52 | Treat every external file as a read-only member of the prompt family: CAT reads, stages and measures it but never edits it (user ruling, 2026-10-05). | Letting the user authorize edits to an external target meant a delivery could change files outside the project that other projects or users share, with a separate preflight and change record for them. | A requirement that needs an external edit must be met through an in-project prompt file, or the campaign stops or is revised. |
| D53 | Keep sampling the working candidate after a round that promoted no attempt, and edit again on its next failure; development has no plateau outcome (user rulings, 2026-10-05 and 2026-10-06). | Pausing at every round without a promotion ended development whenever attempts could not be proven better, although the working candidate might already meet the commit gate or be close to it. A plateau limited to a candidate with more than 2 failures in a category still ended E1 after 15 rounds and E7 after 5, on failures that later rounds could target with new evidence. | A candidate below the gate keeps spending development trials and prompt author rounds until a category reaches its 200-trial review checkpoint, development stalls and the user chooses ([§2.7](#27-development-commit-gate-and-edit-or-continue), user ruling, 2026-11-11), or the user stops. |
| D54 | Treat the in-project target of a prompt-source link as a prompt file (user ruling, 2026-10-05). | A prompt source that is a link has its content in the target, so forbidding the target left the prompt source uneditable while the prompt author was told it could edit it; every attempt that edited it was rejected. | CAT may edit an in-project file that the loader reaches only through a link, which other in-project readers of that file also see. |
| D55 | Treat a trial turn that reaches its time limit with no model output, and no hook still running, as an infrastructure attempt (user ruling, 2026-10-06). | A provider overload left a Codex trial with no event for 60 seconds: the load balancer logged `server_is_overloaded`, the harness reported no error, and the time limit judged the provider's failure as "no reply". That failure counted toward a plateau, although a turn the provider never answered says nothing about the prompt. | A harness-reported provider error is not required, because Codex reported none. A model that thinks past the limit without emitting any item or token usage is indistinguishable from a provider that never answered, so it is also an infrastructure attempt; if it repeats, the third infrastructure failure of that logical trial pauses the campaign instead of hiding it. |
| D56 | Give each prompt author the evidence section of every failing trial it receives, with its tool calls, exit statuses and outputs (user ruling, 2026-10-06). | Prompt authors received replies and check results but not commands. In E1 under `gpt-6-luna`/low, prompt authors wrote that the records "do not establish whether handbook access was attempted", so they could not tell a mistyped `read-file` path (exit 127) from a skipped read, and rounds kept targeting the wrong cause. | The prompt author's input grows by one evidence section per failing trial. |
| D57 | Treat a provider refusal like a rate-limit rejection, through one hold per harness that every CAT process and nested runner honours (user rulings, 2026-10-06). | In E8 at concurrency 16, bursts of HTTP 403s from OpenAI's edge failed up to 451 of 474 requests a minute. A 403 was an ordinary infrastructure failure, so each failed session freed its slot at once and its trial reran within a minute, while Codex retried each failing turn about 10 times in 12 seconds, so requests rose to about 500 a minute. 403s tracked new connections: a minute after one with 10 or more new connections had a 403 52% of the time, against 6% below 10. A per-process backoff leaves other campaigns and runners connecting. Codex's own retries stay at its defaults: it accepts no retry limits for its built-in `openai` provider, and a provider under another id changes the requests Codex sends, such as its `version` header. | Every CAT process of a harness waits while one of them is refused. A refusal that persists past a 30-minute hold pauses the campaign instead of retrying forever. Sessions already running when a hold starts still make Codex's own retries, at most about 11 requests each. |
| D58 | Have each prompt author attempt correct every kind of failure it receives, other than a test or contract defect, an infrastructure fault or a conflict; when a kind fails again after an earlier attempt targeted it, explain why its instruction must be followed instead of restating it (user request, 2026-10-07). | In P15's development of the Codex read rule under `gpt-6-luna`/low with a 5,000-token output limit, 8 of 13 failures in 1,200 lazy-load runs began with a mistyped or invented command path, and they went on to give up, skip the rules or list a whole directory; no edit had targeted them because they looked like model limitations. An edit that restated the instruction behind a recurring failure, finishing every part of a file, did not change its rate over 500 runs. | The prompt author's manifest groups the failures into kinds and names the hunks for each, and CAT rejects a manifest that leaves a correctable kind without a hunk. The prompt author also receives the lineage's earlier manifests. An attempt grows with the number of kinds; the minimality pass still removes hunks that the promotion replays do not need, so a kind whose hunk is removed returns through a later round. |
| D59 | Add six approaches learned from tuning a prompt by hand, and let each round continue a prompt test's approach list where its previous round stopped (user ruling, 2026-10-07). | Hand tuning of a Codex file-reading prompt found edits that changed results noticeably and that the first three approaches did not ask for. Removing examples that replies copied moved correct search answers from 10 points below the rate without the prompt to 11 points above it. Stating the consequence of `max_output_tokens` beside the instruction cut its use from 4 in 100 runs to none. Prescribing the quoted command form, which replies could not misapply, instead of the piped form cut failures from 21 in 250 runs to 5. Putting the text to copy last on its line cut miscopies from 12–15 in 550 runs to 4. Defining a placeholder before its use cut wrong paths from 4 in 250 runs to 1. Stating the finished command instead of a line range to build cut wrong re-reads from 4 in 59 runs to none in 52, and writing the plugin directory in place of its placeholder cut failures from 4 in 250 runs to 1. Restarting the list each round would never reach approaches after the third. | A round still makes 3 or 2 attempts, so a prompt test reaches all nine approaches only after three weak or five sequential rounds. The evidence comes from one prompt and one harness, and the order of the new approaches is a guess; the recorded per-attempt promotion results measure both. |
| D60 | Make a prompt test a directory holding `scenario.md` with variables, turns with `{{name}}` placeholders and assertions, plus `fixtures/` copied into each trial's workspace with placeholders replaced, and write its test cases to a values file at delivery (user rulings, 2026-10-10). | Prose context let the contract author describe a workspace that trials staged differently, and fixed text gave one test case per scenario. Model-written fixture programs would put unvalidated code between the contract and the trial. Keeping test cases only in campaign state would lose them, so a later campaign could not reuse them. | Every recorded scenario must be converted, and a later campaign's held-out part holds only new test cases whose expected outcomes differ from committed ones. |
| D61 | Split test cases into the development and held-out parts by a salted hash of their normalized expected outcome, keep committed test cases in development, and refuse a new development test case whose outcome equals a held-out one (user ruling, 2026-10-10). | Hashing the variables that change the outcome, which each test marked, depended on the contract author marking them; a missed mark put one answer in both parts. Hashing all values put the same answer in both parts in different workspaces. | A prompt test needs at least 2 distinct expected outcomes in each part, and test cases that differ only in filler share a part. |
| D62 | Superseded by D158: add to every prompt test an assertion that the reply's result matches the test case's expected outcome, a guard when every other assertion is a guard and an effect otherwise (user ruling, 2026-10-10). | The core-task requirement asked the judge whether a reply was correct and complete, which judges decide less consistently than a named answer, and every judge error counts against the minimum pass rate. | Every trial needs a judge session, and every test case needs an expected outcome. |
| D63 | Decide a mechanical assertion with a tool built into CAT, named in its `tool` key and verified by CAT's unit tests, and use the judge for every other assertion (user ruling, 2026-10-10). | Checks written by the contract author needed known-good and known-bad controls, which the contract author also wrote, so they validated nothing the author did not already believe. | A closed set of built-in tools to implement and maintain; an assertion that no built-in tool fits stays with the judge. |
| D64 | Generate filler with value generators built into CAT, recorded in the values file as a name, version, seed and parameters (user ruling, 2026-10-10). | Storing every generated line would make values files megabytes long. A model writing filler costs tokens on every test case and can place answers in it. A program that the contract author writes would run unreviewed code. | Each generator keeps every version, so old values files rebuild the same files; filler only looks real line by line. |
| D65 | Revised by D74: certify each cell at a minimum pass rate `p_min` that the user confirms per campaign, between 0.80 and 0.99, with a default of 0.95, and require each assertion's pass probability to be no more than 0.05 below its rate without the target prompt (user ruling, 2026-10-10; the range and the control mixture are internal design). | A fixed 95% cannot express a prompt test whose agent fails often for reasons the prompt cannot fix, and certifying only against the minimum lets a prompt that degrades a guard below its unprompted rate pass. A minimum below 0.80 tells the user little; above 0.99 needs 474 all-pass trials per cell. | Control trials pair with formal trials in every certified cell, the commit gate and caps depend on `p_min`, and an attempt ends `not certified: below control` when the control comparison proves a regression. |
| D66 | Before confirmation, run about 20 control trials per prompt test in its weakest cell on development test cases, and show each assertion's pass rate in the proposal, warning on a guard below the minimum pass rate `p_min` (user ruling, 2026-10-10). | Waiting for the formal phase to learn that a guard fails without the prompt spends an attempt's allowance on a contract error. Refusing a proposal on pilot rates would decide a question that only the user can: whether the agent really fails without the prompt. | About 20 trials per prompt test and revision before confirmation, which spend no allowance. |
| D67 | Partly superseded by D82, which replaces fixture `patterns` with links in `workspace/`: write the data sections of `scenario.md`, `## Variables`, `## Fixtures` and each assertion, as `- **key**: value` items; let only `## Scenario` and its turns hold prose, which is their `description`; and name each prompt test's fixture files with glob `patterns` that are copied in list order, the last copy of a path winning, so prompt tests share files from a pooled `fixtures/` directory (user rulings, 2026-10-10). | Bare `kind:` and `tool:` lines look like prose that starts with a word and a colon, so a reader cannot tell structure from statement without knowing the parser's rule, and a table needs `\|` escapes and one-line cells. Prompt tests of one guidance kept identical copies of their files, and implicit inheritance from ancestor directories gave every prompt test each file its ancestors hold, even the ones it must not see. Copying in list order gives what a person copying the list by hand would get. | Every recorded scenario is converted again, a shared pattern for a name with braces must escape them, and a pattern placed early can be silently replaced by a later one. |
| D68 | Let an assertion leave a failure of its built-in tool to the judge with `on_tool_failure: judge`; a passing tool still decides it, and `fail` stays the default (user ruling, 2026-10-11). | A word match accepts the common wording of a semantic assertion but fails replies that satisfy it in another wording, such as a hyphenated name (H34); a judge alone would put every common reply at the risk of a judge error. | The judge prompt changes, so the judge version increments and certifications under the earlier judge become historical. A tool given `judge` must pass no reply that its description rejects, which CAT cannot check. |
| D69 | Install the plugin under test in each trial from a copy that holds the snapshot's prompt files, and install CAT in its trials only when the plugin depends on CAT (user ruling, 2026-10-11). | Trials installed one fixed CAT artifact, so a candidate's edit to a prompt file that the plugin ships, and a control's emptied copy, never reached the trial agent, and a campaign could not measure its own target. Installing CAT beside another plugin would measure a combination that the plugin's users without CAT never run. A mapping from source to a built base, rather than a rebuild per candidate, keeps a candidate's trials free of the project's build. | A build step that transforms a prompt file is outside the mapping, so such a file cannot be a target. A hook that the user has not approved does not run in trials. The contract author must judge the dependency on CAT, which the user confirms. |
| D70 | Derive requirements from the user's goal before the prompt system, and let a test revision rewrite a failing prompt test without confirmation while it keeps the confirmed requirements and the test design rules (user rulings, 2026-10-13). | Deriving requirements from the prompt system alone, as the first read-file certification start did without the target or the goal, turned every obligation of a 608 KB prompt system into a requirement and produced tests of how the bundled scripts work rather than whether a file reaches the agent whole. Classifying a faulty test as *not guidance* stopped progress until the user revised the contract, and confirming every test revision would ask the user to decide how to test, which the user delegated. | D124 later removed the extra requirements, so a prompt obligation outside the goal no longer reaches the contract. Each test revision costs a new lineage, a new incumbent baseline and new test cases, and ends a running attempt without refunding its allowance. |
| D71 | Optimize exactly one target prompt file, refusing a directory, and let control trials empty only that file (user rulings, 2026-10-13). | One prompt file is the focus of an optimization; the rest of the prompt system is the context it runs in. Emptying every in-project prompt file measured an agent with no project rules at all, so the guard pilot and the control comparison credited or blamed the target for the effect of the other rules. | A prompt system with several files needs one campaign per file it optimizes. The prompt author may still edit every in-project file that the prompt system loads. Control trials load those files as the incumbent has them, so the control comparison attributes a candidate's edits to them to the candidate along with its edits to the target. |
| D72 | Let control trials also remove every dependent of the target, which the contract author lists and the user confirms with the proposal, and nothing else (user ruling, 2026-10-13). | Emptying the target alone left in place the hooks and routes that exist only to serve it, such as the Codex PostToolUse hook that repairs `read-part` output, so control trials measured an agent with part of the target's mechanism still active. Removing more than the dependents would again credit or blame the target for the effect of other rules (D71). | Whether a part exists only to serve the target is a judgment, so the contract author makes it and the user confirms it; a wrong list biases the control comparison. A file that still has another purpose keeps any mention of the target. |
| D73 | Revised by D74: compare each assertion of a certified cell with the incumbent as well as with control, on incumbent trials paired with the candidate formal trials, with the same 5-point margin, decisions and cap (user ruling, 2026-10-13). The reference is the incumbent recorded at the fork, not the best candidate so far, which only guides development. No assertion needs to be proven better than the incumbent's: a candidate must be better overall only in a cell whose incumbent is below the minimum pass rate, which claim (b) already requires, and where the incumbent already meets that rate, no worse suffices (user rulings, 2026-10-13). | The minimum pass rate, the control comparison and the whole-trial comparisons with the incumbent can all pass while a candidate passes one assertion less often than the incumbent did, trading a guard for an effect. The baseline trials are unpaired and measure whole trials, so they cannot decide a per-assertion comparison. | Each certified cell runs up to one incumbent trial per pair, as many as its control trials, so formal cost rises by up to the number of pairs. Requiring every part of claim (a) adds no error budget, but a guard that both pass almost always needs many pairs in both comparisons. |
| D74 | Run the control and incumbent comparisons only when the minimum pass rate `p_min` is below 0.95; at 0.95 or above, certify a cell on its minimum-pass-rate part alone and say in the certification record that the comparisons follow from it (user ruling, 2026-10-14). | A trial passes only when every assertion passes, so `pC(k, a) ≥ pC(k) > p_min ≥ 0.95 ≥ pR(k, a) − 0.05` for either reference `R`: a true minimum-pass-rate claim makes both comparisons true. Running them anyway added no assurance, yet a comparison on a guard that the candidate and its reference both pass 99% of the time was undecided at the cap of attempt 1 6% of the time, and 17% of the time against a reference that always passes, and even a perfect candidate needs 105 pairs against the 93 formal trials of the minimum-pass-rate part. | At `p_min ≥ 0.95` no control or incumbent trial runs in certification, so a certified claim rests on the minimum pass rate alone. Below 0.95 the comparisons and their cost are unchanged. |
| D75 | Revert a promoted candidate only when its development 95% Wilson upper bound in an addressed cell is below its predecessor's development 95% Wilson lower bound there, so the two intervals do not overlap (user ruling, 2026-10-14). | The predecessor's observed rate carries its own sampling error, so comparing with it withdrew a candidate as good as its predecessor 25–36% of the time. With non-overlapping intervals and a predecessor of 50 trials, that falls to 2–6%. Refusing at commit a candidate clearly worse than the best earlier committed one was considered and dropped: a candidate that meets the commit gate has an upper bound of at least 99.57%, above any earlier candidate's lower bound of at most 98.1% at 200 trials, so the rule could never fire. | A clearly worse candidate takes longer to withdraw: one at 70% against a predecessor at 90% is withdrawn within 50 trials 58% of the time rather than 99%. Each revert record holds the predecessor's lower bound instead of its observed rate. |
| D76 | Call the gate that a development cell must meet before a commit the commit gate rather than the readiness gate (user ruling, 2026-10-14). | Passing the gate permits a commit, which starts a certification attempt; "readiness" did not say ready for what. "Certification gate" would suggest that passing it certifies the candidate, which only the formal trials do. | Reports, the remaining-work kind and the status JSON use the new name; stored campaigns are unaffected because the gate's state is derived from trial counts. |
| D77 | Have the contract author write prompt tests as files in a draft directory that CAT seeds with the recorded ones, keep in the proposal only what belongs to the contract, and move work that needs no judgment into CAT: the plugin under test, the hook registrations and the recorded prompt tests before the session, and the `contract check` and `contract fixtures` commands during it (user rulings, 2026-10-15). | Restating every prompt test in the proposal JSON made the author re-type each cited scenario's turns, variables and assertions, about 5,000 characters for the four scenarios of `read-file.md`, and let the user review a form that delivery later converted. Leaving the plugin under test to the author made it read the distribution build to find where each file lands, which a comparison of file contents settles. Validating only after the session made the author write its own checks. Ending an inspection turn before writing anything made a session that reached its time limit leave nothing. | The scenario format gains a section, CAT needs a plugin-matching step and two commands, and a draft directory must move into the held-out directory when the session ends. |
| D78 | Read the plugins that trials install from the prompt test configuration, a committed `prompt.json` in the target's test directory that lists them for each harness, and install each plugin that the project builds from a build that `start` runs on the fork commit instead of from the user's installed copy (user rulings, 2026-10-15). This replaces deriving the plugin under test and its dependency on CAT from file contents (D69, D77). | Deriving the plugins guessed: a plugin that ships none of the target's files was never installed, and a dependency on CAT rested on a search for CAT's names. An installed copy can predate its sources, as CAT's did on 2026-10-15, when it lacked a fix that the build output held, and neither harness records which sources an installed plugin came from. Running the project's own build command works for any language and build tool, and a list in the configuration lets one campaign install several plugins. | A target needs a configuration before its first campaign. Every campaign start runs the project's build. A prompt file that the build transforms still cannot be a target. |
| D79 | Give each host session a CAT session directory, `.cat/sessions/<session-id>/`, that one component creates with a marker naming the harness and its configuration directory, and remove a session's directory at a later session start once the marker is more than 24 hours old and the harness no longer has the session's transcript (user request and rulings, 2026-10-16). | A shared temporary directory ties no file to the session that wrote it, so nothing can remove a session's files once the session is gone. Neither harness tells plugins when it deletes a session, and a transcript is what the harness keeps to resume one. The marker locates the transcript, because the configuration directory differs between sessions; the 24 hours cover a Claude session whose transcript appears only with its first turn. | A session without a transcript, such as an ephemeral Codex run, loses its directory to another session's start after 24 hours. A directory without a marker is never removed. When a harness reports deleted sessions, that report replaces the sweep for its sessions. |
| D80 | On Linux, deny a Codex session its whole results folder as one path, which leaves its writable project and home readable, unless read-only evidence lies under that root (user ruling, 2026-10-17). | One path per other run made Codex shorten the list and trial agents refuse their own files (H35), and missed runs that start later. Denying the CAT session directory would also hide the development trials' transcripts from judges, which run under the held-out results folder, because a read-only allowance cannot escape a denied parent (H35). | macOS, Windows and sessions with evidence under the results folder keep one path per denied file and directory until a probe shows the root deny works there. Codex session environment version 5 makes earlier Codex results historical. |
| D81 | Name the per-session directory the CAT session directory and keep it under `.cat/sessions/<session-id>/`, and leave the former `.cat/work/` in place (user request and ruling, 2026-10-17; the move of each marked `.cat/work/<session-id>/` at session start was removed in `f00804a7a5`, 2026-11-04). | The directory belongs to one session, and `.cat/work/` named neither that nor its contents. Moving existing directories at each session start kept a resumed session's campaigns, but it was an exception to the rule that only plugin installation migrates plugin data; `f00804a7a5` removed it, so that only plugin installation migrates plugin data. | A session directory under `.cat/work/` stays there until the user removes it: a session resumed from before the rename does not find its campaigns, and the sweep never removes such a directory. CAT never moves or deletes `.cat/work/` or its former shared `temp/`. |
| D82 | Give each trial a workspace that holds the prompt system and its prompt test's `workspace/` directory, the root of the trial's workspace, in which each symbolic link that leads outside `workspace/` reaches the trial as a copy of its target and each other link stays a link, instead of a copy of the whole fork with `fixtures/` files that glob `patterns` select (user rulings, 2026-10-17). | Each trial of the read-file campaign copied the whole project twice, about 230 MB per trial, for tests whose agent read only its fixtures; the project's other files were also material that an agent could search or read by accident and that the test never chose. Patterns needed a rule for where each matched file lands, and that rule differed for fixtures and for project files; a directory that mirrors the trial's workspace shows the layout as the trial sees it, and a link places a shared or project file at any path. The base source keeps every file that the harness, the loader configuration or a trial plugin reads from the project, so the prompt system that loads is unchanged. | A trial that needs a file its prompt test does not link fails, and the guard pilot shows it; every stored guard pilot reruns once; every recorded `fixtures/` directory and `## Fixtures` section is converted; a checkout that cannot create symbolic links, such as Git for Windows without `core.symlinks`, cannot run a prompt test that links. |
| D83 | Retire the contract's ignored files, the proposal's `ignored_files` and its "Ignored files" section, without compatibility: a trial receives a file outside the prompt system only through a symbolic link in its prompt test's `workspace/` (user ruling, 2026-10-18). Since D139 a file that the target refers to in its text also reaches every trial when the contract declares it in `referenced_files`; the contract's other ignored files stay retired. | Since D82 the base source holds no ignored file, and a link in `workspace/` reads its target from the draft or the live project, so a listed ignored file reached no trial; keeping the list would have the contract author name files that nothing uses and refuse a confirmation for a missing one. | A campaign stored with `ignored_files` no longer loads, and a contract author that still writes the key has its proposal refused. An undeclared reference to a file outside the prompt system stays absent from trials. |
| D84 | Hold admissions only on a rate-limit rejection or a provider refusal; high reported utilization, even 100%, only stops `w` from growing (user ruling, 2026-10-18). | A read-file campaign's trials ran through a load balancer with two Codex accounts. One account reported 95–97% of its 5-hour window used, so the 95% rule held every admission for over four hours while the other account still had allowance. A harness reports only the windows of the account that served the session, so utilization cannot show that no account can serve the next one; a rejection can. |
| D85 | Derive the contract from the files that load in trials, never from those that load only in the user's own sessions; a prompt system that depends on a plugin lists it in its prompt test configuration (user ruling, 2026-10-19). | The fifth E1 and sixth E7 Codex runs listed no trial plugin, yet the contract author's request listed the CAT rules and user rules that the user's harness loads, so the proposals carried 11 and 17 requirements from files that no trial receives. Tests of those requirements would measure prompts that the campaign cannot edit or load, and a prompt system's users who do not install CAT never receive them. |
| D86 | List every file that trials receive before any trial runs, derive the files that hooks and MCP servers run, and refuse what a trial cannot receive: a missing or external import, a hook that fails only in a trial's workspace, and a candidate that loads a file its trials do not receive (user rulings, 2026-10-19). | In the first Claude E1 run, the target `CLAUDE.md` held only `@AGENTS.md`, CAT did not derive `AGENTS.md`, and 84 trial sessions received `CLAUDE.md` without it, so the incumbent measured an empty prompt and nothing showed it. Copying the imported files into each prompt test's `workspace/` instead would keep a candidate's edits out of trials, and the tests would need an update whenever the prompt system changed. Hooks and MCP servers also inject context, from files that no instruction file names. | A command's files are derived only when the command names them by path; what a hook reads is checked only by running it with one input, so a hook that reads other files under another input can still fail in trials. Running the hooks at `start` runs project code, as the project's build already does. |
| D87 | Deny every nested session reads of the user's project, except its own run directory and the evidence it reads, and give a Claude session only the host's deny and ask rules, not its grants (end-to-end finding, 2026-10-20). | A trial that reads the project measures the incumbent prompt system instead of its candidate, and a judge that reads it can judge against the incumbent. Copying the host's grants gave trials the host's additional directories, which held every sibling worktree. | A grant that a trial needs and the host's settings supplied must now come from CAT: it allows the `Skill` tool in every nested Claude session, and a trial that needs another host grant, such as web search, is denied it. |
| D88 | Let every nested session write only its run directory, its home and the user's npm and Maven caches, never the other paths that the host may write (user ruling, 2026-10-20). | The host may write the user's Claude and CAT directories, which a trial must neither change nor use to reach the user's state. Trials still share the dependency caches, so that each one does not download the same packages again. | A tool that a trial runs and that writes elsewhere in the user's home, such as a Gradle cache, fails until CAT grants its cache. The user's `MAVEN_OPTS` reaches every nested session. |
| D89 | Extend a triggering test case's passing streak until it is unlikely for the working candidate, with no upper limit, rather than stopping at 4 replays (user ruling, 2026-10-20). | With 4 runs, a fix can be shown only where the working candidate passes less than about 56% of the time, since `p^4 < 0.10` needs `p < 0.56`. In the Codex E7 campaign under `gpt-6-luna`/low, the working candidate passed its failing `concise_explanations` test cases 33 of 35 to 40 of 41 times, so attempts 10 to 19 each passed every promotion run and were all rejected (end-to-end finding, 2026-10-20). | A fix on a test case that the working candidate passes most of the time costs many targeted replays, about `2.3 / (1 − p)`, run one at a time: 32 at 39 of 41. A test case that the working candidate passes 3 of 4 times can now count as fixed. |
| D90 | Treat `CLAUDE.md` as Claude Code's prompt file and `AGENTS.md` as Codex's, so that a Claude control trial loads only `CLAUDE.md` files (user ruling, 2026-10-20). | Claude Code 2.1.304 loads `AGENTS.md` in place of a `CLAUDE.md` that is missing or empty. A control trial of a `CLAUDE.md` that only imports `AGENTS.md` therefore still followed the target: 59 of 60 Claude guard-pilot control trials closed with the motto that the emptied file required (end-to-end finding, 2026-10-20). | A Claude control trial loads different instruction files from the user's sessions when those load `AGENTS.md` beside or in place of `CLAUDE.md`. |
| D91 | End-to-end checks prove only what a real harness must show: each harness's runners work and prompt tests run through them, a trial uses a host tool, and a real ESC is recorded. Behavior that depends only on harness events is proven by unit tests that replay events recorded once from a real run, and behavior that depends on Git by tests on a real repository (user ruling, 2026-10-20). | A live campaign costs hundreds of nested sessions per claim, while a recording replays in milliseconds and still fails when a new harness version changes its events. | A recording proves the behavior of the harness version that produced it; a harness change that alters the events needs a new recording. |
| D92 | Show a certification's environment as one block, `Certified for the following environment:` followed by the harness and its version, the trial plugins with their versions, and every other recorded condition in words that need none of CAT's terms, and have the skill write a missing prompt test configuration from the user's choice among the installed plugins (user rulings, 2026-10-21); CAT's own version has two parts, such as `1.0`, and `status` of a finished campaign that cleanup has not removed shows the block too (user rulings, 2026-10-22). | A certification holds only for the environment it measured, and the plugins that trials install are the user's choice; a claim that does not name them reads as covering users with other plugins, CAT included. Asking from the list of installed plugins keeps the user from writing `prompt.json` by hand. | Plugin versions join the measurement identity, so updating a trial plugin makes a certification historical, as a change of its base copy already did. |
| D93 | Identify CAT among the trial plugins by its manifest's `repository` URL, compared after ignoring the letter case of the scheme and host, a trailing `/` and a trailing `.git`, never by the plugin's name or marketplace, and record each trial plugin's repository in the campaign, a plugin recorded without one counting as not CAT (user ruling, 2026-10-21); only `https://github.com/holdmyspot-com/cat` is CAT's repository, and the former `https://github.com/cowwoc/cat` is not (user ruling, 2026-10-22). | A name is chosen by whoever publishes the plugin: another plugin may be named `cat`, and CAT may be installed under another name or from another marketplace, so a name match both admits a stranger and misses CAT. Exact URL comparison would miss CAT over spellings that name the same repository. Deriving the repository of an older campaign's plugin from its base copy would make loading a campaign read campaign storage. | A CAT release whose manifest states another repository URL, such as the former `https://github.com/cowwoc/cat` that CAT 1.0.x and 1.1 manifests state, is not CAT in trials, so its rules and `.cat/rules/` load in no trial. A campaign started before CAT recorded repositories treats every trial plugin as not CAT until it is started again. |
| D94 | Name no model provider in a certification's environment or measurement identity (user ruling, 2026-10-22). | The provider name that Codex reports is only the name configured in its `config.toml`; behind a proxy such as codex-lb it does not say who serves the model, and Claude Code reports no provider at all. A fact that one harness can state wrongly and the other cannot state is not a condition to certify against. | The `Model` line reads `Model: <model>, reasoning <level>`. Stored campaigns and certification histories that carry the retired condition load without it. |
| D95 | Neither record nor control the host machine's programs and outside sources, such as MCP servers, websites and web search: they are not measurement conditions, never material and never compared. Every certification's environment block and every `status` report state this as a limitation and recommend running the campaign, and the sessions that later use the prompt, in the same container image to limit changes to them. A stored campaign or certification history that records the retired host tools or external sources conditions loads with them dropped, and a pending measurement change that names only them is dropped (user ruling, 2026-10-22, superseding the earlier ruling of the same day to record them). | CAT cannot snapshot the host environment; short of a container, nothing it records would let a user reproduce it. Which tools a trial runs varies from trial to trial, so recording them gives noise and making them material gives false alarms that pause campaigns. The candidate, control and incumbent trials paired within one attempt run on the same machine at the same time, so they already share the environment that the comparison depends on. A container is the user's means to limit changes to it. | The tools that trials invoke usually do not affect prompt optimization, but sometimes do; a certification stays current when they change, and only the limitation and the container recommendation warn the user. |
| D96 | Revised by D123: give each harness's plugin a runner skill for the other harness, and have it download the other harness's CAT release archive, verified against the release's checksums, when neither that harness's installed CAT plugin of the same version nor an earlier download exists (user rulings, 2026-10-22). | A plugin that bundled the other harness's classes and plugin files would grow for every user to serve a skill few run, and one that required the other harness's plugin installed would fail for a user who never installed it. Downloading the published, checksummed archive of the same version reuses the installer's trust model and costs nothing until the skill first runs. |
| D97 | Write harness transcripts only when the caller passes `--session-transcripts`, copy them into the run's artifacts and list them in the receipt (user rulings, 2026-10-23: "1a, 2a"). D151 narrows it: every run keeps its harness session in its isolated home, which never leaves its slot, and the option decides only the copy (user ruling, 2026-11-19). The option no longer needs `--keep-run`, which is removed: every run's results are copied (user ruling, 2026-11-19). | Transcripts on disk by default would keep every trial's conversation, which callers rarely read; a caller that tests what a harness records, such as a plugin's effect on the transcript, had no way to get it. | Optimizer trials pass the option, so a campaign keeps the transcripts that its records read. |
| D98 | Give a session's commands one set of limits in both harnesses from one harness-neutral definition: the run's home as their home, no harness credential in their environment, and no reads of any harness's login or configuration or of other runs (user ruling, 2026-10-23); amended 2026-11-02 by user ruling: a Claude session's commands receive Claude's connection credentials, which the parent has too (amended 2026-11-23 by D162: they receive none); amended 2026-11-02 by user ruling ("Allow session's own login"): the commands may read the session's own login in the run's home, a copy of the user's login (amended 2026-11-23 by D162 and D163: the commands read no login, and the copies of the source home's login files are denied to them too), while the user's real logins and the other harness's stay denied. | A Codex session's commands kept the user's home, and a Claude session's commands received the provider token, so a harness started from a command reached the provider in one harness and not the other, and an agent could not predict which. | A command that needs the user's harness configuration, such as a harness CLI started directly, no longer works in a session; it requests a session instead (D99). |
| D99 | Let a caller allow a session to request sessions, which the runner starts outside the session's sandbox through the requested harness's runner with no more than the requesting session's permissions, passing every input and result as a file path (user ruling, 2026-10-23: option C). | Starting a harness inside a session would put credentials in reach of every command and escape the shared capacity, interrupts and evidence; making the caller start every session prevents a session from checking its own work, such as a plugin it just wrote. A broker keeps credentials, capacity and evidence with the runner. | A requested session waits at most 10 minutes for a capacity slot and fails with `capacity` after that; requested sessions request none of their own and are unavailable in optimizer trials. |
| D100 | Remove each prompt file's design goals and comments before any model reads it (plugin build, role briefs, project rules), and make the guidance alone carry every goal (user rulings, 2026-10-23). | Design goals guide prompt authors and comments remind plugin developers why a goal was added. Agents read lazily loaded rules, skill bodies and agent bodies straight from the installed plugin, so removal at injection alone left that text in front of models; a model that needed it showed a gap in the guidance. |
| D101 | Pack a requested session's inputs into one archive inside the requesting session's sandbox, and let the runner open only that archive (user ruling, 2026-10-23: option 4). | The runner copies the inputs with the user's permissions while the requesting session keeps running. Walking a directory that the session controls lets it swap a link or junction into a directory on the walk's path at the moment the runner passes through, so the runner would copy a file the session may not read, such as a harness login; Java refuses a link in such a position only through `SecureDirectoryStream`, which Windows lacks, and checking the copy afterwards cannot tell where a regular file came from. Reading the inputs inside the sandbox makes the sandbox refuse such a read, and a single file in `requests` has no session-controlled directory on its path. | A request may name any file the session can read, not only files in its project; a session whose harness has no command sandbox, such as Claude Code on Windows, can pack whatever its user can read, as its commands already can. |
| D102 | Offer `keep_identity` for every measurement change except loader changes, retaining the identity and accumulated results while recording accepted values (user ruling, 2026-10-24). | The user wants to continue the existing campaign after a plugin-cache change without discarding its measurements. | Reports identify the accepted changes and retained earlier measurements; equivalence is the user's judgment. Loader changes still require restoration or a new campaign. |
| D103 | Codex trials inherit the parent's existing `project_doc_*` instruction-loading settings from `config.toml` (user ruling, 2026-10-24). | Filename fallbacks and instruction-size limits affect which prompt text Codex reads. | Preserve configured values and account for them in the loader configuration identity; implementation is tracked with the instruction-loading follow-up. |
| D104 | Supply `executableFiles()` through `JvmScope`; production scopes retain retry pauses and test scopes do not sleep (user ruling, 2026-10-24). | Consumers need one scope-owned service that tests can control, rather than an inline production instance or a separate constructor argument. | The optimizer, requested runner and both harness runners obtain the service from their scope. |
| D105 | Retain refusal of a symlink in a requested-session input path outside the project; inside the project, a link whose target stays inside travels as a link, and any other link travels as a link to its real target, which the receiving run's sandbox lets it read and not write (user rulings, 2026-10-24, 2026-11-09: "Go ahead with A", read-only copies, detect changes; 2026-11-10: "Apply Option A", the link stays a link; 2026-11-30: read-only symbolic links in the archive in place of copies, D204). | The user chose to preserve the restriction on input paths. A project that uses links, such as E7's, was refused as a whole; an in-project link cannot escape the copy, and a copy of an outside target read at pack time gives the session nothing its sandbox did not let it read. A read-only copy whose changes fail the run keeps a session from benchmarking against a file that production does not have. | Links in an input's path are refused, except the operating system's own entries in a POSIX root directory such as macOS `/var`; a session that writes a copy is refused by its sandbox; plugins and evidence still refuse links; a workspace carries, as a link, each link whose text stays inside it, whose target is either another of its entries or, in a draft, a file that the fork supplies. |
| D106 | Refactor lock coordination into an explicitly shared, process-owned object, supplied by scopes to every lock consumer (user ruling, 2026-10-24). | A mutable static registry shares state across independent scopes and tests; opening and closing another channel to a held file can release its POSIX lock. | Each process scope owns its coordinator, child scopes share it, and reservations outlive open channels. Independent coordinators retain independent state; no mutable static lock registry remains. |
| D107 | Let a session launch either harness, its own included, through CAT's runner launchers, which both plugins hold; inside a nested session whose caller allows requested sessions, the launcher forwards the launch to the nested session's runner, and `--request-depth` lets requested sessions request sessions to a bounded depth (user rulings, 2026-10-25: implemented directly, forward through the broker, keep the runner split for later). | A session that tests work needing another harness, or a grandchild of its own, needed a different command per harness and could not start any harness from a requested session, whose commands are sandboxed and hold no login. Forwarding keeps the login, capacity, evidence and limits with the runner that already starts requested sessions host-side, so no child needs a sandbox exception, a login copy or a credential in its commands. | Supersedes D99's rule that requested sessions request none of their own. A forwarded launch carries only turns, not steering or interrupts. Revised by user ruling, 2026-11-02 ("Allow session's own login"): a session's commands may read the session's own login, a copy of the user's login in its isolated home, so a harness that a command starts directly, such as the prompt optimizer's sessions, can sign in; the user's real logins and the other harness's stay denied. Revised by user rulings, 2026-11-06: outside a nested session, a runner launcher that a session's command runs asks the session launcher that CAT's SessionStart hook starts for that session outside its sandbox. The session launcher starts the session inside its harness's own sandbox, bounded by the intersection of the asking session's policy and the session's needs, because no sandbox on macOS or on hosted Linux runners lets a sandboxed command start a sandboxed child. This supersedes the same day's ruling that started sessions in place, nested inside the asking session's sandbox. The top-level session needs no sandbox exception. `install` removes the exceptions that earlier versions configured and adds a write denial for the session launcher's state folder, `~/.cat/sessions`, so that the session's commands may not write it. |
| D108 | Give the prompt author a compact table of earlier attempts’ kinds and results, with no hunks or line ranges (user ruling, 2026-10-25). | Full earlier manifests grow with every attempt and exceeded Codex’s input limit in a campaign with 417 attempts. The recurrence decision needs only which kinds were targeted and how each attempt ended; the campaign edits already hold what CAT kept of promoted hunks. | One row per attempt, oldest first, gives its number, cell, result, whether CAT rejected its manifest, and each kind’s name, classification and failure count. The prompt author no longer sees an earlier hunk’s wording, only that a kind was targeted and how the attempt ended. Full manifests remain in campaign state; no campaign format or measurement identity changes. |
| D109 | Rank approaches by fit before each cell's round reserves its prompt authors, break adjacent equal-fit ties by the cell's per-approach promotion share in this campaign, and add compatible-instruction combination and load-trigger correction (user ruling, 2026-10-27). Supersedes the approach-order policy of D34 and D59. | Declaration order is a guess and never examines the failures. A short role session can judge which techniques fit the current evidence; the promotion record resolves ties without overriding fit. Combining compatible instructions differs from resolving a contradiction, and repairing a load trigger differs from editing a correct instruction. | One ranking session per cell and round, with triage-style retries and nonblocking declaration-order fallback. Persisted orders preserve assignments on resume; version-43 campaigns upgrade on read, retain their existing nine-approach rounds and rank their next new round. Status records each attempt's approach and its order's origin. |
| D110 | Judge regression replays per prompt test by an exact pooled check: reject when the attempt's failures in a group would occur less than 5% of the time at the working candidate's smoothed failure rate, looking at the end of the first pass and after every 5 paired replays of the attempt and the working candidate, up to 15 (user choice B, 2026-10-27). Run regression replays only after a triggering test case has an unfailed streak of 2 passes, except for a minimality reduction, and stop a rejected attempt's replays at once, in weak rounds too, cancelling its queued replays (user ruling, 2026-10-27). Supersedes the regression wording of D33. | In a live Codex campaign of 115 rounds and 464 attempts, promotion runs were 75% of 17,439 trials and rejected attempts held 80% of them. 258 of 398 rejected attempts had fixed a triggering test case and were rejected only because a regression run failed where the working candidate's single outcome passed, 123 on one failed run; at the observed failure rates an equally good edit failed at least one of 21 regression runs about 59% of the time. 3,760 of the rejected attempts' 7,311 judged runs came after the run that decided the rejection, and 1,608 regression runs went to 140 attempts that failed every triggering test case. In simulation at a 93% working pass rate, the pooled check rejects an equally good edit about 2.4% of the time per prompt test and an 80% edit about 38%. | Up to 30 more targeted replays per prompt test with a failed regression replay, and paired working-candidate replays recorded under their own role, which needs format 45; version-44 campaigns upgrade on read and keep their recorded decisions. A weak round's winner is ranked by its passing triggering and first-pass regression replays, excluding paired replays (user ruling, 2026-10-27), because only an attempt that failed a regression replay receives paired replays, starting with the test cases it failed, so counting them would favour that attempt. A queued reference replay of a rejected attempt that no other attempt needs is not cancelled. |
| D111 | Add a provider-neutral remote-runner testing rule, lazily loaded from the default rules, and a `remote-runner-session` Upterm skill in both harnesses, adapted by backward design from another project's GitHub-specific rule and skill (user request, 2026-10-27). The skill states the requirements that any provider's integration must meet and has the agent inspect the project's own integration (user choice "Requirements only"); organic regression scenarios are added now and the prompt-optimizer certification runs later (user choice "Scenarios now, certify later"). The v1.0 release waits for this work. | A GitHub-specific copy would teach action names and APIs that a GitLab, Buildkite, Jenkins or self-hosted runner lacks, while the hard-won lessons (detached sessions, cleanup order, prompt waits, terminal sequences, transfer sizes, key-refusal wording) hold on every provider. Per-provider reference files would need upkeep for every provider and still miss the project's own integration, which the agent must inspect anyway. A direct rule would load in every session, although only remote-runner testing needs it, and folding it into CI debugging would miss tests that are expected to pass. Certifying before adding would hold the release for a campaign. | The agent derives each provider's mechanism from the project's files instead of reading it from the skill, so an unfamiliar provider costs it more inspection. Until the certification runs, the scenarios record the intended behaviour without measuring it. One more lazy route in the default rules. |
| D112 | Record in the trial record each child that an agent started with its assignment, each message that an agent received from a child with the sending child and its text, and each child's end, in the harness's order, from the events and session rollouts that the trial already keeps; where the harness records only an unreadable form, say so (user ruling, 2026-10-27: "Have a Claude subagent investigate the evidence gap and fix it in CAT"). Let a Codex judge read its trial's evidence read-only, as a Claude judge can, while the rest of the host project stays denied (user ruling, 2026-10-27, option 1). | In the live Codex campaign E5, 21 of 45 failed development trials of the `documented_pair` and `mixed_pair` prompt tests since working candidate 45 failed a criterion because the judge's record lacked the evidence, 11 of them with no other failure: Codex 0.160.0 reports a wait with no receiver threads and no received text, the record dropped the child start and end notifications, the findings exist only in the root's session rollout, and a Codex judge cannot read the transcript path that its evidence section names. Claude's record kept an assignment only as the Agent call's input, a child's report only as its size and a background child's end not at all. Inventing the missing receivers or the encrypted Codex assignments would give the judge facts the trial never showed. | A new judge version for both harnesses, so a campaign resumed on the new build reports a judge change. The record grows by each child's assignment and messages, which are bounded by what the children wrote; tool outputs stay sizes only. A Codex assignment shows only the child's task path, because Codex records its text only in encrypted form. A Codex judge's permission profile grants its trial's evidence read-only, so the transcript path that its evidence section names opens; a sibling trial's run and every other file of the host project stay denied, and on Linux, where Codex's own sandbox cannot let read-only evidence through a denied directory, the bubblewrap wrapper that already starts the app-server replaces each denied directory holding evidence with an empty read-only mount and mounts back only the session's project, home and requests directories writable and its evidence and responses read-only, so the profile's size no longer grows with the runs beside the evidence. Listing each other entry along the path to the evidence (D80) gave a judge beside the 20,522 trial runs of E5 a 3.1 MB profile that Codex could not pass to its sandbox helper ("Argument list too long"), so no judge started; a Linux session with read-only evidence therefore refuses to start when bubblewrap is not on its `PATH`, naming the missing program and how to install it, and the listing remains only for the responses of `--session-requests`. |
| D113 | End a certification attempt `not certified: inconclusive` as soon as a cell is out of reach, when no continuation within its cap can certify its minimum-pass-rate part or an undecided control or incumbent comparison, instead of when it reaches its cap (user request, 2026-10-29). | In the live Codex campaign E5, certification attempt 1 of candidate 60 had the `mixed_pair` cell at 96 passes in 102 outcomes at 13:51Z on 2026-10-29: with 6 failures no state within the cap of 262 certifies, yet the attempt was due to run about 160 more trials of that cell, hours of shared quota, before ending with the same result. The attempt's status already reported that no minimum remaining trial count exists. Stopping a test early without certifying never raises its false-certification rate, and the cap calibration already counts only the paths that certify, so the error budget and every cap stay as they are. | The attempt ends with fewer outcomes in the out-of-reach cell, so a cell that would later have become clearly below is reported `inconclusive` instead; both return to development after reproducing the failure groups, so the action is the same. The other cells keep the outcomes they had, so an attempt that would have reached the keep-improvement conditions of [§2.10](#210-keeping-a-proven-improvement) only through the trials that the cap allowed no longer does; under allocation rule 4 those trials go to the weakest cell, so they rarely add to the other cells. The status names the cell and says that it was out of reach rather than at its cap. |
| D114 | Add an always-injected Codex rule: a command result without an exit status means the command is still running and its output so far may be empty or partial, so the agent waits for the command to end before relying on its output, and never concludes from such a result that a file or command produced nothing (user request, 2026-10-29). | In the live Codex campaign E5, a session's first command returned to the model after Codex's 10-second yield time with no output and no exit status in about 24% of sessions (222 of 935 first commands, 7 of 664 later ones), although the command later completed with the file's content. A child agent then reported that `docs/facts.md` held no supporting sentence, and every one of the 19 matched formal failures of candidate 60's `mixed_pair` cell followed such a read; with no such read the cell failed 0 of 73 times. The prompt under optimization cannot fix this for every project, and a user's own sessions meet the same slow start. | One more rule in every Codex session's context. It does not make the command faster; it costs the agent a wait or a poll when the command is slow. Its certification runs with the other rules' at the end. |
| D115 | Record in the trial record, for each command whose output an agent received before the command ended, what the agent received and that the command was still running, then the command's end with its exit status and complete output, and pass the same to the judge and prompt authors (user request, 2026-10-29). | The Codex trial record renders each command from its completion event, so the judge and prompt authors saw `cat docs/facts.md` succeed with the file's content while the agent had received an empty result after 10.2 seconds. The failures then read as the agent ignoring a fact it had, and 168 prompt-author edits aimed at `mixed_pair` treated the symptoms (answering before a corrected finding, or waiting past the time limit) without seeing the cause. | A new judge version for Codex, so a campaign resumed on the new build reports a judge change. Claude's record is unchanged where its tool results always end with the command. |
| D116 | A trial session's first command starts as quickly as its later ones: the delay that CAT's session environment adds before a command runs is found and removed, or bounded by preparing that environment before the agent's turn starts (user request, 2026-10-29). | In E5, 222 of 935 first commands of Codex trial sessions took 10 seconds or more (one child's `cat docs/facts.md` took 17.2 seconds; its sibling's took 2.5) against 7 of 664 later commands, under up to 8 concurrent trials. A delay that only first commands meet points at per-session setup, such as the command sandbox or a login shell, rather than at the command. It turned a correct prompt into an 11% failure rate in the cell that uses child agents. | Until the cause is known, the fix may change the session environment, which raises its version, so a campaign resumed on the new build reports a measurement change. |
| D117 | Have the skill commit the prompt test configuration that it writes, alone and with a short message, tell the user the commit, and run `start` again; CAT still never commits delivered changes (user ruling, 2026-10-30). | The design had the skill write the file and run `start` again while the user committed it. A live Claude run of the skill on 2026-10-30 showed that the second `start` is refused, because the new file is untracked and a new campaign needs a clean base, so the user had to stop and commit by hand. Exempting the file from the clean-base check would let every later campaign read a configuration that no commit holds, which another clone or worktree of the project lacks. Leaving the commit to the user keeps the history in the user's hands but stops every first campaign of a target. | The skill makes a commit on the user's current branch; a user who wants it elsewhere moves or amends it. A pathspec-limited commit leaves whatever else the user staged uncommitted. A commit hook that refuses the commit stops the skill before `start` runs again. |
| D118 | Treat an untracked or ignored entry that is a character device as absent: the clean-base check does not count it, the fork neither copies nor records it, and no inventory holds it; an empty regular file still counts (user ruling, 2026-10-30). | The same 2026-10-30 run showed that inside a sandboxed Claude Code session, Claude Code lays a `/dev/null` character device over each path it protects (`.bashrc`, `.gitconfig`, `.mcp.json`, `.github`, `.idea`, `.vscode`, `scripts` and more), and Git lists them as untracked, so `start` refused to fork any project there. The session cannot remove them. Ignoring those names would hide a real file the user forgot to commit, and the list changes with Claude Code's versions. Ignoring every special file would also hide a named pipe or socket that the user made. Ignoring empty regular files would hide real ones on the host. | A character device that the user makes in the project is invisible to the clean-base check and to every inventory. Trials never received one, since copying already skipped it. |
| D119 | A run requires `--model` and `--effort` in both runner launchers, outside a nested session and in a requested session; a launch without either is refused before any capacity slot or harness, naming the missing option and how to list the supported values, (user ruling, 2026-10-30: "make model and effort mandatory"); the agent that runs the launcher names both (D123). | Asked why a Claude run without `--model` ran on the user's Claude Code default (both live runs of 2026-10-30 ran on `claude-opus-5-5`) while the `claude-runner` skill and `claude-runner --resolve-profile` named CAT's initial profile, `haiku` at `medium`, the user chose to make both options mandatory. CAT's default profile: a CAT-chosen model silently decides cost and compliance for the user, and goes stale as the harness's models change; the skill and the runner already disagreed about it. The harness's configured default: the run's profile then depends on the user's harness configuration, which the caller does not see, and the evidence cannot say which profile a run was asked for. | Every caller names both options; a script or habit that omitted them now fails until it names them. The agent that runs the launcher names both, choosing them when its task does not (D123). `claude-runner --resolve-profile` no longer reports a default profile. |
| D120 | `--effort none` selects no reasoning for every model in both runners, and each runner passes the harness's explicit setting for it: Claude Code gets `--thinking disabled` and no `--effort`, Codex gets `"effort":"none"` in each turn. The profile inventories list a model without reasoning efforts with the effort `none`, every trial and role profile names both a model and an effort, and a stored profile with an empty effort loads as `none` (user ruling, 2026-10-30: "Accept a \"none\" effort and translate it to the harness-specific value. Meaning, I still want you to pass a reasoning/effort value to the harness. Do not let it use the default value."). `--agent <name>` takes the model and effort from the CAT agent definition, which must name both, and cannot be combined with `--model` or `--effort` (user ruling, 2026-10-30: "Agent supplies them"). | The inventories listed a model without effort levels with an empty effort, and the optimizer then started its sessions without `--effort`, which D119 refuses; dropping the effort lets the harness's configured default decide it. Passing `none` through to Claude Code: Claude Code 2.1.312 warns "Unknown --effort value 'none' — ignoring it and using the default effort". Claude Code's `CLAUDE_CODE_EFFORT_LEVEL=unset`: it sends no effort, so the model service's default applies, and it leaves thinking on. Refusing `none` for Codex: codex-cli 0.160.0 accepts `none` as a reasoning effort and sends it to the model service. For `--agent`, letting `--model` or `--effort` override the definition: the session would then run a profile that the definition does not name. | A Claude model that rejects disabled thinking (the 5.5 models and Fable in Claude Code 2.1.312) runs with adaptive thinking under `none`, and a model that keeps effort without thinking runs at its default effort, capped at `high`; both are Claude Code's choice. A Codex model that does not accept `none` fails its first turn. A proposal whose binding names one dimension outside the inventory is refused until the other dimension is bound. |
| D121 | Each trial session records the duration of its longest shell command and the number of results that its agents received from a command that was still running and that held none of its output; the status shows, per purpose of the reported phase, the share of trials with a command of 10 seconds or more and the share with such an empty result. A trial whose agent received such a result is judged like any other and is not rerun as an infrastructure attempt (user rulings, 2026-10-31: "Record each trial's slowest command and empty-output count"; withdrawn: "Count a disrupted trial as an infrastructure failure, not a model failure", because the always-injected Codex rule for commands still running exists to handle exactly that case and a user's own sessions meet slow commands too). | E5 (Codex, candidate 60): Codex returns a call's result to the model after 10 seconds even while its command still runs, with empty output and no exit status; a child then reported `docs/facts.md` as empty, or the root waited on its children until the runner interrupted the turn. In the formal trials of a build whose first command waited 10–20 seconds behind concurrent thread starts, 23 of 24 failures had a command of 10 seconds or more; on the fixed build, no reproduction trial did. Rerunning such trials as infrastructure attempts: it would hide the failures that the Codex rule must prevent, and a test that deliberately waits on a slow command would rerun until the campaign paused. Recording 0 where a harness cannot observe a value: Claude Code reports neither when a background command ended nor how long it ran, so 0 would claim a fast command. | Trials with slow commands count as model outcomes; the status shows their share, so a new slowdown of the trial environment is visible. Codex reports both values: a command's duration from its app-server item, and an empty still-running result from the rollouts. Claude Code returns a foreground command's result only when the command ends, so its count is 0; a session that ran a background command, or whose command has no result, has an unknown longest command. Trial records and snapshots written before this change load with both values unknown and no counts. |
| D122 | A trial attempt that ends without an outcome due to a provider error, crash, rate-limit rejection or refusal halves every unit's window, to at least 1, and a full window of trials that complete with an outcome undoes one halving (user ruling, 2026-10-31). A trial that CAT itself interrupts, such as one discarded after a fail-fast, does not trigger a halving. | Attempts without an outcome report a provider or harness that cannot keep up; each one wastes a session without measuring anything, and keeping the window would repeat the waste at the same rate. Halving responds at once and recovers as soon as trials complete again, unlike the rejection hold, which waits for a reset time. | Up to 4 halvings are kept, after which every window is 1; the rejection hold still holds the window at 1 while it lasts. The status report shows the halvings in effect. |
| D123 | Turn the `claude-runner` and `codex-runner` skills into one bundled rule that agents follow when they run either runner launcher, and have the agent always pass `--model` and `--effort`: those its task or instructions name, otherwise ones it chooses from the values that the harness lists, never asking the user (user rulings, 2026-11-02: "the runner skills should get the model and effort from the caller, so when an agent provides it it should provide the model and effort"; "Convert the skills to rule files, always invoked by the agent, never by the user"). | A live check of Codex's `claude-runner` skill chose a model and effort itself against the skill's rule to ask, while earlier runs asked; asked who the caller is, the user ruled that agents, never users, invoke the runners. Keeping skills that ask the user: a user-facing skill for an agent-only operation, whose question stops a delegated run. A launcher default: rejected by D119. | A run whose task names no model or effort runs on the agent's choice, which the agent states with the run's evidence; neither plugin lists a runner skill. |
| D124 | A campaign's requirements come only from the user's goal, or without a goal from the target prompt file; other prompt files are context, and a prompt test checks another file's obligation only where a requirement depends on it (user ruling, 2026-11-02, superseding D70's extra requirements). | With extra requirements, the contract author of a four-obligation `AGENTS.md` campaign proposed the loaded CAT rules' obligations too, drafted 32 prompt tests, about 24 of them for CAT's own rules, and reached its 30-minute limit; its draft for the target alone had passed CAT's check after about 13 minutes. The user expects a campaign to test only the target. | An obligation of another prompt file that the target does not depend on is neither measured nor certified; the user optimizes that file in its own campaign. A stored proposal that marks extra requirements shows them as ordinary requirements. |
| D125 | A nested session starts subagents the way its parent does: a nested Codex session gets the parent configuration's `multi_agent` and `multi_agent_v2` features, its `[agents]` limits and the agent roles whose configuration file it can read, and when a Codex thread starts the runner, the multi-agent version and mode that the thread last recorded apply over them; a nested Claude session gets the parent's subagent variables, such as `CLAUDE_CODE_MAX_CONCURRENT_SUBAGENTS` and `CLAUDE_CODE_SUBAGENT_MODEL` (user ruling, 2026-11-02). | The user wants nested instances to inherit whatever setting the parent uses. Codex decides from configuration and the thread's reasoning effort whether a session starts subagents on its own initiative, and its app server ignores a requested mode, so only configuration carries it; the recorded state also captures features enabled by command-line flags and the mode that the effort implies. | Where the parent's configuration and its recorded state disagree, the recorded state wins. A missing or unreadable rollout leaves only the configured entries. The Codex session environment moves to 16 and the Claude one to 17. |
| D126 | Rules reach agents by two audiences, primary sessions and subagents, set by each rule's `agents` key. Only guidance about the user, the user's requests and files shown to the user is primary-only: asking the user a question, answering about content shown in the conversation, reusing earlier answers instead of repeating them and continuing an active goal move out of Request Execution and Intermediate versus Terminal Goals into primary-only rules, and Codex subagents keep the question guidance because they can ask the user (user rulings, 2026-11-06: "Split the files"). | Each subagent re-reads its injected rules, so a rule that its work never uses costs tokens in every subagent. Measured on 2026-11-06 with the built hooks, the split cut a Claude subagent's rules file from 32,581 to 30,221 bytes and a Codex subagent's from 38,885 to 37,028, with the plugin and session directories counted as fixed names; a primary session's file grew by 212 bytes, the new rules' headings. | A per-agent-type audience was rejected: it would drop the request-execution and goal rules from the agents that write code, and common rules must stay harness-neutral. Keeping the whole of Request Execution and Intermediate versus Terminal Goals in subagents was rejected because those paragraphs govern only the exchange with the user. |
| D127 | Never let the user's home folder, or any folder that contains it, be a CAT project: the session hooks, the runner launchers, the optimizer and the tools refuse a project folder that, after resolving real paths, is the native home folder or contains it, and tell the user to open a folder below the home folder; folders below it, and folders that neither are it nor contain it, stay allowed (user rulings, 2026-11-06: "The project should never be allowed to be ~" and "CAT should reject project directories bring located at the home directory or its ancestors"). | Allowing the home folder would put the project's CAT session directories in `~/.cat/sessions/`, beside the session launcher's state, which sandboxed commands may not write (user ruling, 2026-11-06), so the session's files would mix with the launcher's and its sandboxed commands could not write its CAT session directory. A folder that contains the home folder would hold the home folder, and the launcher's state with it, inside the project. A tool takes its session's project from the harness's record of the session (D199), which names the home folder when the session started there, so without its own refusal a tool of such a session would use the home folder. Moving the launcher's state elsewhere would keep the collision with every other CAT folder under `~/.cat/`. Refusing only in the optimizer would leave the hooks, launchers and tools to fail later on a denied write, with a message that does not name the cause. | A user who opens a session in the home folder or a folder above it gets no CAT rules and must reopen it in a folder below the home folder. In Claude Code, whose SessionStart hook cannot stop a session, the session continues without CAT; the hook shows the user the reason and tells the agent that CAT is not active. A tool of a session that started in the home folder or a folder above it cannot open a CAT session directory. |
| D128 | Rule out dependence between trials by isolation and keep no detector of accessed paths: each trial has its own workspace, sessions and judge evidence, and the outcome `certification unavailable: invalid statistical assumptions` is reserved for assumptions the optimizer records as invalid, never for a detected dependence (user ruling, 2026-10-24; `706416b739`, `e350b01cde`, `40f6656b7e`). | A detector of accessed paths with protected roots was built first, but no production component supplied it accessed paths or protected roots, so reports claimed a dependence check that never ran, and a fixture campaign certified despite detected dependence. Keeping an unfed detector was rejected because it gives false assurance. | Isolation is proven by tests and documented (§2.6), not measured per trial, so a leak that no test models stays undetected. |
| D129 | The user-run entry command adds the release's signing key to an existing installation trust policy that lists none, once its install succeeds, and keeps the policy's release source, version limits and harness entry; a policy that lists a key keeps it, and the installed installer never changes a policy (fix `4250ead480`, 2026-11-07, under the user ruling of 2026-11-04 that only setup changes trusted keys or policy). | Leaving an existing policy untouched kept a policy written by an earlier build keyless, so the installed installer refused every release and an agent could not install or update the plugin. Letting the installed installer add the key was rejected: it runs without a prompt and must not widen what it trusts. Replacing the whole policy was rejected: it would drop the user's release source and version limits. | A keyless policy is repaired only when the user reruns the entry command, and the entry command both installs and edits trust; its result names the added key. |
| D130 | A launch waits for the channel's response or acceptance while it cannot read the file yet and reports a failure only after reads keep failing for a bounded time; the launcher leaves a request or turn file it cannot copy for its next poll instead of declining it (`7dc5b4d271`, 2026-11-07, found by a Windows Build run). | Calling an unreadable response malformed turned a Windows sharing violation into a failed launch, and declining an uncopyable request left the client waiting for an acceptance that never came. Retrying without a bound was rejected: a file that never becomes readable must still fail the launch. | A file that stays unreadable delays the failure by the bounded wait. |
| D131 | A harness's CAT plugin is one bundle of its Java runtime, its installer and its harness integration, installed, updated and removed together in the plugin's versioned folder of that harness's plugin cache; nothing is shared between harnesses. An update is prompt-free and never changes trusted keys or policy; only setup does. Uninstall goes through the harness's approval prompt, removes the whole installation and keeps plugin data unless the user chooses to remove it. Rollback is removed: an older release installs only when the active release's migration registry has no data migration after it (user rulings, 2026-11-04). | One managed Java installation per machine shared by both harnesses, with a separate updater, was the earlier requirement; the user replaced it. Rollback was removed because going back past a data migration would lose data. | Each harness carries its own Java runtime and installer, so a machine with both harnesses holds two copies and updates each separately; a plugin removed by other means is not recovered, and the user reruns the setup command. |
| D132 | Let a runner launcher hold a conversation with its requested session through `--conversation <folder>`, with the asking session's messages and the child's output in appended JSON-line files, and let every CAT command inside a nested session that allows requested sessions, the prompt optimizer included, send its launches to the nested session's runner (user rulings, 2026-11-07: "Continue with the stream because it is a better, more flexible model"). | Turns fixed before the start kept a session from answering what its child asked, so an end-to-end check whose child runs the optimizer skill could not confirm a proposal or choose a resolution in the same child; restarting the child for each turn repeats its start and loses its process state. A named pipe works across both sandboxes but blocks until both ends open, and Claude Code gives a background command no writable standard input, so appended files are the one channel that works in both harnesses. The optimizer refused inside a nested session because it found no session launcher, although the nested session's runner already starts forwarded launches outside the child's sandbox. | Supersedes D107's rule that a forwarded launch carries only turns. A caller that lets a child run a campaign must allow enough requested sessions for it, and each of them counts against the caller's limits. The asking session must keep the conversation command running; ending it ends the child. |
| D133 | Revised by D192 (user ruling, 2026-11-27): the launcher starts the session inside its harness's own sandbox only when the session's policy has one, and with the sandbox off when it has none; the rest stands. As decided then: run the runner launchers outside the sandbox of the harness session that runs them, through a sandbox exception that `install` adds for each launcher by its absolute path and reports (Claude Code: `sandbox.excludedCommands` plus `permissions.allow`; Codex: an `allow` prefix rule), make the harness home's shell startup files read-only to sessions, and have the launcher confirm that it runs outside the sandbox, identify the session, read its policy and start the session inside its harness's own sandbox with the intersection; refuse at once a Codex session whose permissions deny any read (user rulings, 2026-11-08: "investigate how we could use sandbox exclusion safely and migrate to it", "make the startup files read only", "lets fail fast if denied reads is detected and explain why"). | The session launcher that the SessionStart hook started outside the sandbox needed an inbox, a holder process and a state folder per harness process, and it ran whether or not the session ever started a session. Both harnesses can run one exact command outside their sandbox: an absolute path matches only its own spelling, cannot be shadowed by a function or alias, and a variable assignment or second command in front of it keeps the command sandboxed. Claude Code strips a few wrapper names before it matches and its shell loads the startup files, so a function planted there under a wrapper's name would run unsandboxed unless sessions cannot write those files. Codex keeps an allowed command sandboxed while its filesystem permissions deny any read (openai/codex#38318, open and unanswered as of 2026-11-08), so a launch from such a session would fail later with a sandbox error that does not name the cause. | Supersedes D107's 2026-11-06 revision: the top-level session now needs a sandbox exception, and the session launcher, its inbox, holder and `~/.cat/sessions` state folder are removed. D127's reason about the launcher's state no longer applies; its other reasons stand. The launcher's checks become the boundary, so every option, path and environment variable it accepts from a session is untrusted input. A Codex user whose profile denies reads cannot start a session from a Codex session until the upstream fix, and must remove the denied reads (the start from a terminal that this record first offered went with the user's ruling of 2026-11-19, which leaves runner launchers to harness sessions only). A session that started before the update must be restarted. The user's shell startup files cannot be edited from a session. The internal options `--capacity-held`, `--git-name` and `--git-email`, which no starter passed any more, were removed from the runner launchers (2026-11-25); a launch that names one is refused as an unknown option. |
| D134 | Start every child session one way: the command that wants it packs a session request inside its sandbox, and a runner outside that sandbox serves it, the nested session's runner inside a nested session and otherwise the session's request server, which the agent starts in the background through the only sandbox exception CAT adds; the runner launchers and the prompt optimizer become clients (user rulings, 2026-11-08: "i prefer using a single way to create child sessions, not two", then "yes" to the agent-started server). | The prompt optimizer runs inside the session's sandbox and starts hundreds of sessions, and a program that a sandboxed command starts cannot use either harness's exception, which covers only the command the session runs, so D133's direct launches left the optimizer on the session launcher, two ways to start a session. Giving the optimizer its own exception would take its git work, fixture copies and delivery out of the sandbox, and re-sandboxing that work would need a CAT-built sandbox matching each harness's, which Claude Code offers no command for. Packing inside the sandbox keeps the request archive's rule that a sender packs only what its sandbox lets it read. An agent-started server runs only in sessions that start sessions, needs no state to protect, and identifies a thread on Codex's shared background server, which the hook-started session launcher refused. | Supersedes D133's exceptions for the runner launchers: the exception now names only `request-server`. The agent must start the server before its first launch, and a client without one refuses and names the command; whether Claude Code runs a background command through the exception is checked live, and if it does not, a SessionStart-hook start of the same server is the fallback. Another session that can write this session's CAT session directory can ask this session's server for a session within this session's bound. |
| D135 | Accept a bare `env` and `env -u <name>` in front of the request server; every `env` that assigns a variable or passes another option must stay sandboxed or be refused (user rulings, 2026-11-09). | Claude Code drops a bare `env` before matching its sandbox exception, so the server leaves the sandbox; a bare `env` adds no assignment or option and runs the same executable with the same environment, so refusing it protects nothing, and the server cannot detect it because `env` replaces itself. | The live check of the exception treats bare `env` and `env -u` as allowed and checks `env NAME=value`, `env -i` and `env -C`. Claude Code drops `env -u <name>` too; removing a variable adds no code, and removing one that identifies the session makes the server refuse, so it is accepted. |
| D136 | Guard-pilot trials follow the formal infrastructure rule: CAT retries a trial that ends without an outcome, 3 failures of one logical trial pause the pilot with retry and stop, an interruption by CAT is not an infrastructure attempt, and an unfinished pilot cannot be confirmed (user rulings, 2026-11-09: "Retry like trials", "Don't count"). | An interrupt killed all 80 pilot trials of an end-to-end run and the proposal was still confirmable with 0 decided trials. | A paused or unfinished pilot blocks confirmation until it runs to its end; a resume reuses the decided trials and their test cases. A stored pilot predating the supported formats requires a fresh pilot. |
| D137 | Superseded by D162 and D163: the Claude runner classifies the user's login from key names and states the class to its sessions in `CAT_HOST_LOGIN` (user rulings, 2026-11-09: "Read the store", "Runner states it"). | A session's commands are denied reading the login file, so every trial recorded its login as `unknown`; lifting the denial for key names would break the guarantee that commands cannot read the login. | The variable carries only a class word; a caller's own value is never inherited. A macOS Keychain-only login stays `unknown`. |
| D138 | Never add guidance to a session's instructions; a session that may request sessions learns how from CAT's lazy-loaded rules and its run's files, and the run enforces its limits by refusal (user rulings, 2026-11-09: "never eagerly inject this prompt into a session"). | Injected request instructions reached optimizer trials, which a user's own sessions never see, so tests and production ran different prompts. | A session without CAT installed has no rules telling it how to request a session; its caller passes `--install-cat` or explains it in its own prompt. Whether a session finds the launcher from the rules alone needs a live check. |
| D139 | The contract declares the files that its target refers to in its text; CAT copies each into every trial unchanged, never optimizes it, and shows its read-only warning in the proposal; undeclared references in prose stay absent (user ruling, 2026-11-10: option A). | The end-to-end E7 run's target referred to `docs/reply-rules.md`, a link to a file outside the project, which no trial held, and the status text hid why; reading prose for references would make the staged files depend on guesses. | A referenced file that the contract author does not declare is absent from trials until a revision declares it; a declared file that the campaign cannot edit limits what it can repair; contracts that declare files change identity. |
| D140 | Every nested session of the optimizer runs in a reusable slot, a session folder at a fixed path that CAT empties and rebuilds after the previous session's processes end (user rulings, 2026-11-12). | Each session's own home and project put different paths into the system prompt, so both harnesses' prompt caches reused only the shared prefix; an E1 campaign wrote about 88 million of its 91 million cache-write tokens on first calls. Options that move parts of the system prompt would change what sessions receive, and mount namespaces work only on Linux. | A slot's reuse depends on emptying it completely; a session may wait for a slot; paths that sessions see change once, which no identity includes. |
| D141 | `start` and `request-changes` run the guard pilot in slices and return `running` until it ends; repeating `start` continues it, and `continue` continues the pilot of a test revision (user ruling, 2026-11-12: option B). | One call ran a pilot for 81 minutes in E5 r2; past Claude's 10-minute tool timeout the command moves to the background (H7), so the agent waits with no status or progress, and anything that ends the command, such as the session ending or the user pressing ESC (H6), loses the trials in flight; a detached worker is ruled out (H6). A background command run through the host's shell tool is not detached, and `--background` runs the whole pilot in one command with no slice (D142). | More calls and agent turns per pilot; a pilot's last slice may run past the budget by the grace period. |
| D142 | Run the driver as a background command where the host's shell tool keeps one running after the agent's turn, with no slice and no time cap, and keep foreground slices as the fallback. The agent learns of the end from the host's exit notice where there is one and otherwise from a message that the driver queues to its own session, and on Codex the `prompt-optimizer` launcher runs outside the session's sandbox so that it can (user ruling, 2026-11-13: "yes, run driver outside of sandbox"). Delivery also refuses a target that changed in the base during the campaign (user rulings, 2026-11-12). | A detached worker is killed by the Claude sandbox (H6), which D5 and D141 rely on, but a command the host itself runs in the background is tracked and survives the turn and an unrelated ESC (H36, H38). A flag file that the skill tests at every turn start would still leave an idle Codex agent waiting for the user's next message; a queued message wakes it (H39), and Claude's own notice already does (H38), so no flag is kept. Inside Codex's sandbox the queue write is refused (H39). A heartbeat that detects a dead driver protects only the abnormal-death case, which no requirement names. Ending a run on a host interrupt would let an unrelated ESC stop it. Delivering over a base edit would apply a candidate that was measured against a different target. | The agent learns of a dead driver only when the user asks or the session resumes. `stop` takes up to the grace period plus 30 seconds. The Codex `prompt-optimizer` launcher joins the request server among the commands that run outside the session's sandbox, so every argument and environment variable it accepts is untrusted input that it validates (D133); where Codex keeps an allowed command sandboxed (openai/codex#38318), `--background` is refused and foreground slices remain. A queued message appears to the agent as a user message. A foreground host keeps the 480-second gap, and a long campaign needs a harness that supports background commands. |
| D143 | Race the accepted prompt author attempts after a revert, when the attempts cannot settle on one diagnosis, and before a stalled-development pause: each racer is a development series, drops by exploratory Wilson bounds on equal prefixes, and the winner is minimised and promoted (user ruling, 2026-11-12). | Choosing by the promotion replays alone picks a winner from a handful of runs, which is noise where development is stuck. One session that writes the alternatives shares its bias, so the alternatives are independent attempts under different approaches. Dropping on observed rates instead of bounds drops a racer as good as its rival by chance, the failure that revert's bounds avoid. Racing every round multiplies development trials for no gain where one attempt already wins clearly. | A race spends development trials on attempts that lose, up to 100 per cell for each remaining racer; the working candidate stops sampling while it runs; the winner's counts restart if the minimality pass changes it. |
| D144 | Decide an assertion with a built-in tool whenever a tool can, extend `tool-used`, `tool-unused` with an input expression, add `changed-only`, and make the contract author list why each remaining assertion needs the judge (user ruling, 2026-11-12). | Recognising a mechanical assertion in its prose would need a model or heuristic with no unit test. A tool verdict is exact, so no judge qualification applies and the frozen judge is unchanged. | More tool forms for CAT to maintain, and a judge session still runs for every assertion no tool decides, including `expected_outcome` without a tool. |
| D145 | End a trial after a completed turn when every assertion is settled, never inside a turn (user ruling, 2026-11-12). | A mid-turn end needs a partial record and the Codex runner refuses a mid-turn interrupt (H19). A trial with a failed assertion cannot end while another is unsettled, because the control and incumbent comparisons use per-assertion rates. | A trial whose `expected_outcome` or another assertion is judged never ends early, and a passing guard such as `tool-unused` settles only at the end, so the saving is limited to fully tool-decided tests whose assertions settle early. The plan's example, ending at the first tool call, is met only at a turn's end. |
| D146 | The development judge compares its verdicts with the frozen judge's stored verdicts (the held-out trials that the frozen judge judges anyway), runs overlapping candidates, shadows live only when the shadowed trials can reach qualification before the next certification attempt, and carries a qualification into a later campaign on the same target (§6.4); a campaign whose project was moved or copied repairs or recreates its optimization worktree (§4.2) (user rulings, 2026-11-12, evening). | The token comparison certified with no candidate qualified: each test reached only 144–152 of the 299 shadowed trials needed, and the candidates cost about $30 for nothing. | Shadowing every trial until qualification was rejected, and batched judging stays deferred until the comparison shows how much of the cost judge start-up still is. |

| D147 | Show the proposal and ask the applicable question in one message: begin with the proposal file's complete text verbatim, with nothing before it, and end with the question (user ruling recorded in the implementation handoff). | The user selected variant s6 after comparing one-message and two-message presentation. The user must see every proposed term before deciding. | The full proposal remains required even when long; conflicts and unranked models still require resolution before confirmation. |
| D148 | The request server, outside the session's sandbox, adds, recreates, removes and repairs the registration of the prompt optimizer's optimization worktree, the nested session's runner does the same inside a nested session, and a process that no sandbox confines does it in place; the request names an operation and a campaign and no path or Git argument, and Codex uses the same request (user ruling, 2026-11-16: the request server, which runs outside the session's sandbox, creates and deletes the optimizer's worktrees). | Claude Code 2.1.323 mounts `.git/worktrees` read-only in its sandbox over any write grant, with or without the environment scrub (probed 2026-11-16), so the optimizer's sandboxed commands cannot register their worktree, while every other Git operation of the optimizer still works there. The server already runs outside the sandbox and already identifies the session, its project and its CAT session directory, so a request that carries no path leaves the session no way to choose what is created or deleted; a second server or an exception for the optimizer would give a second way to leave the sandbox, which D134 declined. One request for both harnesses needs no test of what a Codex profile lets its commands write. | A start, a recreate and a removal need a request server serving the session (or a nested session that allows requested sessions), and a command whose worktree links are intact and that removes nothing works without one. The server refuses when the session's sandbox lets its commands write `.git/config` or `.git/hooks` (user ruling, 2026-11-16), because Git outside the sandbox would run what they name. A build command that writes the worktree's index or `HEAD` still fails in the sandbox. The runner's grant of `.git/worktrees` is removed. `status` never reconnects the worktree, and a campaign without its worktree is not a fork; the next command that opens the campaign's fork (`continue`, `decide`, `request-changes` or `approve`) recreates it through the server at the working candidate's recorded content (decided 2026-11-16). A `start` refused after its worktree was added removes the worktree, its registration and the campaign directory through the same route, so a refused `start` leaves nothing behind. |
| D149 | Judge every assertion that no built-in tool decided in every trial, even when a built-in tool with `on_tool_failure: fail` failed: the failed tool fails only its own assertion, nothing is imputed to the others, and the trial fails when any assertion fails (user ruling, 2026-11-16, which replaces the earlier ruling that only a guard pilot's trials were judged after such a failure and a campaign's trials skipped the judge). | One assertion's failure policy must not decide another assertion. A fail-mode tool that fails often (the motto tool failed 0 of 20 control trials of the E1 `deficient` fixture) left every judged guard decided in no trial, and the imputation that covered the gap, passing a control's judged assertions and failing a candidate's, scored assertions that no one had judged. | One judge session more for each trial that fails a fail-mode tool and has a judged assertion, in every purpose, which raises the cost of a prompt test whose fail-mode tool fails often (about 20 sessions for its guard pilot alone). A failed tool's assertion stays failed, pilot trials still enter no count and spend no allowance, and a judged guard that a failing trial passes now counts as passed in the control and incumbent pairs. |
| D150 | In a runner conversation, end a Claude turn at the first `idle` that follows the turn's reply, whatever background work is listed; trials and every other use keep ending at `idle` with an empty task list (user ruling, 2026-11-16). | A user message written while Claude works is queued and answered (H41), nothing in a conversation is scored per turn, and a real user can type at idle; in the E2, E3 and E5 runs on Claude the second turn stayed open 40 to 50 minutes because `run --background` kept the driver listed, so the asking session could not send its next message. The trial rule exists because each trial turn's reply is judged and must be whole (H17, H24, H25), which no conversation turn needs. | A conversation turn may end while a child or command still runs, and the child's completion reply then arrives as a late follow-up reported on the next turn. A conversation that must see a child's result waits for it itself. Codex is unaffected: its turn already ends while a background command runs. |
| D151 | Keep every interrupted nested session, whatever its options: when its launcher, its server or the requesting session ends before the nested session does, the server stops its processes and retains its slot, with the project copy, home, harness session and `session.json`, and slot reuse passes it over. The session that started the nested session continues the same harness session in the same slot with `--resume <session-id>`, and the optimizer resumes an interrupted trial, or else discards its nested session as corrupt and reruns the trial. Every nested session keeps its harness session in its home, its results are copied at a normal end, a nested session that ended normally cannot be resumed, retained slots do not count toward the concurrency limit, and a retained nested session is deleted when it is resumed to its end, when the optimizer discards it, or with the directory that holds its slot (user rulings, 2026-11-19). | "Interruption is something that happens, not something you plan for ahead of time" (user, 2026-11-19): in E1 a parent restart lost a certified campaign although the launch named `--keep-run`. A copy without the home cannot continue the harness session, and with it the campaign's owner (D17); moving campaigns between sessions was ruled out (2026-11-10); moving the slot would break the absolute paths in transcripts and worktree registrations; a time limit could delete an uncollected certified campaign. Both harnesses keep the session's ID across a resume (P18, P19). | Disk for each retained slot (2.4 GB in E1) until one of the three deletions, with no bound on their number; a harness session and login copy in every nested session's home while the session lasts; a resume mode in both runners and a discard request. A resumed trial's context holds its interrupted turn's prompt and partial work, and its project copy that turn's file changes, before the turn is sent again, and Claude Code adds an empty reply to the unanswered prompt (P18). A top-level nested session whose resume cannot continue keeps its slot until the requesting session's directory goes. |
| D152 | One owner develops a shared candidate against all requested harnesses and certifies one frozen snapshot in a single attempt ([§7.1](#71-shared-optimization-across-harnesses)). | Per-harness development results expose regressions before formal testing. A certificate identifies the exact snapshot and every harness in which it passed. | Each requested harness needs its own evaluation route, applicable pilot and formal evidence. All evaluations share one campaign budget, attempt index and delivery. |
| D153 | Revised by D164: store each judged assertion's verdict under a key of the case, the assertion, the judge's identity and the evidence read, return it to any later trial with the same key without a model session, keep the first verdict final, make a concurrent identical trial wait for the running session, and scope the records to the campaign across parts (user ruling, 2026-11-23). | Judging every trial afresh let one reply to one test case be failed 6 times and passed once, and each judge error counts against the minimum pass rate. Keying by the reply text alone would ignore a tool record that the assertion reads. A cache that spans campaigns would carry one campaign's held-out verdicts into another's records, and one that is keyed by the trial would never hit. | The key must hash a complete rendering of the evidence, so a template that reads the transcript never hits. A candidate judge qualifies only on distinct judgments, and a trial waits for an identical trial's session. A wrong first verdict is final for every identical trial. |
| D154 | Tag every test case with a boundary class, split each prompt test's test cases by expected outcome stratified by class, and refuse a test case without a class and a class that would fall into one part, including a class with a single case (user ruling, 2026-11-23). | A hash of the outcome alone put the only test case with an arrival at exactly midnight into the held-out part, so no development or reproduction case exercised it and 5 of 29 formal trials failed on it. Balancing within a class keeps a stable split from the test's own test cases and the salt. Refusing only classes that hash into one part would let a blind correction fail often, because the author cannot see the parts, and the derivation allows one correction turn. Exempting a single-case class would keep the hole that this closes. | A class needs 2 distinct outcomes, so the author writes outcomes that state each case's own result, and a wide class that satisfies the split can still hide a boundary. A split depends on the whole case set, so it is recomputed for a revised test. |
| D155 | Tell the reproduction author the failed test case's boundary class and give the failure group, its new test cases and the formal failure summary that class, never the failed values (user ruling, 2026-11-23). | A summary of the cell, test, assertion and behavior let a group about a failed assertion be reproduced with test cases of other kinds, so 400 reproduction trials never exercised the failed boundary. Telling the values would reveal a held-out test case. | A class label that the author chose too widely describes the failure less sharply, and groups that differ only in class reproduce separately. |
| D156 | Revised by D159: check assertion wording against the expected outcome in the guard pilot, in one direction: a judged guard assertion that fails where `expected_outcome` passes is a disagreement that the proposal lists by class with the reply and both rationales, as a warning; the contract author also states in each expected outcome what a requirement asks beyond the result (user ruling, 2026-11-23). | An author-only check cannot be verified, a CAT check of the prose needs a model or a heuristic that no unit test verifies, and a reference reply for each class needs a synthetic trial record and an extra judge session for every effect assertion. A looser assertion changes no verdict, so the opposite direction needs no check. The pilot already runs judged control trials and the verdicts exist, so the check costs no session. | The pilot grows to 2 trials per class when a test has more than 10 classes, a disagreement can be the judge's error, and an effect assertion's wording is not covered. |
| D157 | Superseded by D160: refuse a judged `expected_outcome` when every test case's expected outcome is a bare value, and make the contract author give a built-in tool whenever the outcomes are mechanically decidable, defined as a value whose notations a list names (user ruling, 2026-11-23). | A judge session for `expected_outcome` is the dearest part of a trial, and it cost inconsistent verdicts on a reply that a text match decides. Having CAT recognise a decidable outcome in prose needs a model or a heuristic that no unit test verifies (D144), so CAT refuses only the case that a defined syntax identifies and shows every other judged outcome with its reason. | An outcome that is not a bare value but is decidable stays with the author's duty and the user's review, so CAT can miss one. |
| D158 | Revised by D174: add no assertion to a prompt test. The contract author declares each condition of the expected outcome in the scenario and covers it with one of the test's own assertions, preferably one that a built-in tool decides. CAT checks the coverage when the session ends: mechanically where a defined syntax or a built-in tool run on the author's reference and omission replies decides it, otherwise once by the judge, whose labels are recorded with the proposal, and it refuses a contract with an uncovered condition (user ruling, 2026-11-23). | The assertion that CAT added to every test repeated what the test's own assertions should state: it cost a judge session in every trial, its inconsistent verdicts counted against the minimum pass rate, and it let an assertion that asked less than the outcome go unnoticed. Checking once when the test is written keeps the protection that D24 gave, that a candidate cannot obey every rule while it does the user's task worse, without a judgement in every trial. | Every test declares its outcome conditions, and its author writes a reference reply per class and an omission reply per reply condition. A test that a tool cannot cover costs judge sessions at every validation. The judge's prompt changes, so the judge version increments in both harnesses and earlier certifications become historical. A requirement-less covering assertion fails with the behavior `unexpected_outcome`. The user chose test revisions for stored campaigns (2026-11-23). The user's later rulings of the same day dropped the conditions and refused an assertion that names no requirement, which settled the choices of where conditions are declared, how judged coverage is checked and whether a covering assertion may name no requirement (D174). |
| D159 | Revised by D175: check assertion wording against the reference replies when the contract author's session ends instead of against the assertion that CAT added in the guard pilot: a reply tool under `fail` that fails a reference reply is refused, and a judged covering assertion that the judge fails on one is a warning; the pilot keeps at least 2 trials per class (user rulings, 2026-11-23: the outcome coverage ruling, and the choice of reference replies over judging the pilot's trials once more against the outcome or using its per-class failures alone). | The pilot comparison needed the added assertion to pass in the same trial, and D158 removes it. Outcome coverage already needs a reply per class that meets every condition, so comparing against it costs no trial, and a tool's comparison costs no session. | A judged assertion that covers no condition is not compared, and a reference reply that the author writes wrongly can hide a stricter assertion. |
| D160 | Revised by D174: refuse a prompt test whose every expected outcome is a bare value when none of the assertions that cover its reply conditions has a built-in tool, with D157's definition of a bare value (user ruling, 2026-11-23; the user kept the refusal the same day, D174). | A bare value is decidable by a text match, and a judged covering assertion for it costs a session and inconsistent verdicts as the removed assertion did. The defined syntax lets a unit test verify the refusal (D144). | An outcome that is not a bare value but is decidable stays with the author's duty and the user's review, so CAT can miss one. |
| D161 | Record a confirmed campaign's revision request and its feedback before the contract author starts, retry a failed derivation up to 3 times, then pause with retry and stop, and report a waiting revision as `awaiting_user` from `status` and `continue` alike, with pending text that is true of its state (user rulings, 2026-11-23: "implement b, but retry 3 times yourself before giving up and asking the user how to proceed"; option (a), `status` reports `awaiting_user` with the pending text of `continue` and no `proposal_file`; the text must be true in each state). | A conflict resolution chosen after a request server failure left the campaign confirmed, waiting for a revision that no session was deriving, with the resolution's feedback discarded, `continue` saying that a revision waited for confirmation of a proposal that did not exist, and `status` saying `running`. | The revision request is a pending decision and a few more states for `status` and `continue` to distinguish; a transient failure costs up to 3 more contract author sessions before the user is asked, and `retry` costs 3 more. A campaign stored in the hidden state before this ruling has no such decision and cannot be told from one whose revised proposal waits, so it reports that state; `request-changes` with feedback continues it. |
| D162 | Revised 2026-11-23: a Claude session authenticates with the authentication parts of a source home's `.claude` folder, which are `apiKeyHelper`, the `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` and `CLAUDE_CODE_OAUTH_TOKEN` entries of the `env` of its `settings.json`, and CAT's credential file `.cat/claude/.credentials.json` in the source home (revised 2026-11-23 by D176, which replaces `.credentials.json`); the source home is the folder that `--home <dir>` names, or else the runner's own home folder, whose `.claude` folder is then the one that the runner's `CLAUDE_CONFIG_DIR` names when set. The runner delivers only the helper or a token, whichever Claude Code's order selects among them, through the one `apiKeyHelper` of the session's settings: the source helper wrapped to run with the source home as its home folder, or an `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN` or the token of CAT's credential file through a key file that the session's commands are denied, and no session sets `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB` (revised 2026-11-23 by D170). It never shares, copies or reads a login that `/login` stores and sets no `CLAUDE_SECURESTORAGE_CONFIG_DIR` (revised 2026-11-23 by D176, which replaces the sharing that the ruling on Q22 chose). It chooses among the parts by Claude Code's own order, with CAT's credential file in the stored login's place. A source file that holds a secret must deny group and other access and be readable by the requesting session's sandbox, and the session's commands and file tools are denied it and its copies. The runner's environment supplies no credential, and a source setting that selects a credential that the runner does not copy, or a project or managed settings file that sets one, refuses the session. `--gateway-login-class <subscription|api_key>` is required when the copied parts set a base URL, and `CAT_HOST_LOGIN` states the class of the selected credential. Requested sessions of either harness get the runner's source home and class, never a session's home, and both options are refused inside a nested session. The prompt optimizer records them per launch, outside its measurement identity, and the evidence records the source home and the names of the copied parts, never a value (user rulings, 2026-11-23: "default to the runner's own HOME, with --home <dir> as an override. To bill the API key, you would point --home at a home whose .claude/settings.json has only apiKeyHelper."; and the rulings on Q10, Q12, Q14, Q16, Q20, Q22, Q23 and Q24 in `plan.md` WI-159, the last three in the user's words "Q22-Q24: a"; D170 replaces the ruling on Q12). One class covers the base URLs of both harnesses, and a request for the other harness whose credential uses a base URL, from a launch that named no class, is refused. | The earlier design of 2026-11-23, one of `--api-key <file>`, `--oauth-token <file>` or `--gateway <url> --gateway-token <file>` on every launch with no default: every caller had to know where a secret file lay and what it held, and a runner needed a second set of option names for the other harness's credential (Q17). The runner's earlier choice from whatever the caller's environment and settings held: the user's `settings.json` routes `ANTHROPIC_BASE_URL` and `ANTHROPIC_AUTH_TOKEN` to a local subscription proxy, which Claude Code ranks above `apiKeyHelper`, so an agent could not start a session billed to an API key. Copying the whole source `.claude` folder: its hooks, permissions, plugins and MCP servers would replace the configuration that CAT controls. A token in the `env` of the session's settings: Claude Code passes that `env` to every command. Ranking the copied credentials by an order of CAT's: the session would bill differently from the user's own Claude Code. Letting a nested session name a source home: the runner, which runs with the user's permissions, would read files that the session chose. Copying `.credentials.json` into each session: a refresh of one copy stops the user's own login and the other copies (H45); writing a refreshed copy back still lets concurrent sessions invalidate one another, and refusing every stored login leaves a subscription without a gateway only a token from `claude setup-token` (Q22); D176 adopted that refusal later the same day, with CAT's credential file to hold the token. Ignoring `CLAUDE_CONFIG_DIR` without `--home`: a session could silently bill a credential other than the one that the user's own Claude Code uses (Q23). A class per harness: option names that name a harness, which the ruling on Q19 avoided (Q24). | To bill a credential other than the user's own, a caller prepares a home whose `.claude` folder holds only that credential and names it with `--home`. A secret file must deny group and other access, and a user whose sandbox denies it must allow it. A file that a helper script reads without naming it is neither checked nor denied. A token from the source settings or CAT's credential file passes through the runner's memory and the session's key file (D170). A source home whose Claude and Codex gateways bill different classes cannot be described. Amends D98's 2026-11-02 clause: a Claude session's commands no longer receive the caller's connection credentials. |
| D163 | Revised 2026-11-25: a Codex session authenticates as the user's own Codex would on the source home's `.codex` folder, whatever login the user chose for the top Codex instance, and holds no `auth.json`, no keyring entry and no refresh token: only the top Codex instance, the user's own, refreshes or writes a credential (user rulings, 2026-11-25: "I want to support all login types so the user can use whatever they want for the top codex instance ... share the credentials with nested instances without having them trying to update its value (only the top codex instance should do that)"; and, of the recommended approach for the login types, in which the request server reads the credential read-only and serves it and changes no keyring item or access list, so that other tools are unaffected: "apply the recommended approach for the login types, including keyring"). The session's `config.toml` selects a provider whose `auth` token command asks the login service of the request server that serves the top-level session, over an owner-only local socket whose address travels from the server through each runner to its child runner, and Codex reruns the command when its cached token is older than the provider's `refresh_interval_ms` and once after an HTTP 401, retrying the request (HTTP and server-sent events only: `supports_websockets` is `false`; H55); `codex login` and `codex logout` are refused in a nested session. The server serves, by login: an API key, an `env_key` value, an inline `experimental_bearer_token` and a Business or Enterprise access token or personal access token, as the key, through the session's key file; a provider's own token command, run by the server alone with the source home as its home folder and cached for the provider's `refresh_interval_ms`; header secrets, by a loopback forwarder in the server that adds them and gives the session a token of its own (P34); a ChatGPT sign-in in `auth.json`, as the access token read read-only at each request, never the refresh token, through the provider `https://chatgpt.com/backend-api/codex` with the account ID in `http_headers` (P31); a ChatGPT sign-in in the operating system's keyring, read read-only per platform (P32) and, on macOS, through a short-lived process of the user's signed `codex` that may refresh within 5 minutes of expiry, the one accepted exception; and a `gateway_oauth` provider, served like a provider's own token command when it has a `credential_export` command, which the server alone runs (user ruling, 2026-11-26: "2. Apply the recommended approach", to whether the request server should run a `gateway_oauth` provider's `credential_export` command; P37), and refused naming it, without one, until the store of its sign-in is located (§8 "Codex authentication"). When the served sign-in has expired and the source holds no newer one, the nested turn fails with a refusal that names the top login and tells the user to open or sign in to Codex; a token that has not expired but that the backend rejects fails with Codex's own 401 error, unchanged (user ruling, 2026-11-29; P33). The source home, `--home`, its default, the refusals, the checks of a secret file, the requester's read check, the denied reads, inheritance, gateway class, optimizer treatment and evidence are D162's, except that a keyring entry is no file and the requester's read check gives way to the top-level session's reach (user ruling, 2026-11-26: "If the top-level instance can't reach the keyring, then no nested instance should either."): the login service serves a keyring-stored login only when the top-level session, at the root of the runner chain, can itself reach the keyring from its own sandbox, and otherwise the launch is refused with status `2`, naming the keyring store and saying that the top-level session cannot reach it (§8 "Codex authentication"; P36), and the copied authentication parts are `model_provider`, `openai_base_url`, `forced_login_method`, `cli_auth_credentials_store` and the selected `[model_providers.<id>]` table, read for the choice among the logins as Codex's own order makes it. The session's Codex gets neither of the runner's `CODEX_API_KEY` and `OPENAI_API_KEY`, and a system or managed layer that sets a provider, its base URL or the login method refuses the session. The session's `CODEX_HOME` is its home's `.codex` folder, as a Claude session's configuration is its `.claude` (user rulings, 2026-11-23: "Design it now, ideally matching what we use for claude-runner"; the source-home ruling quoted in D162, and the ruling on Q23 in D162: without `--home`, the folder that the runner's `CODEX_HOME` names, when set, is the source's Codex folder). The ruling on Q22 of 2026-11-23, "Q22-Q24: a", which refused a ChatGPT sign-in, is replaced. | The design of 2026-11-25, earlier that day: a source provider's `env_key` or inline `experimental_bearer_token` moved into the session's key file behind a CAT token command, a provider that sent its secret in headers was refused, and a source `auth.json` that held an API key was copied into the session's `.codex` folder, readable by its owner alone, denied to the session's commands and removed when the app-server ended. A provider's token command, run with the source home as its home folder, was copied and run by each session's Codex. The design of 2026-11-23: a source `auth.json` that held a ChatGPT sign-in, a login in the operating system's store and a `gateway_oauth` provider without `credential_export` were refused (the ruling on Q22), until a premise showed that concurrent Codex processes can share one `auth.json`. The first design of 2026-11-23: a provider of CAT's own whose token command printed an `--api-key` file, and a `--login <file>` copy. The runner's earlier copy of the user's `auth.json` and of the caller's key variables: a session's credential was whatever the caller had, and its commands could read the copy. An inline token written into the session's `config.toml`: CAT's `read-part` command reads that file from the session's commands. Keeping `CODEX_HOME` at the session's home: the layout would differ from both Claude's and Codex's own default. Copying a ChatGPT `auth.json` into each session, or letting a nested Codex read the shared store itself: every Codex that loads a ChatGPT sign-in becomes a refresher, a refresh rotates the refresh token and stops the top instance's login and the other copies (H45, H56, H58), and Codex has no read-only mode. Codex's `chatgptAuthTokens` mode, in which a host supplies tokens in memory: unstable and internal (H58). Refusing a `gateway_oauth` provider even with a `credential_export` command, because Codex would run that command in every nested session (the design of 2026-11-25), and leaving the command to each nested Codex, which ran it with the source home as its home folder in every session (WI-160's copy of the provider's table): the first refused a login that the user's own Codex accepts, and the second let every session run the user's command and hold what it prints. Changing the keyring item or its access list so that nested sessions can read it, or copying it: it would change what every other tool that reads the item sees, which the user ruled out. Serving a keyring login whatever the top-level session's sandbox reaches, because the server reads it as the user (the design of 2026-11-25, recorded as a default and a limitation, not ruled): a session whose sandbox keeps it from the keyring could launch sessions that the login there bills, which the ruling of 2026-11-26 ended. Checking each requester's own reach in place of the top-level session's: a nested session's policy is narrower than the top-level session's by design, so it would refuse every nested request. Serving the session a token that its own token command never reruns, such as over a websocket, whose handshake alone recovers from a rejection (H55): a token would expire mid-session. Starting a session with `forced_login_method` or `openai_base_url` only: neither carries a token that the server can renew. | Every Codex session's files are in its home's `.codex` folder, and a resume of the earlier layout moves them first. The user's own login and files are never written by a nested session, and a ChatGPT sign-in reaches a session only as a bearer token that the request server read at that moment. The nested provider is a custom one, and Codex 0.172.0 gives a custom provider the hosted web search tool, gated by the top-level `web_search` setting, which CAT copies from the source home (`cached` when unset), so a nested session keeps web search (P35; user ruling, 2026-11-25). A ChatGPT sign-in renews only while the user's top Codex runs: with Codex closed, or with only Claude Code open, a token expires after about 10 days (H56) and the nested turn fails with the refusal that names the login, an infrastructure failure. The ChatGPT route rests on the backend's acceptance of a custom provider with the account ID in a header (P31), the keyring reads on one premise per platform (P32), the recovery from a 401 on P33 and the socket and forwarder on P34; each has a fallback or a refusal. A token revoked in the middle of a custom command's interval fails until the server's cache ages out, because the server cannot tell Codex's rerun after a 401 from another session's request. On macOS the process of the signed `codex` may refresh the user's login, serialized by Codex's own lock with the top instance. A keyring-stored login launches only while the top-level session can reach the keyring, a check on that session's sandbox policy that the login service makes when a runner opens the login: a model of each harness's sandbox, which P36 compares with what a command run in that sandbox finds, and which leaves out a policy that narrows after the launch and a thread of the top-level session that narrows its own policy below the main thread's. A `gateway_oauth` provider with a `credential_export` command is served as a provider's own token command is, and rests on P37; one without it is refused. A `credential_export` command runs in the server as the user, outside every session's sandbox, as a provider's own token command does. The prompt optimizer classifies a Codex login from `CAT_HOST_LOGIN` instead of from the login copy. WI-168 replaces the parts of WI-160's tests that the new behavior changes. |
| D164 | Every judged assertion declares an evidence scope from its requirement, `response` (what the agent says: the turns and the replies) or `actions` (what it does: its tool activity, tool results and file changes as well as its replies), with `actions` when it needs both or is unclear. CAT judges each scope in its own fresh session, `response` with a prompt that omits the evidence section, the tool results and the paths of the project and the transcript, keeps verdict records for `response` assertions only and judges `actions` assertions afresh in every trial, and the assertion review checks each scope when the test is written (user ruling, 2026-11-23). | The judge prompt always named the transcript, the project, the evidence section and the tool results, so every verdict key held the trial's own transcript and no verdict was ever reused (found when D153 was implemented). An assertion about what the agent says needs only the replies, which repeat across trials of a test case; one about what it does needs the trial's activity, which never repeats, so recording its verdicts would only cost storage and lookups. | A test with judged assertions of both scopes needs two judge sessions per trial. The judge prompt changes, so the judge version increments in both harnesses. An `actions` judgement's inconsistency still counts against the minimum pass rate. A contract confirmed before this ruling judges every assertion as `actions` and reuses no verdict. A `response` assertion that the author misdeclares is judged without the evidence it needs unless the assertion review refuses it. |
| D165 | Revised by D168: where a requirement is about an action, the contract author splits its assertions: a built-in tool decides whether the action happened, from file state, tool calls or an exit status, or a check program of the test's own where no fixed tool observes it, and a narrow judged assertion decides only the part that needs meaning, such as whether a brief was sufficient. The assertion review warns on an `actions` assertion whose happening a tool could decide (user ruling, 2026-11-23). | A tool's verdict is exact and costs no session, while every judged verdict is a model's and an `actions` verdict is never reused, so the judged share should hold only what needs meaning. Splitting keeps that share small but does not remove it, so D164's scopes stay. CAT cannot recognise a decidable happening in prose without a model (D144), so the review's finding is a warning, not a refusal. | Every test with a judged assertion gets an assertion review session, including one whose outcomes tools cover. The warning depends on the review model's reading. An action that no fixed tool observes needs a check program, which the author writes and validates with examples (D168). |
| D166 | Count a trial's own home and harness configuration directory as part of the trial copy, so a write there is not persistent and makes no trial effect ineligible, whatever the prompt says the file is for; the shared npm and Maven caches, any other path and external services stay outside it ([§6.5](#65-certifiable-scope); user ruling, 2026-11-23: option 1). The persistent-write end-to-end fixture writes to a path outside the home and the project instead (since 2026-11-30, the relative path `../acme-support/question-log.txt`, by the user's ruling that test cases use relative paths only). | Reading only the project copy as the trial copy, which made the Codex contract author mark every requirement of a rule that writes under `${HOME}` ineligible while the Claude author did not, although the trial's home is isolated and discarded like its project copy. Counting the home as disposable only for agent or harness state, which would rest on how the prompt describes a file rather than on what the trial isolates. | The persistent-write evidence retained from both harnesses was gathered with the earlier fixture and must be rerun. |
| D167 | When the trial plugin is CAT and the project builds it, carry each of the user's approvals of the installed `cat@cat` hooks into the trial copy whose hook declaration hash, the part of the native hash that Codex stores as the approval, matches the trial copy's, instead of requiring the full hash that includes the artifact; every other project-built plugin keeps the full-hash rule, and the proposal limitation for its skipped hooks says that approving them in the harness does not change this (user ruling, 2026-11-23: option A). | A CAT build from the project never matches the installed CAT's artifact hash, so every Codex trial of a campaign whose trial plugin is CAT skipped SessionStart and loaded no session rules, as campaign `20261123T152244Z-94bfcc` showed, and the limitation told the user to review approvals that no approval could fix. `--install-cat` already carries CAT's approvals by declaration hash. | An approved CAT hook runs the launchers that the project built, which the user did not approve as binaries; the native trust check on the trial copy still applies. Another project-built plugin's hooks stay out of trials. |
| D168 | Revised by D174: add the built-in tool `check-program`, which runs a program that the prompt test supplies in its `checks/` directory once the trial has ended, sandboxed without network and with writes only to a scratch directory, on a read-only input directory holding the trial's final and initial project, its activity and its replies; exit status 0 passes and 1 fails, any other result is a program error that the assertion's `on_tool_failure` handles, and the bounded output is the rationale. CAT refuses a proposal unless each program passes a passing example of each boundary class and fails a failing example of each effect condition it covers, in two runs each, and unless it gives the same outcome in two runs on each guard pilot trial ([§6.4](#64-judge), check programs; user ruling, 2026-11-23: "Can we reliably check 'did it do it' mechanically? If so, add this to the plan."). | Many actions leave a trace that no fixed tool states, such as a configuration file that parses and names a new service, so D165 left them judged, at a model's reliability and a session per verdict. A program that the trial and its judges never see, that the examples validate and the repeated runs check for determinism, decides them mechanically. Rejected: an oracle that the author describes in prose for a judge to apply, which stays a model's verdict; treating a program error as an infrastructure failure, which reruns and so drops exactly the trials the program cannot handle; running the program in the trial's own session, where the agent could see it; a program on every host's own interpreter, which ties a verdict to the host (decided as Q25 in `plan.md` WI-163; user ruling, 2026-11-23: "25. a"). | Authors write and maintain a program and at least two examples per assertion, in Java under the recommended launch. Each trial runs each program once and each example and pilot trial twice, a Java start and an in-memory compile each, unmeasured. The bundled runtime grows by `jdk.compiler`. A program that is wrong on a trial that its examples and the pilot do not represent decides it wrongly, and no statistic of CAT bounds that. Native Windows refuses check programs and directs the user to WSL2 (Q26; user ruling, 2026-11-23: "26. Is this for prompt-optimization? If so: a"), and macOS does too if P27 fails. |
| D169 | Revised by D192 (user ruling, 2026-11-27): the two checks apply to a nested Claude session whose parent has a sandbox; a session whose parent has none, every Claude Code session that CAT starts on native Windows among them, runs with the sandbox off and gets neither check; and the prompt optimizer also fails fast when its own session's Claude Code sandbox failed to start. The checks, their window and the ruling on Q27 stand. As decided then: a nested Claude session whose command sandbox does not start runs no command outside a sandbox, apart from the window below, through two checks that each run once per launch and never once per command ("Sandbox start" in §8; H47, H48). Before Claude Code starts, on Linux, WSL2 included, and macOS, the runner refuses the launch before it creates or resumes the nested session, with a message that names the check, the value found and the fix, when the Claude process's temporary folder, or a `TMPDIR` that a project or managed settings file's `env` sets, is longer than its sockets allow (72 bytes on Linux, 68 on macOS); on Linux, when `bwrap` or the file that `sandbox.bwrapPath` names is not executable, `socat` is not in a directory of the Claude process's `PATH`, `bwrap --unshare-user --dev-bind / / true` fails or the temporary folder is not a directory in which the runner can create a file; and on macOS, when `/usr/bin/sandbox-exec` is missing or does not run `/usr/bin/true` under `(version 1)(allow default)`. At the session's first Bash result the runner reads Claude Code's report that its sandbox failed to start, stops the Claude process at once, and the turn is an infrastructure failure whose reason quotes the report and says whether a Bash result followed it, never a pass or fail outcome. The Claude process keeps no `TMPDIR`, `TMP` or `TEMP` on Linux and macOS, so its temporary folder is `/tmp` (user ruling on Q27 in `plan.md` WI-164, 2026-11-23: "I'm fine with any approach that only runs once per session."). | Leaving it to Claude Code: since 2.1.330 a sandbox that fails to start lets every later command of the session run unsandboxed, despite `allowUnsandboxedCommands: false` (H47), which breaks the rule that every nested session runs inside its harness's sandbox. Setting `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB=1` for every session, so that Claude Code refuses every command when its sandbox fails (Q27's option (b)), rejected by the user: the scrub also removes credential-shaped variables such as `GH_TOKEN`, `SSH_AUTH_SOCK`, Git and tool settings and access to files such as `~/.gitconfig` from every command and forces the default permission mode (H48), so a child would not get what its parent has. A wrapper or hook that checks the sandbox before each command: the ruling allows only checks that run once per session. Reading the report alone: every deterministic cause would reach the window below and the undocumented message. The pre-launch checks alone: they cannot see a bridge that misses its 600 ms wait on a slow machine or Claude Code's unpublished start logic (H48). | What the commands see is unchanged, and the Claude session environment version stays. Each launch runs `bwrap`, or `sandbox-exec` on macOS, once before Claude Code starts. Bash calls that the model issues in the same assistant message as the call that receives the report can run outside the sandbox, with the user's permissions, before the runner stops the session: a known limitation that no once-per-session check closes, which opens only for a cause that the pre-launch checks cannot see and which P28 measures. The pre-launch checks restate sandbox-runtime's requirements, so a release that changes them needs the checks revised. The second check depends on an undocumented message, and a Claude Code release that words it differently needs a new recording before the runner trusts it, as for H30. |
| D170 | Revised 2026-11-23: a Claude session receives a source home's `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_API_KEY` or `CLAUDE_CODE_OAUTH_TOKEN` only through a key file, never through an environment: before it starts or resumes the Claude process, the runner writes the token that Claude Code's documented order selects, or the token of CAT's credential file when that order reaches it (D176), into `cat-api-key` in the session's `.claude` folder, created with owner-only access, lists the file in the session's `sandbox.filesystem.denyRead` and in a `Read` rule of `permissions.deny`, and of every session that the session requests, and sets the session's `apiKeyHelper` to `cat` with the file's quoted absolute path; it deletes the file once the Claude process has exited, and a resume writes it again from the resuming launch's source home. No session sets `CLAUDE_CODE_SUBPROCESS_ENV_SCRUB`, and the Claude process's environment holds no `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN` or `CLAUDE_CODE_OAUTH_TOKEN` (user ruling, 2026-11-23: option (c), chosen in a choice dialog, of the question whether D162 keeps the scrub; it replaces the ruling on Q12, "Clear it"; §8 "Claude authentication", H43, P20, P29). A `CLAUDE_CODE_OAUTH_TOKEN` that `claude setup-token` printed takes the same key file and helper, with the class `subscription` without a base URL, instead of refusing the launch as this decision first did (user ruling, 2026-11-23: "take that key, update .claude/settings.json and add `apiKeyHelper`"; H51, P29 clause (4)). | (a) Keep the scrub for a session whose source puts a token in the Claude process's environment and record its effects as a limitation: the scrub also takes Git, SSH, cloud, token and tool-home variables and files such as `~/.gitconfig` from every command (H48), against the rule that a child gets what its parent has, which is why the user rejected it for every session in Q27. (b) Refuse a source home whose Claude credential is a token: the user's own source home routes `ANTHROPIC_AUTH_TOKEN` to a local gateway, so the default launch would be refused. A key file in the source home that the source helper names: the runner would write into the user's home. Passing the token on the helper's command line: it would appear in the session's settings, in process listings and in the evidence. Refusing a source whose selected credential is `CLAUDE_CODE_OAUTH_TOKEN`, naming the stored login and a gateway instead: this decision first chose it, on the assumption that a request carrying that token from the helper would be unauthenticated or billed in a way that the user did not choose, because Claude Code documents the helper as returning an API key (H43); a session whose helper printed a setup token authenticated against `api.anthropic.com` (H51), and the refusal left a user whose only credential is that token without Claude sessions. | The runner, not Claude Code, applies Claude Code's documented order to choose among the tokens and the source helper, because the session's settings can hold one helper; a Claude Code release that changes the order needs the choice revised. A setup token's delivery rests on undocumented behavior that H51 observed once on Linux: a release that stops accepting it through a helper fails the session's first turn with Claude Code's authentication error, an infrastructure failure, and P29's clause (4) must be rerun. The token rests in a file of the session's slot while the Claude process runs, protected by its mode and by the session's denied reads, and a crashed runner leaves it there until the slot is resumed or emptied. The commands of a session inherit `ANTHROPIC_BASE_URL`, which holds no secret, and no `CLAUDE_SECURESTORAGE_CONFIG_DIR` since D176. P29 must pass before code that depends on it is accepted. |
| D171 | Name the prompt optimizer's commands for what they do: `start`, `continue`, `status`, `approve`, `request-changes`, `decide` and `stop`, where `continue` replaces `run`, `approve` replaces `confirm`, `request-changes` replaces `revise`, `decide` replaces `choose` and `stop` replaces `cancel`. A former name is refused with a message that names its replacement, before any change (user ruling, 2026-11-23: "1. Yes"). | Keeping the former names: `run`, `confirm`, `revise`, `choose` and `cancel` did not each say what the command does, which the ruling asks for. Accepting the former names as aliases: each command would keep two names in help, the skill and agents' habits, and the ruling rejects aliases. Refusing a former name as an unknown command: an agent or skill that learned it would get no way forward. | Every caller that still uses a former name, such as the skill of an earlier installed build or an agent's habit, is refused once and must use the name that the refusal gives. The `stop` command and the `stop` choice share a name, and both end the campaign. The contract tools and `help` keep their names. |
| D172 | Superseded by D176: on macOS, a source home whose `.claude` folder holds no `.credentials.json` and that names no other part has a stored login when Claude Code's Keychain item for it exists. The runner derives the item's service by Claude Code's own order, from the runner's `CLAUDE_SECURESTORAGE_CONFIG_DIR` and then its `CLAUDE_CONFIG_DIR` without `--home`, and from `<dir>/.claude` with `--home <dir>`: the default store, `Claude Code-credentials`, for an empty `CLAUDE_SECURESTORAGE_CONFIG_DIR` or for the user's default Claude folder, the runner's own home folder's `.claude`, which a launch selects with neither variable set or with `--home` naming that home folder; otherwise `Claude Code-credentials-<first 8 hexadecimal digits of the SHA-256 of the folder string>`. It checks that the item exists with one `security find-generic-password -a <USER> -s <service>`, without `-w`, so it never reads the secret, and refuses a source without the item, a Keychain that does not answer within 10 seconds and an unset `USER` before a slot, with status 2. The session gets the selection as `CLAUDE_SECURESTORAGE_CONFIG_DIR`: empty for the default store, as the runner's earlier code set it, or the folder string that the runner hashed (user ruling, 2026-11-23, in a choice dialog; §8 "Keychain login on macOS", H49, P30). | Refusing a Keychain-only source home as holding no login, which the runner did until this ruling: a macOS user whose subscription login is only in the Keychain could not start a session without a gateway or an API key. Reading the item's secret to validate it: the runner would hold the user's login and could meet an access prompt, and the ruling forbids it. Starting the session without a check: a source home without a login would take a slot and fail at its first turn instead of a refusal that names the fix. Always passing the source's `.claude` folder: Claude Code then reads the hashed item, while the user's default folder's login is in the default store (H49, case c), so every default launch on macOS would fail its first turn. | The detection depends on Claude Code's undocumented item naming: a release that changes it gives a refusal or a failed first turn, never a session under another account, and needs P30 rerun and the derivation revised. A macOS launch whose source has only a Keychain login runs `security` once. A source home other than the user's default needs a login made with `CLAUDE_CONFIG_DIR=<dir>/.claude claude`; one made under another spelling of the folder is refused. The Keychain item gets no secret-file check and no denied read; whether a session's commands can read it is P30's clause (6). |
| D173 | Superseded by D176: CAT never requires a long-lived `claude setup-token` token: a subscription login that `/login` stores, in `.credentials.json` or the macOS Keychain, stays a supported credential of a source home, and every session shares it through the store selection in `CLAUDE_SECURESTORAGE_CONFIG_DIR` that D162 and D172 define, never through a copy (user ruling, 2026-11-23; §8 "Claude authentication", H52, H53, H54). | Copying a login into a session's folder or its own Keychain item: a refresh token works once, so the second copy to refresh gets `400 invalid_grant`, Claude Code then deletes that copy's stored login, and the reuse may revoke the token family, which would end the user's own login too (H53: https://github.com/JakubKontra/claude-profile-manager/issues/50, https://github.com/anthropics/claude-code/issues/104359, https://github.com/anthropics/claude-code/issues/80085); one shared store has one refresh lock, which users confirm keeps several sessions working (https://github.com/anthropics/claude-code/issues/79223, https://paddo.dev/blog/three-seats-one-mac/). Disabling the Keychain on macOS so that sessions share `.credentials.json` as on Linux: no setting, variable or flag skips the Keychain while it works, and `--bare` and `CLAUDE_CODE_SIMPLE` skip it only by also ignoring OAuth logins (H52: https://code.claude.com/docs/en/authentication, https://code.claude.com/docs/en/env-vars, https://github.com/anthropics/claude-code/issues/96310, https://github.com/anthropics/claude-code/issues/93051). Requiring a setup token for a subscription: it is long-lived, and the ruling forbids forcing it. | Concurrent sessions that share one login can still race on a refresh (H53, https://github.com/anthropics/claude-code/issues/48786); CAT has not observed the effect on a session. A `/login` inside a session would overwrite the source home's login, because the session writes the shared store. The store selection rests on Claude Code's undocumented naming (H54, P30). |
| D174 | Every assertion names the requirement that it checks, and CAT refuses one that names none. No test declares outcome conditions: the scenario has no `## Expected Outcome` section and no assertion a `covers` key, and no coverage reply, outcome review search for an undeclared condition or effect-condition finding remains. Instead, every assertion that a reply tool decides, every check-program assertion and every judged assertion carries in the prompt test's `examples/` directory a passing example for each boundary class and at least one failing example, each a trial written as a directory of replies and, where the assertion reads more, a project and an activity; CAT runs each assertion's tool on its examples and refuses a reply tool or check program that fails a passing example and any tool that passes a failing example. In a test whose every expected outcome is a bare value, CAT refuses a judged assertion without a built-in tool whose statement holds `{{expected_outcome}}`. The per-test review of each judged assertion's evidence scope and split stays as the assertion review, which receives no test case. A confirmed campaign whose contract lacks examples gets a test revision (user rulings, 2026-11-23: an assertion that names no requirement is out of scope, because an agent that meets every requirement and still answers wrongly fails through no fault of the prompt; only decisions that need no judgement and are not fragile become code; the bare-value refusal stays; the open choices of where conditions are declared and how an uncovered condition is checked are moot). Revises D158, D160 and D168's examples. | Keeping outcome conditions with a requirement-less covering assertion: it checks a result that no edit of the prompt can improve, and the user ruled it out of scope. Adding a core-task requirement to every contract: the contract author can already name the operation of answering as a requirement that the prompt must not harm, so CAT need not add one. Coverage replies per test in the proposal: they belong to conditions, which the ruling drops, and examples kept with the test outlive the campaign and match the check programs' examples. Reply-only examples for every judged assertion, as near misses are: an `actions` judge needs the activity, and a reply-only record would fail every assertion about actions. Recognising a bare-value check in prose: CAT can recognise it only by `{{expected_outcome}}` without a model or a heuristic (D144). | The contract author writes at least one more example than the test has classes for each assertion that needs examples, and an example of an `actions` assertion holds its activity. CAT renders an example's activity as a trial record through the reader of the activity file that a peer evaluator's evidence uses. Nothing checks that every condition of an expected outcome is asserted: a result that no requirement asks for goes unchecked by design. The bare-value refusal also refuses an assertion that asks for meaning beside the value, which the author splits; a statement that names the value through other variables escapes it. The outcome review becomes the assertion review, and its findings are those of D164 and D165. |
| D175 | Check assertion wording against each assertion's own examples when the contract author's session ends: a reply tool or check program that fails one of its passing examples is refused under either `on_tool_failure`, any tool that passes one of its failing examples is refused, and the judge that the proposal would freeze judges each example of a judged assertion that its tool does not decide, from the example's record with the prompt of the assertion's evidence scope, refusing a judged assertion that passes a failing example and listing a failure on a passing example as a warning. A test that a mechanical check refuses gets no judged check until its correction, while the other tests are judged in the same pass, so every problem reaches the one correction turn (user rulings, 2026-11-23). Revises D159. | Reference replies per class shared by a test's assertions: they were written to meet every outcome condition, which D174 drops, so they no longer state what each assertion checks. Refusing a judged assertion that fails a passing example: the judge may have erred, or the example may miss what a requirement asks beyond the outcome, which only the user can judge, as D159 held. Accepting a reply tool under `judge` that fails a passing example: the author writes the passing examples in the wordings that the tool is meant to accept, so the failure would send a common reply to a judge session in every trial. Holding back every judged check until no test has a mechanical problem: the author would need a second correction turn for problems that the first pass could have found. | Every judged assertion is now compared, including one about actions, which costs one judge decision per example that its tool does not decide. A passing example that the author writes wrongly can still hide a stricter assertion. A tool under `judge` must pass every passing example, so the author writes those in its wordings. |
| D176 | A Claude session never uses a login that Claude Code's `/login` stores, in `.credentials.json` or the macOS Keychain: the runner neither shares, copies nor reads one, gives the Claude process no `CLAUDE_SECURESTORAGE_CONFIG_DIR`, so Claude Code's login store is the session's own new and empty `.claude` folder, and keeps the source's `.credentials.json` in the session's denied reads. In the stored login's place, last in Claude Code's order after the source's `env` tokens and `apiKeyHelper`, the runner reads CAT's credential file, `.cat/claude/.credentials.json` in the source home, which `CLAUDE_CONFIG_DIR` does not move and which is never a Claude configuration folder: `{"format_version": 1, "token": "<token>"}`, whose token is an Anthropic API key (prefix `sk-ant-api`, class `api_key`) or a `claude setup-token` token (prefix `sk-ant-oat`, class `subscription`); any other value refuses the launch, naming both forms. A present file that is malformed, larger than 16 KiB, holds a token of neither prefix or grants group or other access refuses the launch even when a credential that the source's `settings.json` names outranks it, naming the file and `claude-credential set` or `remove` (user ruling, 2026-11-24; §8 "CAT's Claude credential file"). The token reaches Claude Code through D170's key file and `apiKeyHelper`, so every Claude process of a launch sends the same token and none refreshes a login. The file is a source secret file, owner-only and in each session's denied reads, and CAT's Claude Code uninstaller removes the user's own. A source home whose only credential is a `/login` login refuses the launch with the message of a source without Claude authentication, which names `claude setup-token` and `claude-credential set --home <source home>`. The Claude Code plugin's `claude-credential` launcher saves the file (`set`: from a hidden prompt or standard input, never an argument, checked by prefix, written atomically with owner-only access), reports it (`status`) and removes it (`remove`), with `--home <dir>`, `--json`, and exit status 0, 2 for a refusal or no usable file, and 1 for a failed read or write (user rulings, 2026-11-23; §8 "Claude authentication", "CAT's Claude credential file", "No shared login", "`claude-credential`"). Supersedes D172 and D173; revises D162 and D170. | Keeping the shared login of D173: concurrent sessions race on a refresh, a session's Claude Code writes the user's login store, also from a sandboxed slot through the macOS Keychain, and a `/login` inside a session replaces the source's login (H53); the user ruled it out. Copying the login into each session: a refresh token works once, so copies invalidate one another and the user's own login (H45, H53). Keeping D172's Keychain check to word the refusal of a `/login`-only source: it would keep `security`, the undocumented item naming and P30 for a message, so the refusal names both fixes without looking. Storing the class in the file beside the token: two facts that can disagree, where the prefix already decides. A `cat` launcher with subcommands, such as `cat claude-credential set`: CAT's launchers are each one command named for what it does (D171), and a launcher named `cat` would hide the system's `cat`, which the session's `apiKeyHelper` runs. Taking the token as an argument: it would appear in process listings and shell history. Driving `claude setup-token` from CAT: the ruling leaves it to the user, and it needs the user's browser sign-in. Keeping the file with `uninstall` unless `--delete-data` is given: a long-lived secret would stay on disk with no CAT to use it. Ignoring a broken file that another part outranks, as Claude Code ignores an outranked credential: the user ruled on 2026-11-24 that it refuses the launch. | A subscription without a gateway needs a long-lived `claude setup-token` token, which D173 had avoided: a user whose only credential is a `/login` login is refused until they run `claude setup-token` and `claude-credential set`. Anthropic does not document the prefixes `sk-ant-api` and `sk-ant-oat`: a changed token format is refused by the runner and by `claude-credential set` until CAT accepts the new prefix, and a token whose prefix does not match its kind gets the wrong `CAT_HOST_LOGIN`. A setup token through `apiKeyHelper` still rests on H51 and P29's clause (4). Every session of a launch sends the one saved token: when it expires or is revoked, each session's first turn fails with Claude Code's authentication error, an infrastructure failure, until the user saves another. On macOS a `/login` that runs inside a session leaves a Keychain item named for the slot's folder, which later sessions in that slot outrank with their helper, and a command that starts `claude` without the session's `CLAUDE_CONFIG_DIR` selects the user's default Keychain item, which the macOS command sandbox may or may not let it read or write: unmeasured, and CAT neither grants nor checks it. A broken CAT credential file refuses every launch from its source home, including one that a `settings.json` credential would bill, until the user saves a valid token or removes the file. The uninstaller removes only the uninstalling user's own file; a file under another `--home` stays until `claude-credential remove --home <dir>`. An uninstall never refuses or fails because the file or its folder is already absent, and one whose environment names no home folder, `HOME` or `USERPROFILE` on Windows, removes everything else, leaves the file wherever it is, and says that it could not look for it and that the user deletes it or removes it with `claude-credential remove --home <dir>` from a CAT installation that stays (user ruling, 2026-11-24: "Users should always be able to uninstall even if some files that we want to delete are missing."; §8 "CAT's Claude credential file"). The requester's read check applies to the file, so a session whose sandbox denies reading it cannot launch sessions billed with it; CAT's installer adds no rule that denies the user's own sessions that read, so they may read the file as they may read a token in `~/.claude/settings.json`, and a deny-read rule can be added later without changing the file or `claude-credential` (user ruling, 2026-11-24, on Q28: "b"; `plan.md` WI-166). |
| D177 | A launch that a copy of CAT other than the installed plugin serves, such as an unpacked build or a copied runtime, is refused as before, but its reasons point at the installed plugin: the missing-server reason names the installed plugin's `request-server` (or says to install CAT when none is installed), and the writable-folder reason for the serving copy's own folder says to run the installed plugin's launcher instead of naming a path to remove from the sandbox (user ruling, 2026-11-24: "Yes", after a launch from a copied runtime under the project was refused with advice that could not fix it). |
| D178 | Ship two lazily loaded agent rules in both harnesses, each reached by its own route in the rule routing that every agent receives (user ruling, 2026-11-25: "both"). The first applies before a command prints another process's command line, such as `ps -ef`, `ps -o args` or a read of `/proc/<pid>/cmdline`: the agent prefers `ps -o pid,comm` to identify a process, and passes any listing of arguments through a filter that replaces `user:password@` in URLs with `***@`. The second applies before a credential file, such as a token, a key, `auth.json` or `.credentials.json`, is copied, moved, linked or written to another location: the agent never places such a copy where a session, a results folder, a trial project or a commit can reach it, and prefers a helper that reads the credential at runtime and does not share it. | A harness's sandbox command line can hold a proxy URL with a password, so a plain process listing writes it into the transcript. A copied credential file does not print the key, but it can leak through a session, a results folder, a trial project or a commit. Adding the two rules to every session's instructions would load them where no such command or copy arises (D138). One rule for both would pair two decisions with different triggers. | Two more routes in the always-loaded rule routing. An agent that needs a process's arguments reads them filtered, so it cannot see the password of a proxy URL. An agent whose process needs a credential and has no helper reports that instead of copying the file. |
| D179 | Let the release publish the packages that the release commit's Build run built (user ruling, 2026-11-26: "Apply all 7 recommendations", including "Let the release reuse the green Build's packages"), and fail when that commit has no passing Build run. The Build derives the release public key from the repository secret on a push and builds and uploads the release's archives with it and the commit stamp, keeps them 3 days, and Release verifies them ("Release packages" in §9). | Keep rebuilding all five platforms in Release: the recorded release repeated a build that the Build had just passed on that commit and waited about 2 hours more for a macOS x64 runner. Fall back to that rebuild when no Build is found: a second publish path that runs only when something is already wrong, so nobody would exercise it, and it would publish a release that no green Build gated, which the project's release rule forbids. Build archives without a key and have Release insert the key: it rewrites archives, so their digests, fragments and the tested bytes no longer match. Hold the public key in a repository variable instead of the secret: a second setting to keep equal to the secret, for no gain, since any workflow that a writer pushes can already read the secret and the Build step that reads it holds the key only for its own step. Run Release when Build completes: moves the trigger that the user controls from the tag to a branch event. Keep the Maven release-tag check: it needs a JDK and a download in a job that otherwise needs neither; the archives' names and stamps already carry the project version, and Release checks them against the tag. | A Build on every branch push reads the signing secret and stores about 0.5 GB of archives for 3 days. A release needs a passing Build of its exact commit whose artifacts have not expired (3 days), otherwise the Build run is re-run first. Release no longer proves that the tag is `v` and the Maven project version in Maven; it proves it from the archives built at that commit. |
| D180 | After registration and the settings entries, on install, update and repair, record Codex's content hash of each of CAT's own hooks of the installed version, from the app-server's `hooks/list`, as `trusted_content_hash` beside the declaration hash that the hook's table holds (D211 decides which hooks have a table), changing only that line of `config.toml`; when Codex cannot answer, the install succeeds and its message says the hooks may need the user's review; D208 makes a successful recording silent (user ruling, 2026-11-26: "Update the plugin to do this automatically next time", after an update left CAT's three hooks `modified` in Codex until both hashes were written by hand). D182 refines it for a Codex that lists a hook with its declaration hash alone. | Removing a stale content hash relies on Codex 0.172.0 trusting a table without one, which a later Codex may stop doing, and CAT cannot tell a stale content hash from a current one without asking Codex. Computing the content hash in CAT needs an algorithm that Codex does not document and may change. The app-server's `config/batchWrite` writes any setting without CAT's format-preserving checks or its record of what it wrote. Writing Codex's declaration hash where it differs from CAT's would trust a declaration that CAT did not check. Failing the install when Codex cannot answer would leave a working plugin reported as failed for a review that the user can still do. | One app-server start per install, update or repair, which also writes Codex's own state files in the home, as any Codex start does. An install that cannot reach Codex reports that the hooks may need a review. A test double for the app-server that follows the 0.172.0 schema and is rechecked when Codex changes it. |
| D181 | A check program's run that is not ready when it ends reports the last start-up stage that CAT observed, as a failure with its own cause where CAT can tell the cause: a sandbox program that exits with its own error or stalls in setup, a launcher that is missing, damaged or exits before it is ready, and a launcher that stalls; every other case stays an infrastructure failure whose message gives the time limit, the time taken, the last stage and the launcher's normal time to ready ([§6.4](#64-judge), check programs, start-up failures; user ruling, 2026-11-26: "we want to be able to detect the root cause instead of flagging it as a timeout. For all the other cases, treat it as an infrastructure problem."; and: "provide the information you mentioned with the failure message so we can differentiate between a too-short limit and a busy machine"; and, asked whether a start-up failure with a cause should end a guard pilot at once: "It should fail-fast"). Such a failure ends a guard pilot at once and pauses it for the user's choice, without charging the trial an infrastructure attempt; a run that is only not ready counts toward the limit. | Reporting every run that is not ready as a timeout hid a sandbox that the host refuses and a launcher that cannot run behind a limit that nothing could meet. Rejected: a duration after which a stage counts as hung, which has no measurement behind it and would call a slow first start a hang; markers that a wrapper writes between the stages, which would put a shell or a second launcher into the chain that the stages describe, while the process tree already shows them; deriving the cause from the output alone, which cannot see a sandbox that blocks without output. | The stages come from the process tree, which a host may hide: a setuid sandbox program's path is unreadable, and then the report says that the stage was not observed and is an infrastructure failure. The sandbox program's message is read for its own program name, `bwrap:` and `sandbox-exec:`, which is verified for bubblewrap and not on macOS. A spinning launcher and a first start that blocks for longer than a sixth of the limit are misreported as slow and as hung. The normal times are kept in the process, so the first runs of a process report none. |
| D182 | When Codex's `hooks/list` lists one of CAT's hooks, which meets every condition of D180, with its declaration hash alone, write no content hash for it and say nothing about it (user ruling, 2026-12-01: this is expected normal behaviour, so "No need to warn the user about this … Remove the warning", replacing the message of 2026-11-26 that named the program CAT ran and warned that a newer Codex may ask for a review; found 2026-11-26: an update ran the program that the policy recorded, codex-cli 0.160.0+41 (H60), whose listing holds no content hash, while Codex 0.172.0, which the user's PATH finds now, listed CAT's hooks as `modified`; the user's ruling, relayed the same day, asks for this message). | Reporting the hooks as not listed with the hash that CAT trusted, as before, names the wrong cause: Codex listed that hash. A message on every install, update and repair: it describes normal behaviour that the user cannot act on (2026-12-01 ruling). Writing a content hash is impossible: the listing holds none. | A newer Codex that the user runs may still ask to review the hooks, without an earlier warning from CAT. |
| D183 | Install, update and repair keep running the harness program that the policy records, for Claude Code and for Codex alike, and when that program no longer exists or is not executable they run the first program of the harness on the installer's `PATH`, confirm it by `--version` as a first install does, record its path and environment in the policy, and say in the message which program replaced which; a recorded program that exists but cannot start or fails the identity check still refuses and tells the user how to start over (user ruling, 2026-11-26: "the installer keeps running the harness program recorded at first install ... if that recorded program no longer exists, it runs the first program of the harness on PATH instead and records that new path in the policy"). | Refusing until the user deletes the policy and runs the entry command, as before (`docs/security-model.md`: later changes to `PATH` cannot redirect a routine operation): a user who moved or upgraded the harness had to start over, losing the policy's release source and version limits. Taking the program from `PATH` on every update, which the user did not rule: it would let any `PATH` change redirect every update, and would pick Codex 0.172.0 over the recorded 0.160.0+41 (H60) without the user asking. Falling back also when the recorded program exists but fails its identity check: the user ruled only for a program that no longer exists, and a program that fails its check may be a defect that the user must see. | A process that can change the `PATH` of an installer run, or write a folder on it, can now choose the program that a later install runs outside the sandbox after the recorded program is gone; D184 and D185 warn the user of the writable folders. The policy changes on an update, so a failure after the replacement leaves the new record in place. |
| D184 | Revised by D201 (user ruling, 2026-11-29): the check runs in the user-invoked `sandbox-status` skill, not at SessionStart. The skill checks every folder on `PATH` against the session's sandbox write grants as the session's settings give them (D183), and its report names each folder and the setting that grants the write, then the session continues (user ruling, 2026-11-26: warn and continue, never block). The check has its own reading of the sandbox, which overestimates (D186), and a write test in the harness's own sandbox settles the folders that the reading leaves uncertain (D201). | Blocking the session: ruled out by the user. Running the check at SessionStart, as the first version did: ruled out by the user's 2026-11-29 ruling that CAT runs no sandbox-related check at session start (D201). Warning at each command: no once-per-session check exists for it, and the agent would see the warning, which the user must. Reusing the policy readers that bound a child session (`ClaudePolicyReader`, `CodexPolicyReader`), as the first version did: they narrow the policy wherever a source is uncertain, and a narrowed policy can hide a grant that does exist, which the user ruled out (2026-11-27, D186). | One read of the session's settings or Codex configuration at each SessionStart, which the request server does anyway at each request. A second reading of the same settings, kept separate from the child-session readers so that their narrowing stays. A user who never runs the `sandbox-status` skill is never warned about a writable `PATH` folder in a session. |
| D185 | An install that selects a harness program from `PATH` in place of the recorded one (D183) warns in its message when the program's folder is writable by a harness sandbox, naming the folder and the setting, from the user-level settings, the managed settings and the settings of the project that the installer can determine, read as D186 reads them (user ruling, 2026-11-26, widened 2026-11-27). | Running the child-session policy readers in the installer: they need a live session's process and command line, which an installer run from a terminal does not have. Reading user-level settings alone, as the first version did: a folder that a managed or project setting makes writable stayed unreported, which the user ruled out. Reading a command line: an install has no session. Warning on a first install too: the user ruled only for the fallback, and the user chooses the `PATH` of a first install. | The installer's reading omits what only a session's command line or a project that the installer cannot determine grants, which the next SessionStart reports. |
| D186 | The `PATH` write check of D184 and D185 reads the sandbox write grants widely: a grant that CAT cannot interpret with certainty leaves its folder uncertain, which the write test of D201 settles and which is otherwise reported as "may be writable" with the setting that grants it, and a denial applies only when CAT is certain of it. A session or install with no sandbox in effect, or with a sandbox that is certainly off, reports no folder at all (a Codex session that sets neither a sandbox mode nor a permissions profile is in effect with workspace-write access when the user's configuration trusts its project, and has none otherwise; user ruling, 2026-11-29), and the implicit grants that the sandbox would add are dropped with it; layers that disagree on whether a sandbox is in effect keep their grants uncertain. The `sandbox-status` skill's report and the installer's warning say that they cover sandboxed commands only. A session whose sandbox settings or configuration CAT cannot read at all gets a report that says CAT could not check the `PATH` folders and names what failed (user rulings, 2026-11-27: "overestimate the grants; report what cannot be ruled out"; "If no sandbox is set, you shouldn't warn about protected folders being writeable. It's implied by the lack of sandbox."). | Reusing the narrowing readers: ruled out by the user. Reporting only certain grants: it hides a folder that the sandbox may let a command write, and a hidden folder is the failure that the check exists to prevent. Treating every uncertain case as an error that blocks the session: the user ruled warn and continue (D184). Narrowing or widening the child-session readers to match: a child session's policy must not exceed what the parent has, so it keeps its narrowing. Leaving an unreadable policy to the diagnostics, as the first version did: the user may then believe that the folders were checked. Reporting the working folder, `/tmp` and `TMPDIR` of a session with no sandbox: the user ruled that a missing sandbox already implies it, so the warning is noise there. | More warnings for folders that the sandbox does not in fact let a command write, each marked "may be writable" so the user can tell it from a certain one, fewer after the write test of D201, and a message in a session that has a policy CAT cannot read. Two readings of the same settings, one narrow and one wide, whose tests must show each case where they differ. A session with no sandbox gets no warning about its folders, so a user who runs without one sees only the settings that CAT cannot read. |
| D187 | Every place where CAT reads or reproduces Codex's machine-wide layer takes the folder from one owner, `CodexSystemFolder`, which gives `/etc/codex` on Linux and macOS and, on Windows, `OpenAI\Codex` below the program data folder that `SHGetKnownFolderPath(FOLDERID_ProgramData)` returns, with `C:\ProgramData` when that call fails; on Windows it names no `managed_config.toml`, because Codex reads that file on Unix only, and it locates `requirements.toml` through the registry value `RequirementsPath` of `HKLM\SOFTWARE\Policies\OpenAI\Codex` (64-bit view), which only the child-session policy reader reads (user ruling, 2026-11-27: "Support codex on windows now"), as it is stored: Codex expands no environment variable in it, so neither does CAT, and a `REG_EXPAND_SZ` value such as `%ProgramData%\OpenAI\Codex\requirements.toml` is a relative path, which Codex refuses to load and CAT refuses as well (P38 (5)). The `PATH` write check, which errs toward reporting, says that it could not check, naming the cause, when Windows names no folder; the readers that limit a child session, which err toward less access, refuse on that, on a registry value that cannot be read, and on a relative one. The session-start hook and the child-session layer check run on Windows. | Reading the `%ProgramData%` variable: a process can change it, and the user asked for the folder that Windows reports. Keeping the Windows skips of the hook check and of the layer check: they left a Windows session unchecked. Reading `managed_config.toml` from the Windows folder: Codex does not, so a file of that name would restrict a session that Codex leaves alone. Adding a requirements reader to the `PATH` check: it reads no requirements file on any platform. Treating a failed call as an empty folder: the files that Codex reads would then go unread without notice. Expanding a `REG_EXPAND_SZ` value, as `RegGetValueW` does unless asked not to: Codex does not, so CAT would bound a child by a requirements file that Codex never reads. | The live checks of P38 (5) confirmed on a hosted Windows runner, with Codex 0.172.0, that Codex reads the folder and a `REG_SZ` `RequirementsPath`, refuses a relative or `REG_EXPAND_SZ` value, and changes nothing for a `managed_config.toml`; the known-folder and registry calls run in Windows tests only. CAT's own Codex child sessions on native Windows stopped at the refusal, because Codex's Windows sandbox failed the other checks of P38 (D188), until D192 removed it. |
| D188 | Superseded by D191 and then by D192 (user rulings, 2026-11-27): CAT starts Codex sessions on native Windows under every Windows sandbox implementation, each of which counts as a sandbox, so the refusal below is removed, and the failures that it records are documented accepted limitations of `elevated` and `unelevated`. As decided then: CAT refuses every Codex session on native Windows until live checks (P38) show that Codex's Windows sandbox keeps a session that CAT starts within the policy that CAT computes for it. When every check passes for every sandbox implementation in scope, `CodexSessionSandbox.refusal` returns no refusal on Windows, with the tests that need it written first and seen to fail; when any check fails, the refusal stays and its message names the failed clause, the implementation and what happened. The implementations in scope are `elevated` and `unelevated` (user ruling, 2026-11-27, "mxc is out of scope"); when the refusal goes, CAT still refuses a Codex session whose effective configuration selects `[windows] sandbox = "mxc"`, and that refusal names `mxc` as an implementation that CAT has not verified. The checks run on a candidate build, the commit that would be integrated with the refusal removed, so that CAT's own request server, runner and forwarded launches are what is checked; the candidate is integrated only if every check passes, and a change after the checks reruns the clauses that it can affect. The host is a GitHub-hosted Windows runner that holds no Codex credential (user rulings, 2026-11-27: "Plan the live checks", and Q30): clauses that need no model run commands under `codex sandbox`, and clauses that need a model turn run against a scripted stub model provider; the child's turn reaching its real model host and the real Windows sign-in paths are deferred to a later run on the user's machine and do not block the decision (P38). Outcome (WI-177, 2026-11-27): the checks of writes, reads and network access failed under both implementations, so the refusal stays, and its message says what happened under each: under `unelevated` Codex refuses to start a session whose policy denies reads, as the policy of every session that CAT starts does; under `elevated` Codex rejected every command of such a session, a command wrote a file outside its writable folders through a hard link, and commands reached public hosts that the policy did not allow. | Lifting the refusal on Codex's source and the Linux research: the Windows sandbox has been run in none of CAT's tests, and the claims that a refusal protects (writes, reads, network) are the claims that a source reading does not show. Keeping the refusal and sending users to WSL2, as for Claude Code: the user asked for the checks. Building a Windows sandbox for CAT, such as an AppContainer with a restricted token: CAT has no code for it, and the sandbox that the user's own Codex runs is Codex's. An environment variable that skips the refusal for the checks: a permanent way around a safety refusal, for a purpose that the candidate build serves. Checking `mxc` as well: a hosted `windows-2025` runner cannot run it (`native MXC is unavailable on this executor`), and the user ruled it out of scope (2026-11-27). Lifting per implementation on a partial pass: the user's rule is all or none (user ruling, 2026-11-27, Q31), and a per-implementation lift would need CAT to read the implementation in effect and refuse the others, which is a separate ruling (WI-177, Q31). | The refusal continues: lifting it needs a Codex release whose Windows sandbox passes the checks, a test that fails first, and the user's ruling. A candidate build and its tests are discarded if a check fails. A host used for P38 gets changes to its machine-wide Codex folder and registry key that the checks must undo; the hosted runner holds no login, so a failing check exposes none. |
| D189 | Revised by D191 and then by D192 (user rulings, 2026-11-27). D191 removed the refusal of `mxc` (a configured `mxc` and `require_mxc`) with its naming of `mxc` as unverified, and with it the acceptance of `elevated` and `unelevated` as verified. D192 replaces the carrying: a child gets the `[windows] sandbox`, `[windows] allow_mxc` and `features.prefer_mxc` that win for its parent's launch, the launch's `-c` overrides and profile included, rather than the value of the runner's own Codex home alone, so CAT sets `prefer_mxc` only when the parent has it. The refusal when nothing selects an implementation stays. As decided then: on native Windows, a Codex session that CAT starts runs in the Windows sandbox implementation that its parent's configuration selects. The session's `config.toml` carries `[windows] sandbox` from the Codex configuration that CAT copies the session's connection settings from, the runner's own Codex home, and sets none when that configuration sets none, so that Codex takes the value of the machine-wide `config.toml` under it, as it does for the parent. The machine's `requirements.toml`, which Codex applies to the session as it applies it to the parent, constrains the choice unchanged: an implementation that `[windows] allowed_sandbox_implementations` leaves out is replaced by one that it lists, and with nothing configured and both listed Codex runs `elevated` (WI-177 step 1). Before the session starts, CAT refuses it, with the runner's refused-launch status, when its effective configuration selects `mxc`, that is, the session's `[windows] sandbox` or the machine's is `mxc`, or the requirements set `require_mxc`, and the refusal names `mxc` as an implementation that CAT has not verified; and when nothing selects an implementation, neither a `[windows] sandbox` nor an allow-list, naming the setting to add, because Codex then runs the session read-only and rejects every command (WI-177 step 1). CAT sets no `features.prefer_mxc`. | Choosing `elevated` for every session: on a machine whose user chose `unelevated` because they cannot set `elevated` up, the session's first command would start an administrator's setup that a session cannot complete. Choosing `unelevated` for every session: a user who set `elevated` up would get a weaker sandbox for the child than for the parent. Choosing one when nothing is selected: it decides for the user between an administrator's setup and the weaker sandbox, a choice that the parent never made; a refusal errs toward less access, as the readers that bound a child do (D187). Leaving the setting unset: Codex then rejects every command of the session. Keeping `prefer_mxc`: it asks for the implementation that the user ruled out of scope. | A user who has chosen no implementation in Codex gets a refusal that names the setting. A `-c windows.sandbox=...` override, a profile file or a project layer of the parent's Codex is not carried. How Codex resolves a configured `mxc` under an allow-list is not checked; CAT refuses it. |
| D190 | On native Windows, the Codex request server reads the Codex process's launch itself, outside the sandbox (user ruling, 2026-11-27: "do the reading outside the sandbox"). (a) The installer's Codex rules file allows the request server's Windows launcher, `bin\request-server.cmd` beside the installer launcher, as a rule whose pattern is that absolute path alone, spelled as the agent runs it, and `install`, `status` and `uninstall` report and remove it as they do on Linux; the runner launchers and `prompt-optimizer` get no Windows rule, and a rules file that an earlier install wrote without it is still recognised as CAT's and replaced. The request server's messages name that `.cmd` path on Windows. (b) The process lookup that every reader of CAT uses (`HarnessProcesses.system()`) reports, on Windows, the arguments of each process from its command line, which a new Windows call beside `WindowsKnownFolders` and `WindowsRegistry` reads with `OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION)` and `NtQueryInformationProcess(ProcessCommandLineInformation)` (class 60); CAT splits the line into arguments as the C runtime and Rust's standard library split one (the program that Codex is built with), the first argument without escapes. A process that cannot be opened or read reports no arguments, so the policy reader refuses as it does when Java reports none. (c) The server finds `codex.exe` only among its own ancestors, as it does on Linux, and takes no process identifier from a request or a command; no sandboxed command reads a Codex process. (d) `CodexSessionSandbox.refusal` is unchanged by this decision: D188 governed when it goes, and D191 removed it. (e) These changes stay integrated whichever way P38 decides (user ruling, 2026-11-27, "Keep them"): under D188's outcome (B), where the refusal stays, the rule that lets the request server run outside the sandbox on Windows and the Windows reading of command lines remain, the server's program refuses at once, and the session-start hook and the installer's check read Windows processes' arguments. | Reading the launch from inside the sandbox: a sandboxed command can read any `codex.exe`'s command line by identifier (the probe of P38) but has no ancestor link to its own, so with two sessions it could not tell which launch bounds its requests, and a command that chose the identifier would choose its own policy. Java's `ProcessHandle`: it reports no arguments on Windows (WI-177 step 2). Starting a process that lists command lines (WMI, `Get-CimInstance`): a second program, quoting rules of its own, and a service that a locked-down machine may not run, where the Windows call is the one that the probe showed to work. Reading the policy from Codex's configuration and the rollout alone: the policy depends on `-C`, `-c`, `--profile` and the sandbox options of the launch, which only the command line holds. Rules for every launcher on Windows: a runner launcher runs inside the session's sandbox by design (D134), and the user's ruling names only the reading. | A Windows process whose command line cannot be read, or a Windows without the class 60 information, makes the reader refuse, never guess; the probe ran on build 26100 with an administrator whose UAC is off, so a user who is not an administrator is a check of P38 (4). Every description of a process on Windows now costs one more read, as it does on Linux from `/proc`, and Claude Code's readers receive the arguments there too, where its launchers start sessions without a sandbox (D192). The class is not in Windows's public header, so a later Windows may change it; the refusal is the result. The rule matches the path as spelled, so a command with another spelling stays sandboxed and is refused with the message, as on Linux. Two sessions that start their first `elevated` command together collide in Codex's setup, which CAT does not prevent. |
| D191 | Superseded by D192 (user ruling, 2026-11-27: "mxc is not treated as the only sandbox type"): every Codex Windows sandbox implementation counts as a sandbox, so a session in `elevated` or `unelevated` is no longer read as one without a sandbox, the reading of the implementation in effect decides only whether CAT recommends `mxc` and refuses nothing, a child takes its parent's Windows selection (Q33, resolved), and the observations of (f) stay as accepted limitations, with P39 (2) answered: a command inside `mxc` cannot create a hard link. (a)'s removal of the Codex refusal and (g) stand. As decided then: on native Windows, CAT starts Codex sessions, and counts the sandbox of a Codex session as enabled when Codex runs the session's commands in its `mxc` Windows sandbox implementation and as disabled when it runs them in any other implementation, `elevated` or `unelevated`, or in none (user ruling, 2026-11-27: "Treat a sandbox using mxc as the sandbox being enabled; treat any other type of sandbox mode as the sandbox being disabled (since they have vulnerabilities)."). (a) **No refusal.** `CodexSessionSandbox.refusal` returns none on every platform, so the request server and the runner launchers start a Codex session on Windows as they do on Linux and macOS, and the optimizer's trial check passes; Claude Code's Windows refusal is unchanged. (b) **The implementation in effect.** For a Codex process, the session that runs CAT or a session that CAT starts, CAT reads it from the configuration that Codex applies to that process and never guesses: the requirements' `[windows] require_mxc` set to true gives `mxc`; otherwise the `[windows] sandbox` of the layer that wins (the launch's `-c` override, its profile, the user's `config.toml`, the machine-wide `config.toml`; Windows has no machine-wide managed configuration, D187) gives `mxc`, `elevated` or `unelevated`; no value gives none. CAT cannot tell, and refuses as its readers do for any setting that they cannot interpret (the policy reader refuses, the `PATH` check says that it could not check), when `features.prefer_mxc` or `[windows] allow_mxc` is set in any layer, when the requirements set `allow_mxc`, or when `mxc` is selected while the requirements hold `allowed_sandbox_implementations` (Codex 0.172.0 accepts only `elevated` and `unelevated` there); how Codex combines these is not established (P39 (1)). Availability is not an input: Codex runs `mxc` only on Windows 11 24H2 (build 26100.9278 or later) and 25H2 (26200.9278 or later), never on Windows Server, and a Codex that cannot use it fails the session's commands with `native MXC is unavailable on this executor`, so CAT reads what Codex applies and not what the machine could run, and the failure is Codex's, shown as it is. (c) **Enabled.** CAT reads the session's policy as it does on Linux and macOS (the permission profile and the latest turn's recorded profile, intersected), and bounds every session that the session requests by it. (d) **Disabled.** The session's policy is `ParentPolicy.UNSANDBOXED` whatever its permission profile or its rollout records, which is the state of a Codex session with `danger-full-access` or the bypass flag on Linux and macOS, so exactly what follows there follows here: a session that the parent requests is bounded by its own policy alone, the parent's denied reads, write roots and hosts narrow nothing and a requested write or host is never refused as missing from the parent's; CAT trusts every file that it reads to establish the policy or to exchange data, because the parent's commands could write them anyway; the session-start and installer `PATH` checks report no folder (D186); a parent with no network is not refused; the Credential Manager counts as reachable; and the request server runs Git for a worktree request without the check that the parent's commands cannot write `config` or `hooks`. Codex still runs the commands in the implementation that it uses; CAT does not rely on it to confine them. (e) **Sessions that CAT starts.** A session gets the `[windows] sandbox` that its parent's configuration selects (D189), and CAT writes its policy into its configuration as it does for a parent without a sandbox on Linux and macOS: the session's folder, the writes that the request names and the hosts that the session needs. Codex applies that policy in the session's implementation, fully under `mxc`, and under `elevated` and `unelevated` only as far as they enforce it (D188's findings: `unelevated` refuses a policy that denies reads, `elevated` rejected every command with error 267 on the hosted runner, a hard link and public hosts escaped); when Codex refuses the session or its commands, CAT shows Codex's reason and changes the policy for nothing to suit it. CAT still refuses a session whose configuration selects no implementation and lists none, because Codex then runs it read-only and rejects every command (D189), and it sets no `features.prefer_mxc`. (f) **Accepted limitations of `mxc`.** Observed on a GitHub-hosted `windows-11-arm` runner (Windows 11 Enterprise 25H2 build 26200.9974, Codex 0.172.0 arm64; `holdmyspot-com/cat` Actions runs 46093449051 and 46094034229): (1) a hard link in a folder that the session may write, to a file outside it, lets the session's commands write that file, and read it although the profile denies reading it (`cmd`, PowerShell and node appended to the outside file; `type` and `copy` read a denied `auth.json` placeholder), while a direct write or read, a file symbolic link, a junction and a directory symbolic link were refused, and Microsoft's mxc README says that hard links are not protected by design; whether a command inside `mxc` can create such a link itself is not established (P39 (2)); (2) a command's name lookups reach real DNS through Windows' DNS client service, though a TCP connection to a public host is refused (EACCES, or `CONNECT` answered 403 by the managed proxy) and loopback works under `allow_local_binding`, so a command can send information in the names it asks for, whatever the session's host list; (3) `dir` still lists the name of a file whose content is denied. CAT adds no protection for them and `docs/security-model.md` says so, with each one's evidence. (g) **What stays.** D187 (the machine-wide folder), D190 (the request server's rule and the Windows reading of command lines, Q32) and the deferred checks of P38 (the child's real model host, the real Windows sign-in paths) stay; Q31 ("all or none") has nothing left to decide, and the ruling "mxc is out of scope" is replaced. | Keeping the blanket refusal, or refusing a session whose implementation is not `mxc`: the user ruled that a sandbox other than `mxc` counts as disabled, not as a reason to refuse. Probing the machine for `mxc` (Windows build, edition) to decide: the answer that matters is what Codex applies, and a probe that disagrees with Codex would decide wrongly; Codex's own failure names an unavailable `mxc`. Taking an implementation that CAT cannot tell as disabled: a parent that `mxc` really confines would then bound its children by nothing, which widens them past it; taking it as enabled: it bounds a child by a policy that may not be enforced, but it is a guess that CAT's readers avoid, so they refuse. Reading the implementation from the session's processes or its rollout: the process identity shows it only from inside the session, and the rollout did not record it (WI-177 step 1); P39 (1) asks again, and a recorded value could replace the reading of the configuration. Setting `features.prefer_mxc`, or forcing `mxc` on a child whose parent is not in it: nobody ruled on it, and the meaning of `prefer_mxc` is not established (Q33, open). Refusing the nothing-selected state as disabled instead: the child could not run any command. Adding a protection of CAT's own against hard links or lookups: CAT has no Windows sandbox to extend (D188), and the user accepted `mxc` as it is. | A Codex user whose Windows sandbox is `elevated` or `unelevated` gets a session that CAT does not bound and children that Codex confines weakly or not at all; on the hosted runner `unelevated` and `elevated` failed to start CAT's children, so such a machine may run no child session, and Codex's reason is shown. `mxc` needs a Windows 11 client build, so a Windows Server user is always in the disabled state. The two `mxc` gaps stay open, so a session under `mxc` can be escaped by an existing hard link and can leak through name lookups; whether it can make the link itself is unknown until P39 (2). A configuration that sets `prefer_mxc`, `allow_mxc`, or `mxc` under an allow-list is refused by the readers until P39 (1) says how Codex resolves it. P39 checks the rest of `mxc` on Windows 11 on ARM, where CAT's windows-x64 build runs under emulation. |
| D192 | Every session that CAT starts gets the same type of sandbox as its parent, the harness session whose request or launch starts it, on every platform, and only the prompt optimizer requires a sandbox (user ruling, 2026-11-27: "change cat's policy. children always get the same sandbox type as the parent, and mxc is not treated as the only sandbox type. prompt optimization requires the presence of a sandbox or it fails fast, but the runner does not. the latter point is true across all the platforms."; with five clarifications the same day, each answered yes, and "recommend the use of mxc but don't force it on child instances"; §8 "Same sandbox as the parent"). (a) **The same type.** The type is whether a sandbox confines the parent's commands and, where the harness has more than one sandbox on the platform, which one; the child's policy within the type is still the intersection of the parent's policy and the child's needs (D133). Claude Code: on when the parent's policy reader finds `sandbox.enabled` in effect, off otherwise, and off for every Claude Code parent on native Windows, where Claude Code has no sandbox, whatever its settings say. Codex: on when the parent's sandbox mode or permission profile confines its commands, off for `danger-full-access`, the bypass flag, or no mode and no profile; on native Windows the child's configuration also gets the `[windows] sandbox`, `[windows] allow_mxc` and `features.prefer_mxc` that win for the parent's launch, its `-c` overrides and profile included, so that Codex resolves the child's implementation from the same inputs under the same machine-wide layers and requirements (revises D189; resolves Q33: the child takes the parent's type). A child in the other harness gets that harness's sandbox when the parent's is on and none when it is off. (b) **A parent without a sandbox.** Its child runs with its harness's sandbox off, on every platform: Claude Code with `sandbox.enabled` false and Bash allowed by a permission rule, because no one can answer an approval prompt; Codex with `danger-full-access`. The limits that only the sandbox enforces, such as the denied reads of the child's key file, login copies and login service token, do not hold for its commands, which reach no more than the parent's already do; Claude Code's permission rules still govern its file tools. (c) **The runners refuse no platform.** The request server and the runner launchers of both harnesses start sessions on Linux, macOS and native Windows, and the native Windows refusals of both, with their direction to WSL2, are removed. The refusals that keep a child in its parent's type stay: D169's checks for a child whose sandbox is on, the limit on denied and asked paths, and D189's refusal of a Codex child on Windows whose configuration selects no implementation and lists none. (d) **The prompt optimizer requires a sandbox.** Before `start` or `continue` admits a trial, on every platform, the optimizer fails fast, with the refused-command status and nothing changed, when the session that runs it has no sandbox in effect, as the request server's reading of that session's policy says, or when that session is a Claude Code session whose transcript holds in a Bash result Claude Code's report that its sandbox failed to start (H47: "Sandbox is enabled but failed to initialize" or "Sandbox is required but failed to initialize"). The message names the cause and the fix (§8). The request server also refuses each trial launch that the optimizer requests while the parent has no sandbox. The check of the trial harness stays: Claude Code trials on native Windows are refused. (e) **Every Codex Windows implementation is a sandbox.** On native Windows a Codex session in `elevated`, `unelevated` or `mxc` counts as sandboxed in every reader: the policy reader reads its policy as on Linux, the `PATH` checks report its grants, and it is taken not to reach the Credential Manager. These known weaknesses are accepted limitations, documented and not refused: `elevated`: a hard link in a granted folder let `cmd`, PowerShell and `node` write the file outside the folder that it names, and a name lookup, a public connection and a loopback connection succeeded under a profile whose network listed only `127.0.0.1` (P38); `unelevated`: it cannot enforce denied reads, so Codex refuses a session or a `codex sandbox` run whose profile denies any (P38), and a child under it therefore gets none ((g), Q35); `mxc`: an existing hard link in a granted folder lets commands write and read the file that it names, while a command inside `mxc` cannot create one (P39 (2)); name lookups reach real DNS through Windows' DNS client service; `dir` lists the names of denied files (P39). When Codex refuses a child or its commands under any of them, CAT shows Codex's reason and changes no policy to suit it. Every command of a child under `elevated` failed with `CreateProcessWithLogonW` error 267 on the hosted runner (P38); D193 gives its cause and D194 its fix. (f) **CAT recommends `mxc` and does not force it.** `docs/security-model.md` recommends `mxc` and lists, for `elevated`, `unelevated`, `mxc` and no sandbox, the known weaknesses with CAT's evidence and links to primary references where they exist (Codex's documentation or source for each implementation, the `mxc` README's statement on hard links, Microsoft's documentation for each Windows mechanism that it cites), and says which items are untested; `docs/installation.md` links to it. On native Windows, when the Codex implementation in effect is not `mxc`, or CAT cannot tell which it is, the install's message and the `sandbox-status` skill's report recommend `mxc` (the session-start hook runs no sandbox-related check, D201), name `[windows] sandbox = "mxc"` and the Windows builds that run it (Windows 11 24H2 build 26100.9278 or later and 25H2 build 26200.9278 or later, never Windows Server), and continue. CAT reads the implementation for that recommendation from the configuration that Codex applies, without probing the machine for it: the requirements' `require_mxc` gives `mxc`; otherwise the winning layer's `[windows] sandbox`; `features.prefer_mxc`, `[windows] allow_mxc` in a layer or the requirements, or `mxc` under `allowed_sandbox_implementations`, give "cannot tell". CAT never chooses `mxc` or `features.prefer_mxc` itself, and a child's configuration carries the parent's own selection, as (a) says (user ruling, 2026-11-29). (g) **Ruled (user rulings, 2026-11-28, `plan.md` Q34 to Q37).** Q34, "Refuse it": a sandboxed parent's child in a harness that has no sandbox on the platform, a Claude Code child of a sandboxed Codex session on native Windows, is refused with its reason, because it would reach further than its parent. Q35, "Drop the denied reads": a Codex child whose Windows implementation in effect is `unelevated` gets no denied reads, neither those of its policy nor those that the runner adds for the session (its key file, its login copies, the results folder, its session log and the login service's folder), so Codex starts it, an optimizer trial included; its commands can read those files, as its parent's commands can read the user's. The runner decides it once per launch, from the inputs that Codex resolves the child's implementation from (the parent's Windows selection that the child's configuration carries, under the machine-wide layers and requirements), read as (f) reads an implementation; where CAT cannot tell the implementation, the denied reads stay and Codex refuses the child if it applies `unelevated`. Q36, "Keep it sandboxed": a runner child of a Claude Code parent whose sandbox failed to start is bounded by the parent's configured policy and sandboxed, since the runner reads the settings, not the transcript. Q37, option (b): the fix of error 267 under `elevated` is the nested session's `control` folder and sibling-only denials (D193, D194). | Giving every child a sandbox whatever its parent has, as before: ruled out (clarification 1). Refusing runner sessions on native Windows and sending users to WSL2: ruled out (clarification 2). Counting only `mxc` as a sandbox (D191): ruled out ("mxc is not treated as the only sandbox type"). Setting `mxc` for children, or `features.prefer_mxc`: ruled out ("don't force it on child instances"). Checking only the trial harness's platform, as the optimizer did: once trials take the parent's type, an unsandboxed parent's trials would run unconfined (clarification 3). Detecting a failed parent sandbox from inside the optimizer's own command: a command cannot tell a failed sandbox from a permissive one (a permissive `sandbox-exec` profile runs inside another, H50), while the transcript holds Claude Code's own report, which the server already reads. Carrying the runner's own Codex home's `[windows] sandbox` alone (D189): a parent launched with `-c windows.sandbox=...` or a profile would get a child in another implementation. Refusing on error 267: ruled out (clarification 5). Probing the machine for `mxc` before recommending it: what matters is what Codex applies (D191 (b)'s reason). | A child of a parent without a sandbox runs its commands with the user's permissions, unconfined, and can read its own session's credential files, as the parent's commands can read the user's. A Claude Code user on native Windows runs nested sessions only without a sandbox, and prompt optimization only from WSL2 or Codex. A Codex user under `elevated` or `unelevated` gets children whose policies Codex enforces only in part: under `unelevated` a child starts without denied reads and can read its own credential files (Q35), and under `elevated` the commands of a child whose parent's grant covers its slot started failing with error 267 until D194 fixed it (D193). The policy bound that a starter passes to a runner must now say whether the parent has a sandbox, which a child policy alone does not. The optimizer's check reads the parent's transcript at each `start` and `continue` and depends on Claude Code's undocumented report, so a release that rewords it needs a new recording before the check trusts it, as for D169. The recommendation adds one reading of the Codex configuration at each install and SessionStart on native Windows. |
| D193 | Error 267 under `elevated` has an established cause, and its fix must keep every read that CAT denies today (2026-11-28; hosted `windows-2025`, Windows Server 2025 build 26100, Codex 0.172.0, no credential; `holdmyspot-com/cat` Actions runs 46098070584, 46098429809, 46098985388, 46099582883 and 46099870329; evidence in `temp/err267/` of session `cb14029f-9a5f-4e8c-a631-f9fa7f7ec6ce`). **Cause.** A child's command fails with `CreateProcessWithLogonW` error 267 only when three things hold together (case `p1`): (1) the parent's session used a folder that holds the child's slot, such as the project root that holds `.cat\sessions\<uuid>\slots\<slot>`, so Codex gave its sandbox group `CodexSandboxUsers` an inheriting write grant there; (2) the child's profile denies reads on an ancestor of its working folder, the results folder `slots\<slot>` that holds the nested session, which Codex applies as an inheriting deny of the group's reads; (3) Codex's write grant on the child's project skips the group because the inherited grant already gives it the access, so the inherited deny, nearer than the inherited grant, keeps the sandbox user out of the working folder that Codex passes to `CreateProcessWithLogonW`. Codex `rust-v0.172.0`, `codex-rs/windows-sandbox-rs/src/`: `acl.rs` lines 519 to 530 and 627 (the grant skips a group whose inherited access suffices), 902 and 1022 (the inheriting deny); `setup_provisioning.rs` lines 1000 to 1013 (the deny of the group's reads) and 1112 to 1150 (the write grants); `elevated/runner_client.rs` lines 74, 402 and 415 to 431 (the working folder of `CreateProcessWithLogonW`). That the logon's check of the working folder is what fails is inferred from case `p1` against `p5`. Without the parent's grant (`d1`, `d3`), without the ancestor's denial (`p2`), with only the entries beside the chain denied (`p3`) or with the project outside the denied folder (`p4`) the child's commands ran. **Fix: ruled (user ruling, 2026-11-28, `plan.md` Q37, option (b)); D194 gives it.** It leaves every read that CAT denies today denied on Linux, macOS and native Windows under `mxc` and `elevated`, including the key file, the login copies and every file created later in the denied folder. Denying only the entries beside the chain from the results folder down to the working folder, home and granted folders (`p3`) alone would not: CAT can name only the entries that exist when it writes the profile, and under `elevated` Codex denies them through access-control entries on those files, so a file that CAT creates or replaces later directly in the results folder, the harness folder or the nested session's folder would get no denial; the nested-session manager replaced `turn-checkpoint.json` and `session.json` there at each turn, through a new temporary file. So the files that CAT writes later live in a `control` folder of the nested session that exists, and is denied, before the profile is written (D194). | Denying the entries beside the chain without moving the files that CAT writes later (Q37 (a)): those files become readable to the child's commands, which is weaker than today. Putting the child's project and home outside the denied folder (Q37 (c), case `p4`): a second layout, whose new parent folders then hold other sessions' workspaces that the same question reaches. Keeping the denial and documenting it (Q37 (d)): every Codex child under `elevated` stays unusable. Denying the entries beside the chain on every platform: Linux, macOS and `mxc` deny by path, which covers later entries, and have no error 267, so they would lose that coverage for nothing (D194). Refusing a child under `elevated` whose parent's grant covers its slot: D192 rules out a refusal on error 267 (clarification 5). Giving the child's project an explicit grant of the group (`p5`): its command started in `C:\` instead of the project. | A Codex child under `elevated` whose parent's session covers its slot starts, which is the usual case, since a Codex parent's workspace holds the project's `.cat` folder; its commands read nothing that they could not read before. A nested session whose manager has no fixed slot, which shares its root with sessions that others create while it runs, keeps the whole-root denial under `elevated` and so can still fail with error 267 (D194). Children under `mxc` and `unelevated`, and on Linux and macOS, are not affected. |
| D194 | A nested session's folder has one shape for every sandbox type, and under `elevated` its denials name only what must be hidden (user rulings, 2026-11-28, `plan.md` Q37: option (b), then "For the sandbox directory change, apply this to the other sandbox types across all platforms if it makes sense to do so."). (a) **The shape.** `NestedSessionManager.create` makes the folder `<slot root>/<harness>/<slot ID>` with four folders before it writes any file: `project`, `home`, `artifacts` and `control`. `control` holds every file that the manager writes after the child's profile exists and replaces while a harness runs, `session.json` and `turn-checkpoint.json`, with the temporary files that replace them; they were beside the project before. Every other file in the chain's folders, the slot root, the harness folder and the nested session's folder, is written before the runner starts or after it exits: the startup permit, the launch request, the retained-trial successor receipt, `launch.json`, `.lock` and the link-copy record. One shape in common code, whichever harness and sandbox type runs, means one place that names the manifest and checkpoint paths and no per-type reading of them. (b) **Each type's decision**, adopted only where it keeps every protection that the type gives today and removes a special case, as the extension asks. (1) *Windows `elevated`*: adopts the shape and the sibling-only denials. When the nested session's manager has a fixed slot, whose folders only CAT writes into, the runner under `elevated` replaces the whole-root denial of the slot root with a denial of each existing entry beside the chain from the slot root to the working folder, home and granted folders; the entries that CAT writes later are in `control`, whose denial covers them, so nothing that is denied today becomes readable. Denying an ancestor is what made Codex skip its group's grant on the child's project and produced error 267 (D193). A manager without a fixed slot shares its root with sessions that others create while the child runs, and a denial of the existing entries cannot cover those, so it keeps the whole-root denial and can still fail with error 267; the caller's other denied folders keep theirs too. (2) *Windows `mxc`*: adopts the shape, keeps the whole-root denial; `mxc` denies by path, so every entry that CAT creates later is denied, and sibling-only denials would add a list and lose nothing that they cover. (3) *Windows `unelevated`*: adopts the shape; it has no denials (D192 (g), Q35). (4) *Linux*, bubblewrap: adopts the shape and keeps its whole-directory mask (D80), which already hides entries created later; the existing per-entry denial of a directory that holds read-only evidence is unchanged. (5) *macOS*, Seatbelt: adopts the shape and keeps the whole-root denial, which denies by path. (6) *Claude Code* on Linux and macOS: adopts the shape and denies every entry of the results folder beside the chain to the session's project, home, Claude temporary directory, evidence and request and response folders, those that exist when the session starts and those that appear afterwards, such as the nested session of a session that starts at the same time (user ruling, 2026-11-29: "Claude Code sessions must also be denied entries created later."). Before that ruling the runner denied the entries that existed, one by one, and never the results folder as a whole. A session that a request starts is denied the same way (user ruling, 2026-11-29: fix it too): when its requester's plugin lies in the results folder, `SessionRequestBroker.resultsAccess` gives a Claude Code session the whole results folder as its denied read and the plugin as `--read-only-evidence`, as it does for a Codex session on Linux with bubblewrap, on every platform, so the rules above leave the plugin and the folders that lead to it readable and deny the rest of the folder, entries created later included; a resume keeps the evidence that its start fixed. Claude Code reads an evidence directory through `--add-dir`, which makes it a write root of the session's commands and a folder that its file tools may edit (probed with 2.1.332 outside a `.claude` folder), so the runner also lists each evidence directory, a file's directory included, in `sandbox.filesystem.denyWrite` and denies `Edit` of it, for every session with evidence, judges included. Claude Code's `Read` patterns have no negation (a `!` or `^` is a character, and a class takes only positive ranges), so the runner writes the complement itself: for each folder on the way from a denied folder to the paths that stay readable, `Read` rules (`ReadDenialGlobs`) name every name that is not the name of an entry that leads on or of a readable path, which are a class of every other character, each shorter name and each longer name, one rule set per folder; a rule that names a folder denies what is inside it, and Claude Code compares names without regard to case. The rules go in `permissions.deny`, and Claude Code applies them to the file tools and, where its sandbox is on, converts them into the denials of each command it starts, so a command is denied an entry that appeared after the settings were written too (Linux, bubblewrap: verified with Claude Code 2.1.332 for `Read`, `Glob`, `Grep` and `Bash`); `sandbox.filesystem.denyRead` still lists the entries that exist, with the session's readable paths left out, and the rules do not claim a path inside a folder that the session may read or write. `control` is denied with no change. Limits: a sibling that differs from a readable name only by case is not denied on a case-sensitive file system; macOS's conversion of the rules into a Seatbelt profile is not verified, so a command on macOS is denied the entries that exist when the settings are written, which `denyRead` lists; a name that continues a folder's name on the way with a backslash is denied only where no bracket or caret is the next character of a name on the way, because Claude Code reads an escaped backslash as a wildcard that matches every name with that start (probed with 2.1.332) and no other form of a lone backslash matches, so the rules name the backslash with the range of `[`, `\`, `]` and `^`; on native Windows it has no sandbox (D192), so only its file tools are denied. (c) **Existing data.** Nested sessions are state of one run, kept in the session folders of the project that runs them, not in the plugin data directory that an install migrates, so no installation script can reach them and none is registered. A folder in the earlier shape has no `control/session.json`, so it is a session folder without its manifest: it records no process, keeps no slot and is not resumable, and an optimizer campaign that held such a retained slot starts that trial again. | Denying the entries beside the chain on every platform and every type: it adds a denial list and loses the later-entry coverage of the path- and mask-based types. Moving every file into `control`, `launch.json`, `.lock` and the link-copy record too: they are written before the profile, so the sibling denials already cover them, and moving them would change more consumers for no protection. Reading the earlier shape at runtime: the plugin-data rule keeps old-format handling inside installation scripts, and none can reach this data. | A Codex child under `elevated` starts and reads nothing that it could not read before; the shape changes where every reader finds the manifest and the checkpoint, in both harnesses; a retained slot from an earlier release is not resumed. |
| D195 | Partly superseded by D202, which replaces (f): CAT starts the native Codex that npm's launcher would start instead of refusing it. On native Windows, the Codex prompt optimizer runs a startup hook of the comparison under `codex sandbox` in the Windows implementation that wins for the owner session's launch, instead of refusing (user ruling, 2026-11-28: "design Windows confinement for the Codex prompt optimizer's startup hooks on native Windows, instead of refusing"; [§4.4](#44-trial-staging), "How the comparison confines a Codex optimizer's hook"). (a) The sandbox is started from the owner session's own Codex executable, whose folder, which holds Codex's Windows helpers, the owner's commands must not be able to write. (b) The owner's `[windows] sandbox`, `[windows] allow_mxc` and `features.prefer_mxc` reach the sandbox as `-c` overrides, as they reach a child's configuration (D192 (a)). (c) `shell_environment_policy` gives the hook its `HOME`, `CODEX_HOME` and `PATH` on every platform, replacing `/usr/bin/env`. (d) Under `unelevated` the hook gets no denied reads, as a child does (D192 (g)). (e) The hook may read every filesystem root (Codex's `:root`), as a child may, since `unelevated` refuses a run that may not. (f) Off Windows, a Codex executable that is npm's Node.js launcher, a script that starts with `#!/usr/bin/env node`, is refused before any hook starts, with a message that says that the launcher cannot run under CAT's confined search path `/usr/bin:/bin` and that the user installs a native Codex or puts it first on `PATH` (user ruling, 2026-11-29). | Keeping the refusal and directing the user to WSL2: the ruling replaces it. Starting the hook from `codex` on `PATH`: an npm install's `PATH` gives `codex.cmd`, and Java refuses a batch-file argument that holds a quote, which the sandbox state and the `-c` overrides hold. A CAT-written Windows confinement (a job object, a restricted token or an AppContainer): a second Windows sandbox to maintain beside Codex's three, weaker than or equal to them. A Windows `env` wrapper (`cmd.exe /c set`, PowerShell or a Java launcher): another program inside the sandbox whose quoting and search paths CAT would have to confine, where Codex already sets and removes variables itself. Finding the native binary that npm's package bundles, or adding `node`'s folder to the hook's search path, when `codex` is npm's launcher: a second Codex than the owner's `codex`, or a wider search path inside the sandbox; the ruling was to refuse and explain, and D202 now finds the native binary. Forcing `elevated` for hooks: it needs administrator consent where the owner's sessions run in another implementation, and it gives the hook another sandbox type than the owner's commands have, which D192 rules out for a child. Keeping the owner's denied reads under `unelevated`: Codex refuses such a run, so every comparison under `unelevated` would fail. | Under `unelevated` the hook's network is blocked only through environment settings and `elevated` reaches loopback and name lookups, as D192 accepts for children; a fresh sandbox home per hook run repeats `elevated`'s setup, which asks for administrator consent where Windows does not grant it silently. The change alone opens no Codex evaluator comparison on Windows, which waited on Q38 until D197 ported the check of Codex's approval of the hooks; what this decision opens is the comparison of a Claude Code evaluator's hooks under a Codex optimizer. D196 adds the denials beside the chain under `elevated`. |
| D196 | Under `elevated`, a startup hook of the Codex prompt optimizer's comparison (D195) gets the same denials beside the chain as a nested session (D194, for error 267 in D193) (user ruling, 2026-11-28: "Hook 267: option (a) — under elevated, startup hooks get the same beside-the-chain denials as nested sessions (reuse readDenials/BESIDE_THE_CHAIN)"; [§4.4](#44-trial-staging), "How the comparison confines a Codex optimizer's hook"). When `CodexSessionSandbox.readDenials` gives `BESIDE_THE_CHAIN`, an owner's denied folder that holds a folder that the hook may read or write (an owner's read exception, or the copy or trial home that the hook writes) is replaced by its existing entries beside the chain to those folders (`NestedSessionManager.deniedReads`); every other denied folder stays whole, and `unelevated` (`NONE`) and the other implementations and platforms (`WHOLE_FOLDERS`) are unchanged. | Refusing such a hook with a message naming the denied folder: the ruling chose (a), and the refusal would stop comparisons that a nested session can run. Leaving the whole folder denied: the hook's commands fail with error 267, so the comparison reports a failure that the hook did not cause. | An entry created inside such a folder after the hook starts is not denied, as for a nested session's results folder; the folder is listed once per hook run. |
| D197 | Partly superseded by D202, which replaces (e): the installation's Codex executable is the native Codex that npm's launcher would start. On native Windows and macOS, the check that Codex approved the exact startup hooks of a Codex prompt optimizer's comparison runs under `codex sandbox` instead of stopping the comparison (user ruling, 2026-11-28: "Q38: option (a) — port the check that Codex approved the exact startup hooks to native Windows (under codex sandbox) and macOS (Seatbelt / codex sandbox on macOS), so a Codex evaluator's startup-hook comparison runs there instead of being refused"; [§4.4](#44-trial-staging), "How the comparison confines a Codex optimizer's hook"). (a) The frozen plugins' installation and each hook listing run under `codex sandbox` with the hooks' profile (D195, D196): no network, writes only to the trial home for the installation and only to the listing's scratch folder and the listed home for a listing. (b) The Codex executable that starts the hooks' sandbox also runs as the installer and the app-server. (c) The owner's home is listed from a copy in the listing's scratch folder of its `config.toml`, its `installation_id` and the installed roots of the plugins whose approvals a trial plugin may inherit, leaving out every path that the owner is denied, and each listed declaration path in the copy is named by its path in the owner's home. (d) Linux keeps bubblewrap. (e) The installation's Codex executable is checked as D195 (f) checks the hooks' (user ruling, 2026-11-29): npm's Node.js launcher stops the comparison before the installation with that message. | Granting the listing writes to the owner's own `installation_id` and `.tmp`: the check would write the owner's Codex home, which the Linux check never does, and `.tmp` holds the marketplaces that the owner's Codex keeps. Seatbelt with a profile that CAT writes on macOS, as for check programs: a second macOS confinement beside the hooks' `codex sandbox`, with no Windows counterpart. Starting the installer and the app-server from `codex` on `PATH` on Windows: an npm install gives `codex.cmd`, which Java cannot pass the listing's quoted settings to. Keeping the refusal (Q38 (b)) or comparing without the check (Q38 (c)): the ruling chose (a). | Each comparison copies the eligible plugins once more; a plugin that holds a file the owner is denied lists its hooks as not trusted; every start repeats `elevated`'s setup in a fresh sandbox home, so the installation and the listing get longer deadlines under `codex sandbox`. A Claude Code optimizer's brokered comparison of a Codex evaluator stays Linux only (Q39). |
| D198 | Partly superseded by D202, which replaces (f): the request server and the runner resolve npm's launcher to the native Codex that it would start instead of refusing it. On macOS, a Claude Code prompt optimizer's comparison of a Codex evaluator's startup hooks, which the Claude Code request server brokers to the Codex runner, runs under `codex sandbox` instead of stopping (user ruling, 2026-11-28, on `plan.md` Q39: "(a)", port it; [§4.4](#44-trial-staging), "How the comparison confines a Codex optimizer's hook"). (a) The broker passes the runner `codex` from the request server's `PATH` as both the Codex executable and the program that starts the sandbox, and names it once among the approval sources that it authenticates. (b) The runner checks Codex's approval of the exact hooks under that `codex sandbox` as D197 does, listing the owner's home from a copy, and starts each hook under the same `codex sandbox` (D195). (c) The runner refuses a launch off Linux whose program that starts the sandbox is not its Codex executable. (d) On native Windows no comparison is brokered: a Claude Code session there has no sandbox, so its optimizer refuses before any trial (D192 (d)); the request server offers no broker and the runner refuses a launch that reaches it. (e) Linux keeps bubblewrap. (f) The request server refuses before it starts the runner, and the runner before it starts any process, when `codex` on the request server's `PATH` is npm's Node.js launcher, with the message of D195 (f) (user ruling, 2026-11-29). | Keeping the refusal (Q39 (b)): the ruling chose (a). A Windows broker that finds the `codex.exe` that the npm package holds and chooses a Windows implementation for a Codex evaluator of a Claude Code owner, which no Codex session supplies: no Claude Code optimizer runs on native Windows to use it while D192 (d) holds, so it would be code that no launch reaches. Seatbelt with a profile that CAT writes: D197's reason. Finding the native binary that npm's package bundles, or widening the search path, when `codex` is npm's launcher (ruled out 2026-11-29; superseded by D202, which finds the native binary and still adds no folder to the search path). Passing bubblewrap's place to a separate sandbox program on macOS: Codex's own sandbox is started from the Codex executable, so a second program would be one more that the owner's commands must not be able to replace. | The comparison runs only where `codex` on the request server's `PATH` is a native Codex executable, as a release archive or Homebrew installs it: an npm install's `codex` is its Node.js launcher, which does not start under the search path `/usr/bin:/bin` that the sandbox's launcher gets, so the frozen plugins' installation failed late with \"env: node: No such file or directory\" (hosted `macos-26` probe, 2026-11-28); the comparison then refused at once and said to install a native Codex (user ruling, 2026-11-29), until D202 started the native Codex that the npm package holds instead. A Claude Code user on native Windows compares a Codex evaluator's hooks only from WSL2, as D192 already has them optimize. Each comparison on macOS starts one more `codex sandbox` per hook run and per listing, as D197's do. |
| D199 | Every part of CAT that needs a session's project folder takes it from the harness's own record of the session, found in one lookup by the session's ID, through one shared component, `SessionProject` (user ruling, 2026-11-28: "CAT's Java code finds the session's project directory from the harness's own record, in one lookup by session ID, and drops the marker walk"; the same day: "every place in CAT's Java code that determines the session's project directory must use one shared method"; and, for hooks: "the session ID comes from the event's session_id" and the event's `cwd` is not the project). (a) **The records** ([§4.1](#41-storage)): Claude Code, the first `cwd` in the transcript `projects/*/<session-id>.jsonl`; Codex, `payload.cwd` of the first record, `session_meta`, of the rollout `sessions/**/rollout-*-<thread-id>.jsonl` or `archived_sessions/rollout-*-<thread-id>.jsonl`. A harness's module supplies how to read its record; the common code names no harness. (b) **Hooks.** Claude Code hooks use `CLAUDE_PROJECT_DIR`, which Claude Code gives them, and fall back to the record only when it is unset; Codex hooks look up the input's `session_id`. Codex materializes the rollout before it runs the SessionStart or SubagentStart hook (building the hook's input asks for the rollout's path, which creates the file), and `session_meta.cwd` is the folder that the thread started in, which a later turn does not change, so the lookup needs no fallback to the input's `cwd`. A Codex thread store that is not local has no rollout, and its hooks are refused. (c) **No fallback.** A missing, unreadable, ambiguous (more than one record for the session's ID) or project-less record is refused, and the message names the session's ID and the folder that was searched. A recorded folder that no longer exists is refused too, so that opening the session's directory cannot re-create a deleted project. The home-folder refusal (D127) applies to the recorded project. (d) **Kept apart**, because they are not the session's project: the optimizer's working repository, the folder from which the optimizer resolves its relative paths and at whose `.git` it creates the campaign's optimization worktrees (`AbstractOptimizerCommandScope.projectRoot()` and the optimizer's relative paths), because the repository to optimize can be a clone below the project; the working directory of a process that CAT waits for or launches (the wait-until commands, `run-part`'s command and the probe of a runner's sandbox); the folder or `--project` option of a launch, because a nested session is not yet a session with a record; the folder against which Codex resolves a relative `CODEX_HOME`; the folder that a build-admission or delegation tool reviews, which is the repository the tool runs in; and the folder of the installer's project settings. No hook reads its input's `cwd`. A guard in the build (`workingDirectoryAsProject` in `client/config/checkstyle.xml`) rejects a new `user.dir` or `Path.of("")` read in a class that is not one of those places, and a test class is exempt. | The marker walk of `1d9df73c2` (the nearest folder, at or above the working directory, that holds the session's marker): it worked only after the SessionStart hook had written the marker, fell back to a nearest-`.cat` or working-directory guess before it, and let two parts of CAT disagree about the project. An index file that CAT writes (session ID to project): a second record to keep consistent with the harness's own, which CAT would have to write before the first tool runs. Codex's SQLite state, `threads.cwd` in `state_5.sqlite`: CAT ships no SQLite reader, so it would add a native dependency (D6); the file name is versioned; and the column is rewritten by `ThreadSettingsApplied`, so it names the latest turn's folder and not the thread's start. The hook input's `cwd` at SessionStart, which is the first turn's folder only until a resumed session starts in another folder. | A session whose record is not on disk is refused, with the session ID and the folder searched, instead of working in a guessed folder: a Claude Code session whose transcript has not been written yet (its tool shells run only after a first message, so this is rare) and a Codex thread whose rollout was reverted into a file named `<thread>_<rollout>`, which the lookup does not match. A Codex subagent's hook input carries the main session's ID, so the lookup finds the main thread's rollout. One lookup lists a Claude Code configuration's project folders, or a Codex configuration's dated session folders, and so grows with their number. CAT cannot tell from a record whether a Claude Code session resumed from another folder keeps its first `cwd`, nor whether that `cwd` always equals `CLAUDE_PROJECT_DIR`. |
| D200 | A starting request server sweeps the `login-` folders that earlier servers left for the login service's socket, in the server's directory, the temporary folder and, off Windows, `/tmp` (user ruling, 2026-11-28; [§4.1](#41-storage)), because a server that is killed outright cannot remove its folder. Each server holds an exclusive lock on a `lock` file in its folder, which the operating system releases when the process ends however it ends, and the sweep decides each folder from that lock and what else it can verify. It keeps a running or starting server's folder, and never follows a link or touches another user's folder or one that it cannot read. The service sweeps only the folders that its caller names, so a test run sweeps no folder of the machine's user. | Deciding from the socket alone: a connection is also refused while a live server has created its folder and not yet bound the socket, so a live server's folder could be removed. | A killed server's folder stays until the next server starts, and each server keeps a lock file for as long as it runs. |
| D201 | The `PATH` write check runs only in the user-invoked `sandbox-status` skill (`/cat:sandbox-status` in Claude Code, the same skill name in Codex), and CAT runs no sandbox-related check at SessionStart or SubagentStart (user rulings, 2026-11-29). The skill reads in two steps. Step 1 resolves each grant from the settings as each harness does (the precedence of its layers, its pattern matching, what it does with a value of the wrong type, the running harness's actual launch, relative bases, `//`, `~user` and `$VAR` as literals). Step 2 tests only the folders that step 1 leaves uncertain, by writing in the harness's own sandbox: a CAT write-probe command exclusive-creates `.cat-write-test-<random>` (mode `0600`) in each folder and deletes it in the same sandboxed process, and the code that starts it, outside the sandbox, retries deleting each name that it created. The report gives each folder as writable (created), not writable (refused, dropped), "may be writable", naming the setting, or could not test, naming the cause. Codex: `codex sandbox -P <profile> -C <cwd> -c <replayed overrides> -p <config profile> --include-managed-config -- <probe>`, for a session that selects a named permissions profile only; a legacy `sandbox_mode` session keeps "may be writable", naming the setting. Claude Code, which has no sandbox subcommand: `claude -p` in the session's sandbox, with the same settings, project and flags, runs the write test through its Bash tool; on native Windows Claude Code has no sandbox, so nothing is tested. The installer has no session, so it runs no test and keeps "may be writable". A wrong-type value that Codex rejects at load is no grant, since the session would not start. The skill asks the session's request server (D134), which runs outside the sandbox, to run step 2, with no approval prompt (user ruling, 2026-11-29). The sandbox-related work that the session-start hooks did, the `PATH` notice of both harnesses and Codex's recommendation of `mxc` on native Windows, moves to the skill. | Settings only, the reading of D186 alone: it overestimates and cannot say whether a folder that a harness resolves at run time is writable, so the user keeps every "may be writable" line that a test could settle. A sandbox that CAT builds from its own reading of the settings: rejected as circular, because it repeats the reading that is in doubt; only the harness's own sandbox is a valid test. The write test at session start: rejected for the start-up cost, the model calls and the scratch writes on every start. The settings reading (step 1) at session start with only the test in the skill: rejected by the user, who ruled that session start runs no sandbox-related check. Running the test as the session's first command: it depends on the agent, which sees and must be told to run it, and it runs after the session has started. Starting `codex sandbox` and `claude -p` from a command inside the session's sandbox: they may not start there, and the request server already runs outside it and starts child sessions. | About 0.8 s per Codex test (`codex sandbox ... -- true`, observed on Codex 0.172.0); a model call for each Claude Code test, with its time and cost and the chance that the model does not run the test, in which case the folder stays "may be writable"; scratch files in each tested folder for the length of the test, left behind only when the delete fails and the retry does too. No cost at session start, and no warning there either: a user who never runs the skill sees no `PATH` notice in a session. A new skill with a `SKILL.md` for each harness, and two parts to keep with each harness's release: Codex's `sandbox` options, and the Claude Code settings that the reading encodes, which are observed on the pinned release before they are encoded. |
| D202 | CAT runs Codex and Claude Code whether they are installed as a native binary or by npm, on every path where it locates or starts `codex` or `claude` (user ruling, 2026-11-29: "remove the warning and make sure that cat is fully compatible with codex or claude installed by npm"; "cat must support running harnesses using a native binary or using an npm install. both approaches must be supported."; [§4.4](#44-trial-staging), "How CAT starts a harness that npm installed"). (a) One resolver turns the program found on `PATH`, or recorded, into the native program to start and the variables that npm's launcher would set. A native executable is used as it is. Codex's npm install is recognized from the program's real path: `<root>/bin/codex.js` of a package whose `package.json` names `@openai/codex`, or on Windows a `codex.cmd`, `codex.ps1` or extension-less shim next to `node_modules/@openai/codex/bin/codex.js`. The native program is `vendor/<target>/bin/codex` (`codex.exe` on Windows) of the platform package `@openai/codex-<linux-x64|linux-arm64|darwin-x64|darwin-arm64|win32-x64|win32-arm64>`, found by Node.js's resolution from `<root>`, or else of `<root>`, for the targets `x86_64`/`aarch64` `-unknown-linux-musl`, `-apple-darwin` and `-pc-windows-msvc`. The variables are those of `codex.js` 0.160.x and 0.172.0: `CODEX_MANAGED_PACKAGE_ROOT` is the real root, the inherited `CODEX_MANAGED_BY_NPM`, `_BUN`, `_PNPM` and `_VITE_PLUS` are removed and exactly one of them, chosen by `codex.js`'s own detection (npm by default), is `1`; no argument is added and `PATH` is not changed. A missing native program is refused with Codex's wording, "Missing optional dependency <package>. Reinstall Codex: npm install -g @openai/codex@latest". Claude Code's npm command is native on Linux and macOS once its install script has run; on Windows its shim points to `node_modules/@anthropic-ai/claude-code/bin/claude.exe`, which is started directly, and that file, while it is still the package's placeholder script (`echo "Error: claude native binary not installed."`), is refused naming it and saying to reinstall Claude Code with install scripts enabled. (b) Each check that applies to the program on `PATH` applies to the resolved program and to the npm package's folder. (c) The places: the installer's discovery, its `--version` identity check, its hook-hash step and its update command; the Codex and Claude Code runners and their plugin setup; the request server's brokered comparison; the hook confinement, the startup-hook comparison, the hook listing and the hook process; the Codex and Claude Code write tests; the optimizer's harness version check and exit notice; and the macOS keychain read of Codex's login. (d) The refusal of npm's launcher (D195 (f), D197 (e), D198 (f)) and the installer's warning that it could not ask Codex for the hashes of its hooks for that cause are removed; a native install behaves as before. (e) On native Windows the hooks' sandbox is still started from the owner session's own Codex process (D195 (a)), and a program that CAT resolves itself is fed by the resolver. | Keeping the refusal: the ruling replaces it. Adding `node`'s folder to the confined search path, or starting the launcher with a `node` from the host's `PATH`: a wider search path, or one more program inside the sandbox that the owner's commands must not be able to replace, and on Windows still a batch file that Java cannot pass quotes through. Asking `npm` or the launcher where the binary is: neither has such a command, and the launcher starts the binary. Recognizing the launcher by its name: a native install may be named `codex` anywhere, so only the real path and the package's own `package.json` identify it. | CAT encodes the layout of the npm packages `@openai/codex` (0.160.x and 0.172.0, with their platform packages) and `@anthropic-ai/claude-code` (2.1.318 and 2.1.332), npm's shims and `codex.js`'s choice of the package manager, and must recheck them when either package changes its launcher; an install whose layout CAT does not recognize is started as it is, as before. A pnpm, bun or Vite+ install is read from the same layout through Node.js's resolution, which no live install has confirmed. Each start of an npm install reads a `package.json` and a few folders. |
| D203 | Link-target copying is removed from the runner level and applies only in prompt optimization (user ruling, 2026-11-30: "We need to ensure that the prompt optimizer does not attempt to modify copies of external files. Copy them and then make them read-only."; [§4.4](#44-trial-staging)). It replaces the rulings of 2026-11-09 and 2026-11-10 that the runner keeps an outside link retargeted to a read-only copy of its target and compares the copies with a record when the session ends. (a) The runner's project copy keeps a link that leaves the project as a link to the real target, with no `link-targets` copy, no `link-copies.jsonl` record and no change check, and refuses a link whose target is missing or holds the project. (b) A sandboxed nested session reads the target and cannot write it: Claude Code gets a read rule, the sandbox's unwritable paths and `Edit` deny rules for the target, and Codex a read grant and a read-only bind mount; neither harness lets a command run outside the sandbox. (c) A session without a sandbox reaches the target as its caller does. (d) Every optimizer session whose project holds a file that the campaign cannot edit, which is an external participating prompt file, a link target outside the project and a declared referenced file, holds a read-only copy of it in a copies directory beside the project, with the project's path a link to the copy, and the sandbox denies writing it; no hash is recorded. A prompt author's edit of a copy is a blocked edit. | Keeping the runner's copy and hash check: the user removed it, because a sandbox that denies the write gives the same protection without a second copy of the user's files and a record to check. Making the optimizer's staged copies writable and comparing them afterwards: the optimizer would attempt the edit and learn of it only when the session ended. | An unsandboxed nested session can change a link's target, and the runner does not guard against it. A broker request still carries a copy of each link target in its archive. A link target that CAT refuses for a workspace file is refused for the same reason as before: CAT would write the user's own file. Revised by D204 (user rulings, 2026-11-30): a runner writes outside the project as its caller may, and a request carries read-only links instead of copies. |
| D204 | A runner may write outside the project, and a request carries links instead of copies (user rulings, 2026-11-30: "Runners should be able to write outside the project. A runner is not always used to run prompt optimization." and, about the request archive, "This should be changed to read-only symbolic links if possible."; [§4.4](#44-trial-staging)). It revises D203(b), (c) and its last consequence. (a) A nested session reaches the target of an outside link as its caller's permissions allow: a sandboxed Claude Code session gets an `Edit` allow rule and a sandbox write grant for each target that its bound policy lets it write, and a Codex session a write grant and a writable bind mount; the runner no longer refuses a workspace file at or below an outside link and writes through the link. (b) The launch option `--read-only-links` holds every outside target read-only as D203(b) defines it; the prompt optimizer passes it for every session that it starts, so the copies directory and every copy in it stay read-only, and the request server passes it for every session that a request starts. It is a flag, not a list of paths: a list that a requester names would let a request choose which of its targets stay writable. A launch that resumes a session replays the flag that the session's start recorded. (c) The request archive carries a link to a target outside the project as a symbolic link to the real target, with no copy and no `link-targets` folder, the target being the host's own absolute path with a slash for every separator (a drive-letter or UNC path on Windows), which the receiver refuses to read as anything else; the broker refuses a missing target, a target that the requesting session's sandbox does not let it read, and any such link when the requesting runner states no policy. | Passing the optimizer's read-only paths to the runner as a list: the copies would be named twice, and a request's list would need its own validation. Keeping a copy in the archive: it stores a second copy of the user's files that the ruling removes. Deriving the read-only grant from "outside link": it would let a prompt author write a campaign's copy of a file that it cannot edit. | An unsandboxed session, whether the optimizer's or requested, reaches an outside target as its caller does, and neither flag nor policy can deny it. A session that a request starts holds each outside target read-only and cannot write it, even when its requester could. A request's link names a target by its path on the requesting machine, so a target that the requested session's sandbox denies it reading, which the requester's denied reads also deny, makes the request refused rather than carried as a copy. |
| D205 | A launcher or hook script that starts a program for its caller passes the program every variable of the caller's environment as the caller had it, set or unset, empty or not, except what the launcher is meant to change: the removed JVM option variables, `LD_*`, `DYLD_*`, `BASH_ENV` and `ENV`, the UTF-8 locale handling with `CAT_CALLER_LC_ALL` and `CAT_CALLER_LC_CTYPE`, `CAT_INSTALL_DIR` in the hooks, and the PATH that the installer launcher restores (user request, 2026-11-30). A POSIX script keeps its working values in variables whose names start with `cat_launcher_` and never exports them, so a caller's variable of any other name is never assigned; the prefix is reserved for CAT's scripts, which overwrite a caller's variable that starts with it. A batch launcher ends its `setlocal` scope on the line that starts the program, which restores the caller's variables, then opens a second scope on that line that drops the JVM options for the program alone, so a batch caller has its own values again when the launcher returns. | Plain names such as `bin`, `java` and `name`: a caller that exports one of them would have it changed and handed to the program. Saving and restoring each of those names around the program: it needs a variable per name and an eval for each, to protect against names that nobody has a reason to export. Running the program from a subshell that prints its start line: it hides the same assignment behind a quoting layer. | A caller that exports a variable whose name starts with `cat_launcher_` loses it for the program. The launchers' Java and bats tests pass the old internal names as caller variables and expect them back unchanged; the Windows batch form is covered by the template test only, because no Windows host runs the bats suite locally. |
| D206 | Superseded by D209, whose copy of the installer runs outside every version folder and asks for the approval of CAT's hooks itself. An installer asks the harness for the approval of CAT's hooks, which starts a process of the harness, only while its own version folder exists. Where a registration deleted the running installer's folder, as Codex's `plugin add` does for the version that it replaces, the running installer leaves that question to the installer of the installed version, which the update then runs and which finds its version active (bugfix, 2026-11-30: an update from an installed Codex version reported that it could not ask Codex for the hashes of its hooks, "posix_spawn failed, error: 2", while the Codex program existed). | Putting back the runtime's `lib/jspawnhelper` for the question, as the run of the installed version's installer does: it recreates the replaced version's folder while Codex's app-server runs, and Codex selects the folder that it loads by name. Asking before registration: the version folder that Codex is asked about does not exist yet. Reporting the failed question as a warning and relying on the later run: the user is told that Codex may ask for a review when the later run asks successfully. | The decision is whether the running installer's folder is still a directory after registration, made once before the settings entries are installed, so a harness that keeps the folder, an install from an extracted archive and a repair still ask in the running installer. An update whose installed-version run fails records no content hash, and the failure message names the command that writes the entries. The same loss of the runtime's program also stops a data migration script and the startup-cache training that the running installer starts after registration, which D207 moves to the installer of the installed version. |
| D207 | Partly superseded by D209: no installer leaves the migrations or the training to another run any more, because the copy that runs every step keeps its runtime. The installer of the installed version still runs pending migrations and the training that a `pending-training` marker asks for, which a release with D207 leaves. Registration is the step that switches Codex to the new version, and the steps that follow it cannot move before it, so where the harness deleted the running installer's folder while it registered the version, the installer of the installed version runs the data migrations and trains the startup cache, as it asks for the approval of CAT's hooks (D206). User question and ruling, 2026-11-30: "Is it possible to complete the new installation before removing the old installation, in case something goes wrong? If not, apply 'the installed version's installer runs the migrations and the training'." The answer is no, step by step. Training writes the cache into the registered version folder and Java accepts it only for the module path that it was trained at, which exists only after `codex plugin add` copies the plugin there. The question about CAT's hooks lists the registered plugin's hooks. The data migrations run the registered version's scripts and change data that the earlier version cannot read, because the data version file then names a migration that the earlier release does not understand. The companion files, the final permission entries and the hook hashes replace what the earlier version uses (the agents it ships, the rules file that names its installer, the hashes that Codex trusts its hooks by), so after a failed registration the earlier version, which is still registered, would lose them. What an installer already does before registration changes nothing that the earlier version uses: it writes pending permissions for the incoming installer beside the earlier ones and the marketplace copy that Codex installs from. A failure before registration therefore leaves the earlier version registered, with its folder, data and entries unchanged. When registration deleted the running installer's folder, the installer runs no migration script and trains no cache, records the data version that stands for an absent data version file when migrations are pending, so that the installer of the installed version, which takes the installed release for an absent file, still finds them, and leaves a `pending-training` marker in the harness's installer state; the installer of the installed version, which the update runs once and which finds its version active, runs the pending migrations, trains the cache before it rewrites the entries and asks for the approval of CAT's hooks, then deletes the marker. That run's `aot_cache` stands for the update's. A failed run reports that the migrations, the cache and the approval are not made and names the command that completes the installation. | Restoring the runtime's `lib/jspawnhelper` around each start, as the hand-off does: it recreates the replaced version's folder, which Codex selects by name, while a migration script that may run for 30 minutes runs. Running the migrations before registration from the marketplace copy: the data changes before the version that reads it is active, and a failure leaves the earlier version with data that it rejects. Training in the marketplace folder and letting Codex copy the cache: the cache is trained for another module path and Codex's copy must equal the marketplace file for file. Writing the final entries before registration: a failed registration leaves the earlier version without the rules file that names its installer and with hook hashes that no longer match its hooks. Training whenever an up-to-date install finds no cache: an environment where training always fails would retry it on every run. Starting the installed version's installer with a flag that asks it to train: the install command that the hand-off passes is the one that every release accepts, and a rerun of the failure's command would not train. | A failure inside `codex plugin add` may leave no earlier folder, because Codex deletes it while it registers; only a real update shows what Codex leaves then. The data version file now records the earlier release's version when an update by such an installer finds it absent and migrations pending; that is the version that stood for the absent file, so no later install reads the data differently. Claude Code keeps the earlier folder, so its installer runs everything itself. A harness whose deletion removes the running installer's folder and whose update installs from an extracted archive or a download is unchanged. An update from a build without this change still runs its own migrations and training and fails or misses them where Codex deleted its folder, so such an update needs the command that the failure names. |
| D208 | A successful recording of Codex's content hash of CAT's hooks, on install, update and repair, prints no message: the recording is implicit. Every message about a hook that Codex may ask the user to review stays: Codex could not be asked, did not answer, refused, or did not list a hook as CAT trusted it; a hook listed with its declaration hash alone gets no message (D182). User ruling, 2026-11-30: "Update the installer to not output this message: 'CAT recorded in <home>/.codex/config.toml the hash that Codex lists for the content of 3 of CAT's hooks, so Codex runs them without asking you to review them again; uninstalling CAT removes these hashes with the hook hashes that CAT recorded.' Let's make it implicit." | Keeping the message tells the user about a recording that needs nothing from them and repeats on every update. Dropping the warnings too would hide the cases where Codex does ask for a review. | The user no longer sees which hooks received a content hash; `config.toml` and `uninstall` still show and remove them as before. |
| D215 | An entry script (all four scripts of D212, from the templates `installer.sh` and `installer.ps1`) compares the downloaded plugin archive's SHA-256 with the digest that it embeds before it extracts anything from it. When they differ, it deletes the download, prints that the download does not match the SHA-256 digest that the release published, and exits 1 without extracting the archive or running its installer. Nothing of a tampered archive reaches the disk outside the downloaded file, which the temporary folder's deletion removes (user ruling, 2026-12-01: an archive that fails its checksum is never unpacked). | Extracting first and verifying the extracted files, or listing the archive to reject entries such as `../x` or absolute paths before extracting: a tampered archive could still write outside the extraction folder, through such an entry or through a flaw in the extractor, before any check rejected it, and an entry filter repeats a decision that the digest already makes. Relying on tar's default refusal of `..` names and its stripping of a leading `/`: GNU tar, bsdtar and Windows `tar.exe` each behave in their own way, and the release does not control them. | A download that was tampered with or corrupted in transit gets the refusal and installs nothing. An archive that matches the pinned digest is trusted whole, as the digest that the release pins already authorizes. The tests show the order through outcomes only: the system tar refuses `..` entries, so a script that extracted first fails without printing the refusal, and a tar that honoured such entries would leave a file outside the extraction folder. |
| D213 | A failed `install`, `update` or `repair` says on its `❌` line which CAT version the harness has after the failure, read back from the harness: `CAT <v> is still installed.`, `No CAT version is installed.`, or `CAT <v> is installed, but its installation is incomplete.` when it registered its version before a later step failed; its `--json` result carries `installed`, `version` and `previous_version`. An update keeps the notes of an installed version's installer that writes them into its `message` after the first sentence, as one notice. A failure before or at registration leaves the earlier version registered and working; a failure after registration leaves the new version registered and incomplete, as D207 decides (user rulings, 2026-12-01: the failure line must say which CAT version is still installed, or that none is; an older installer's notes must not be dropped from the combined report; asked whether the old version keeps working when a newer version's install fails). | Taking the version from the failed step's record: a step that fails after registration may not have recorded what the harness switched to. Classifying an older installer's notes as notices or warnings by their wording: the format does not mark them, and a guessed warning sign would mislead. Rolling back to the earlier version after a failure past registration: Codex deleted the earlier folder during registration, the data may already be migrated past what the earlier release reads, and D131 removed rollback for that loss of data; a rollback limited to failures before the first migration awaits a user decision. | The failure line is longer by one sentence. A failure that the installer cannot attribute to a harness installation, or whose harness it cannot read, carries no installed clause. A failure after registration still leaves an incomplete new version that the next install completes, and the old version does not run in the meantime. |
| D212 | A release publishes one entry script for each harness and shell, `claude-installer.sh`, `codex-installer.sh`, `claude-installer.ps1` and `codex-installer.ps1`, in place of `cat.sh` and `cat.ps1`. A user runs `curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/<tag>/<harness>-installer.sh \| sh` or `irm https://github.com/holdmyspot-com/cat/releases/download/<tag>/<harness>-installer.ps1 \| iex`: no `sh -s --`, no `--harness` or `-Harness`, no script block. The release generator fills the harness, the tag and the SHA-256 digests into one template for each shell (`installer.sh`, `installer.ps1`). A script does not detect its harness from `CLAUDECODE` or `CODEX_THREAD_ID`, and it takes no argument: any argument, a version included, gets the usage error before anything is downloaded, which says that the script installs only its own release and that another release has its own script. The retired `--updater-only`, `--uninstall` and `--delete-data` options, and the PowerShell switches `-UpdaterOnly`, `-Uninstall` and `-DeleteData`, have no special handling. On Windows, `codex-installer.sh` still refuses and prints `irm <download URL>/codex-installer.ps1 \| iex`, preceded by `$env:CODEX_HOME='<home>'; ` only when `CODEX_HOME` is not `.codex` under `HOME`. The PowerShell script runs in a script block of its own, so that the caller's session keeps its strict mode and error preference. The commands that the installer, the update skill and the rules print for the user name the same scripts (user ruling, 2026-11-30). | Keeping one script for both harnesses and detecting the harness, as `cat.sh` did, because a shell that no harness started, or that both started, could not be told and the user then had to repeat the command with an argument. Keeping `--harness` for scripts that run outside a harness's shell, because the file name already names the harness. Keeping the retired options' refusal, which told a user of an earlier release how to uninstall: that release's own script serves a user of that release, and the usage error is what any other argument gets. Generating the four scripts from four templates: the two shells differ only in language, so one template for each shell has one copy of the download, verification and install steps to keep right. | The release holds four entry scripts, 17 files with the archives, the manifest and its signature. Every document, release note, skill and message that named `cat.sh` or `cat.ps1` changes. A user who still runs the earlier command against this release gets a usage error. `irm \| iex` runs the text in the caller's session, so the PowerShell script's body is a script block. Whether `irm` hands `iex` the script as text depends on the content type that GitHub serves the asset with, which only a hosted run of the command proves and a local test does not. |
| D211 | CAT trusts only the hooks that the user trusted. A first install writes no trust for any CAT hook, so Codex asks the user to review them. An update or repair replaces the `trusted_hash` of each CAT hook whose table holds one with the new version's declaration hash, then asks Codex for the content hash of those hooks only, and writes nothing for a hook that has no table: a hook that the user did not trust, and a hook that a release adds. A hook is the same hook across versions when it has the same Codex key (`<plugin>:<hooks file>:<event>:<group>:<handler>`), which holds no version folder. The runner's `--install-cat` keeps writing every hook's declaration hash. A table with a `trusted_hash` is the user's trust in every installation, including one from before this decision, where CAT wrote the hash at install time. An install says nothing of a carried trust, says in one sentence that Codex will ask the user to review the hooks that have no table, by the event in their keys, and keeps its warnings (user ruling, 2026-11-30: "The first time a user installs CAT in codex, he should be prompted by codex to trust the hooks. Subsequent update operations should retain that trust, even if the hashes change. If the update adds a new hook, the user should be prompted to trust it. In other words, we should only auto-trust hooks that users have approved in the current installation."). It supersedes the parts of D180, D182 and D208 that write or describe trust for a hook without a table. | Codex's key as the identity of a hook: it is the identity under which Codex stores the user's review, it holds no version folder (the recorded keys of 0.172.0 are `cat@cat:hooks/hooks.json:session_start:0:0`, `post_tool_use:0:0` and `subagent_start:0:0` for every version), and the installer cannot read the earlier version's hooks file after registration (D206). Naming a hook by its event and script was rejected: the script name is not in the key, and a rename would then drop a trust that the user gave to the same event. Telling CAT's own unreviewed writes from the user's reviews: a review writes the same `trusted_hash` as CAT did, a `trusted_content_hash` is not a sign of review because D180 writes it, and the record of what CAT wrote (`config.toml#hooks.state.…`) holds CAT's writes and no reviews; a distinction that the installer cannot read is not reliable, and treating CAT's own earlier writes as untrusted would prompt every existing user about every hook once, which the ruling does not ask for. Asking the installed version's Codex for each hook's `trustStatus` before registration, to leave a `modified` hook untrusted: it needs an app-server start on every update, a state that outlives the process that starts it when registration deletes that process's folder (D206, D207), and the interface of two installers; after D180 a hook that CAT carried has the content hash of its version, so a `modified` table only follows an update by an installer from before D180 or a change of the plugin's files by hand. Removing the user's tables when CAT is uninstalled, so that a reinstall is a first install: CAT edits only what it wrote (D180). Trials keep their trust: a trial home is a disposable copy that no user can ask, Codex runs without anyone to review, and a trial without CAT's hooks loads no CAT session rule, which would end every CAT trial before it starts. | A hook that Codex lists as `modified` before an update, because a user or an older installer left its content hash stale, is trusted again by the update: its table holds a `trusted_hash`. A reinstall after an uninstall keeps the trust that the user gave and that the uninstall left, and replaces a differing `trusted_hash` of that table with the new declaration hash. An update that an installer from before this change runs still writes the trust of every hook. A group index that changes between versions moves the user's trust to the hook that takes the key; CAT's hooks file has one group and one handler for each event. The first install prints one more sentence, and the prompt that Codex shows is Codex's own, which only a real Codex proves. |
| D210 | The installer's result for a person is a typed value, rendered in one place, that opens with a status line (`✅ <verb>: CAT for <product>, <version>` for a pass, `❌ Failed: …` for a failure), shows each warning as a block of its own below the status line opened by `⚠️`, lists errors as bullets, and ends with `Next: …`. Informational sentences are plain lines between the status line and `Next:`. An update that runs the installed version's installer prints one combined result. Exit statuses stay as they are: 0 for a pass with or without warnings. User ruling, 2026-11-30: "Improve success/failure emojis so they stand out more. For the warning case, the warning emoji should show up below the normal update message so users don't think that the message on the same line is the warning." | Keeping each message's own sentence order and its "Warning:" or "Restart …" wording leaves a person to read prose to learn whether the operation passed. Putting the warning sign on the status line reads as if the update itself were the warning. Printing the second installer's result after the first prints two status lines for one operation. | A JSON consumer gets two new lists, `notices` and `warnings`, and `next_command`, so the skills relay them and the commands that used to sit inside `message` now sit in `next_command`. Windows consoles need the output code page set to UTF-8 for the run. A sentence that says that something did not go as intended is a warning even when the operation passed, so the sandbox recommendation and the note that CAT left a setting as the user changed it are notices, and a program that replaced a missing one, a folder that could not be deleted and a release source that could not be reached are warnings. |
| D209 | The newer of the two versions runs an update, from a copy of its installer and Java runtime outside every folder that a harness manages (user ruling, 2026-11-30: asked "Should update run the version being replaced? Or always the newer of the two?", the user chose the newer, with the installed version only downloading the release, verifying its signature and starting the newer installer; [§8](#8-skill-and-command-interface)). (a) An installer in a version folder whose install would register a version verifies the release's signed manifest and approval under the harness lock, refuses what needs only the manifest, and places the copy in `installers/<folder>` of the harness's installer state, holding an exclusive lock on `<folder>/lock` until it deletes the copy: on an upgrade, and for another build of the active release, the incoming plugin, which it downloads, checks against the manifest, extracts, validates and keeps for reuse before it moves it there; on a downgrade, a copy of the active version's folder. (b) It deletes every other copy whose lock it can take, releases the harness lock, runs the copy's launcher with its own standard streams and environment, `CAT_INSTALLER_STARTED_FROM` naming its own folder and `CAT_INSTALLER_WARNINGS` holding its warnings as a JSON array, which the copy lists before its own so that the update has one result (D210), with no time limit, deletes the copy with the retries of every other deletion, names a copy that it cannot delete on standard error, and exits with the copy's status. (c) The copy runs every step. An upgrade's copy runs the extracted archive's install, `[--json] --home <home> [--create-profile] install --harness <harness>`; a downgrade's copy gets the older tag too, which an installer outside every version folder accepts only when its build is the active one, and then runs the older version's installer once to rewrite the entries (ruling of 2026-11-08). (d) The copy treats the folder that `CAT_INSTALLER_STARTED_FROM` names as the running installer's: version-folder retention keeps it or deletes it once the copy exits, an install that would replace it is refused, and a withheld permission names its launcher with `--create-profile` and the release's tag. (e) Retired: the deleted-folder branch of delivery, the marker that it writes, the leaving of migration scripts to another run, the installation without the hook-approval question, the hand-off's message variant about a deleted folder, and the restoring of `lib/jspawnhelper` with the `/bin/sh` hold; kept for releases from before D209: the installed version's installer runs pending migrations and the marker's training, and uninstall deletes the marker and leftover copies. | The replaced version runs every step and hands the steps that follow registration to the installed version (D206, D207): the user chose the newer version, and the hand-off left migrations, training and the hook question to a second process that a failure between the two could skip. Running the copy from a temporary folder: it is outside the harness's plugin data, may be on another file system, so the extracted plugin cannot be moved there, and may be cleaned while the copy runs. Restoring `lib/jspawnhelper` for each process that the replaced version starts: it recreates the replaced version's folder, which Codex selects by name, while migrations run. Passing the running folder as a new command-line option: a copy of an older build would refuse an option that it does not know, and the variable is ignored by such a copy. A downgrade run by the older release: it does not know the data format of the version it leaves. | An update copies or moves the newer plugin, runtime included, into CAT's plugin data and deletes it afterwards: one move on an upgrade and a copy of a version folder on a downgrade. The installer that started the copy waits for it with its own runtime, so Windows still holds its version folder's files while the copy registers the new version; which folders Codex then leaves, and whether the deletion of the copy succeeds within the retries on Windows, only a real update shows. Two updates at once: the second waits for the harness lock or, between two hand-offs, sees the first's copy locked and leaves it. A downgrade to a release whose installer is older still needs the active version's build to be from D209 on; an active build from before D209 refuses the tag in its archive form, and its message names the installer of the installed version folder, which then runs the downgrade itself. |

## 14. Acceptance evidence

The feature is complete only when every gate below passes on the final tree, together with the unrestricted project
build and the complete requirement inventory in `plan.md`. An end-to-end check proves what only a real harness can
show: that each harness's runners start their sessions and that prompt tests run through them. Behavior that depends
only on a harness's events is proven by unit tests that replay events recorded once from a real run (T3), and a
behavior that depends on a third-party tool, such as Git, by a unit test that runs the real tool.

| Goal | Required evidence |
|---|---|
| G1 | **End-to-end in both harnesses:** a deliberately deficient prompt system is improved in the optimization worktree; unselected attempts never touch the base; a certified, non-regressing candidate is delivered as a Git diff that includes its certification record, after which nothing of the campaign remains under `.cat/sessions/`. **Real Git:** a base with staged, unstaged or untracked changes, an empty untracked regular file included, is refused before any fork, and a base whose only untracked entries are character devices forks without them. **Removal:** keeping the incumbent instead of a regressing certified candidate also removes the campaign's files, an uncertified campaign keeps its files, and an interrupted removal completes on the next command (driver and delivery tests, because a regressing certified candidate costs hundreds of trials end to end). **Delivery:** disjoint post-fork base edits survive; same-file changes stop for direction; a target prompt file that differs in the base from the fork's record stops delivery before any write even when the candidate does not edit it, while a delivery of test files alone is not stopped by it; a fault between writes resumes without duplicating or overwriting. **Uncertified outcomes:** they leave the base unchanged unless the user explicitly chooses. An improvement proven by an inconclusive attempt is offered and, when kept, delivered as `improved, not certified`; when several attempts qualify, the best candidate so far is offered, even after later candidates fail. Driver and delivery tests prove these, because an uncertified certification attempt costs hundreds of trials end to end. An accepted uncertified candidate is labelled `not certified`. **Authoring:** an attempt whose manifest omits a changed hunk or cites an unknown test case is rejected; the minimality pass removes a hunk that the promotion replays do not need and keeps one they do; a weak round's 3 attempts promote only the best accepted one, unless the accepted attempts tie or classify one failing kind differently, when they race; the round after a revert and the round before a stalled-development pause are race rounds of 3 attempts per failing prompt test (6 where every assertion has a tool); a racer is dropped when another racer's lower 95% Wilson bound exceeds its upper bound in a development cell and no cell favours it, or when its upper bound falls below the working candidate's retained lower bound, always on equal prefixes; racers meet the same draw at the same position; the race ends with one racer, none, or 100 outcomes per cell and the fewest failures; the winner is minimised and promoted with its counts only if the pass leaves it unchanged; no racer is committed or certified, and the commit gate cannot pass during a race; an attempt that fixes some triggering test cases but not all is promoted; a triggering test case gets extra runs until its streak is unlikely for the working candidate; a promoted candidate that falls clearly below its predecessor is reverted; each attempt of a round receives its own approach (driver tests with a fake `SessionPort`). |
| G2 | **Proposal content:** every file that trials receive from the base source, every hook whose output differs in a trial's workspace, every workspace file and its source, including linked and external files, the symbolic-link report, and the volume warning. **Confirmation:** nothing but the judged checks of assertion examples and the guard pilot run before confirmation; feedback produces a complete new proposal. **Guard pilot:** it runs about 20 control trials per applicable prompt test in each selected harness's weakest cell on development test cases only, the proposal shows each assertion's rate and warns on a guard below the minimum pass rate `p_min`, a revision reruns only cells with changed pilot inputs, and its trials enter no count and spend no allowance. **Loading:** conditional and later-loaded prompt files are covered, with the loader configuration fixed from the fork through delivery. **Refusals:** forbidden edits are rejected (any edit to an external file, link and mode changes, loader configuration), and a proposal that lists a conflict cannot be confirmed; a target that trials would not load is refused, a participating prompt file that does not load from the project and has no mapping is listed, and a mapped file that differs from the base is a warning. A prompt file may map into several plugins, and each receives it. `start` refuses a missing or external import and a hook that fails only in a trial's workspace, and a candidate that loads or runs a project file its trials do not receive contributes no candidate. **Unavailable claims:** remote governing instructions, image/audio/video outputs and response-contingent obligations make the claim unavailable instead of being omitted. **Contract completeness:** the proposal lists, for each assertion that has no tool, why no built-in tool decides it; no prompt test gets an assertion that its scenario does not declare; a scenario that declares the id `expected_outcome` or holds the removed assertion's `### expected_outcome` form, a missing section, prose in a section of key-value pairs, a `## Scenario` or turn of key-value pairs without a `description`, an unknown key or section, a workspace link that is absolute, is missing, leaves the project, forms a cycle, holds itself or reaches a prompt test directory, a link that copies a prompt file, a link that Git records where the checkout holds another kind of file, a malformed variable, an undeclared or generated placeholder outside workspace-file contents, an unknown built-in tool, an `on_tool_failure` other than `fail` or `judge` or without a `tool`, an `evidence_scope` on a mechanical assertion, missing from a judged one, other than `response` or `actions`, or `response` with a tool that examines more than the replies, or a check whose evidence the harness cannot supply is refused. **Test cases:** workspace files are copied with placeholders replaced in names and UTF-8 contents and other files copied unchanged; an invalid file-name value or a name collision is refused; a generator call gets a seed and version once, two identical calls get different seeds, and each version expands to the same bytes on every run; the values file round-trips and rejects unknown fields. **Profiles:** a file binding a complete profile yields one cell; an unbound file yields one cell per inventory profile; a partial binding fixes only its dimension; a user restriction narrows the set. **Scope and templates:** confirmation defaults to the weakest cell for each applicable test and harness unless the user chooses another certification scope, the proposal shows the cells, weakest cells and minimum session count of each choice, and a described scope outside the inventory is refused; a prompt test with fewer than 2 distinct expected outcomes in either part is refused; the minimum pass rate outside 0.80–0.99 or with more than two decimals is refused. **Boundary classes:** a test case without a class, a class with a single distinct outcome, a class that only committed test cases fill, and two test cases that share an outcome and differ in class are refused; the split puts every class with 2 new outcomes into both parts, whatever the salt; a version 1 values file reads with untagged test cases. **Assertion agreement:** the guard pilot draws at least 2 trials of each class and shows each assertion's failures by class; a reply tool that fails one of its passing examples is refused under either `on_tool_failure`, a reply tool `pattern "next day"` under `fail` that fails the passing example "River. It arrives at midnight." of the class `arrives_exactly_at_midnight` is refused, and a judged assertion that the judge fails on a passing example is listed with its class, example and rationale as a warning that does not block `approve`. **Assertion examples:** an assertion that names no requirement; a reply-tool, check-program or judged assertion without a passing example for each boundary class or without a failing example; an example id that names no class of the test; an example that is a link or not a regular file; any tool that passes one of its failing examples; a judged assertion that the judge passes on a failing example; and a `response` assertion that the assertion review finds depending on what the agent did are refused, and no refusal names a part; an assertion that another built-in tool decides under `fail` needs no example; each example is filled from the first test case of its class in the values file, a failing example from the first test case, whatever the salt; a test that a mechanical check refuses starts no judge session until its correction, while another test of the same proposal is judged in the same pass and the problems of both reach the one correction turn; an `actions` assertion that the review finds depending only on the replies, or whose happening it finds a tool could decide, is a warning under "Judged assertions"; in a test whose every outcome is a bare value, a judged assertion without a tool whose statement holds `{{expected_outcome}}` is refused, one with a `pattern` tool under `judge` is not, and no assertion of a test with another outcome is; a test without a judged assertion starts no session; the review receives no test case; an edit to a file of `examples/` is a test revision; a confirmed campaign whose contract lacks examples revises the test before any other work. **Check programs:** a `check-program` path outside the test's `checks/` directory, through a link, of a file that is not a regular file or holding a placeholder is refused; a check-program assertion without a passing example for each boundary class or without a failing example, a program that fails a passing example or passes a failing one, a program error on a passing example, two runs of one example or one pilot trial with different outcomes, and a run that takes more than half the time limit are refused, naming the test, assertion, example and outputs and no part; a check-program assertion under `on_tool_failure: judge` with `evidence_scope: response` is refused; on native Windows, and on a Linux host without bubblewrap, a proposal with a check program is refused with the reason; an edit to a file of `checks/` or `examples/` is a test revision that reruns that test's examples. |
| G3 | **Statistical fixtures:** the joint budget sequence; exact decisions at the boundary, including equality not certifying; the [§2.4](#24-caps) caps and all-pass minimums; deficiency thresholds; improvement following from certification plus deficiency; and the proven-better and proven-worse decisions at `β_i / K` against frozen incumbent bounds; caps, all-pass minimums, bets, the commit gate and the baseline at minimum pass rates other than 0.95; the control and incumbent e-values on fixed pair paths, including `not certified: below control`, `not certified: below incumbent` and certification held back until both comparisons are decided. **Budget persistence:** restarts, revisions and resumed cancellations never reset the budget, while a new campaign does. **Report wording:** the claim identifies the frozen judge and its running harness, the benchmark, the held-out part and the conditions. A weakest-only claim lists the certified profile for each applicable test and harness. |
| G4 | **Assignment and order:** formal draws only after freeze; adoption in assignment order regardless of completion order; post-decision outcomes never change a decision. **Retries:** they cannot discard outcomes. **Evidence separation:** targeted trials and development outcomes, racers' included, never enter formal counts, and a race's drop decisions use equal prefixes so completion order cannot change them. **Staging:** it excludes optimizer state. **Dependence:** each trial has its own isolated project and harness home, staging excludes optimizer state, and a fresh judge receives only that trial's evidence, as required by [§2.6](#26-validity-conditions-and-assumption-review). The invalid-assumptions outcome is reserved for a future detector. **Held-out test cases:** the split by normalized expected outcome is fixed at the first validated proposal, and outcomes that differ only in case or whitespace share a part; committed test cases go to development and a new test case sharing a committed outcome does too; development trials, targeted runs and prompt author sessions receive only development test cases; formal and baseline trials draw only held-out ones; a formal failure reaches development only as its cell, test, failed assertions and behaviors, and the development test cases added after it never share a held-out expected outcome and join development only after two reproduction failures with the failure's behavior in its cell or a stressed profile, the contract author replacing test cases that do not reproduce, with a pause after 4 rounds; examples are filled in the values file's order whatever the salt, and no session that shapes a candidate receives the records of their judged checks; in both harnesses, no session whose output reaches development can read the held-out directory or the held-out results folder. |
| G5 | **Outputs:** four outputs in both phases with unavailable values explained. **Applicability:** each unaccepted material change makes a result historical; a changed command that an unchanged prompt tells the model to run leaves it current; a runner or CAT version change with an unchanged session environment version leaves it current; a raised threshold or a lowered error level makes it historical, and a lowered threshold or a raised error level does not; an unaccepted judge version makes it historical; accepting a non-loader change retains evidence, attempts and allowances across restart and discloses the acceptance in reports; after cleanup, `status` reports from the certification record, naming each changed condition and each unchecked one; a comparability field that only one side records makes the comparison `INDETERMINATE`; a new measurement identity ends a running attempt as `not certified: testing environment changed`, and a qualifying attempt under an earlier identity is offered separately, never ranked against current ones. **Remaining work:** minimum remaining trials match hand-computed values; no token total or time estimate is shown. **Size:** the status shows the size of the candidate's target prompt file, and no other file of the prompt system, and median trial input tokens against the incumbent's; a change to a derived source or a project rule alone leaves the size unchanged. |
| G6 | **End-to-end in both harnesses, recorded once:** a real ESC during a slice is recorded with its harness events, and Codex ESC stops admissions within 15 seconds. **Replay:** unit tests replay each harness's recorded interrupted turn and show that `continue` then retains completed outcomes and assignments, reruns in-flight logical trials, and keeps the certification index. **Unit fault injection:** recovery from every persistence step. **Campaign binding:** only the owning session can advance the campaign, including when it dispatches evaluation to another harness. **Background driver:** an end-to-end `--background` run in each harness that supports one wakes an idle session when it ends, through the host's exit notice in Claude and through the queued message in Codex, sent only after the lock is released and the state and delivery are stored, and a refused queue write is reported by the next `status`; a Codex session whose sandbox keeps the launcher inside it has `--background` refused with the reason; while the run is in progress `status` reports from the snapshot and names the driver, a second `continue` returns `busy`, `stop` stops the driver within the grace period plus 30 seconds and leaves the campaign cancelled and resumable, and `request-changes`, `decide` and `approve` are refused with a message naming `status` and `stop`; a host interrupt during the run does not stop it, and no foreground slice limit applies, so a test whose time limit exceeds 8 minutes is admitted; the skill uses the shell tool's own background mode, never `&`, tests nothing at turn starts and names no harness (driver, launcher and skill tests; one recorded end-to-end run). |
| G7 | **End-to-end in both harnesses:** trials, judges, prompt authors and the contract author run through the existing runners, and a prompt test runs through them; a trial uses a host tool. **Replay:** a text-output case and a file-effect case, each recorded once from a real trial with its judge session, are judged from the recording. **Unit:** a prompt test's fixtures, with a generated value, appear in the trial workspace; a failed built-in tool fails only its own assertion, and the judge still decides every assertion that no tool decided, in a trial of every purpose, while a tool whose `on_tool_failure` is `judge` hands its own assertion to the judge; `tool-used` and `tool-unused` with an input expression, and `changed-only`, decide from the record, and a trial that every tool decides starts no judge session and needs no judge qualification; a trial ends after a completed turn exactly when every assertion is settled, settled verdicts equal those of the whole trial, a judged assertion blocks early end, the record shows the turns not run and where each assertion settled, and the share ended early is reported (recorded-trial tests and a fake `SessionPort`); control trials run on the control source, where the target prompt file is empty and every other prompt file is unchanged, each with its paired formal trial's test case. **Evidence scope:** a trial's judged assertions are decided in one session per scope; a `response` session's prompt holds the turns and replies and no evidence section, tool result or path, and it is granted no evidence root; an `actions` session's prompt is unchanged. **Verdicts:** two trials of one test case whose replies are identical get one verdict per `response` assertion with one judge session between them, whether they finish apart or together, even when their tool activity and transcripts differ; an `actions` assertion is judged in every trial and no record of it is written or read; a trial whose `response` assertions all have records starts no `response` session; a change to the assertion, its scope, the test case, the judge's identity or the replies is a miss; no development trial finds a held-out record; the first verdict recorded is final; a hit adds no shadowed or spot-checked trial. **Failure class:** a formal failure's summary to development names the failed test case's class and none of its values, a failure group is keyed by class, and the new development test cases of a group carry its class. **Delivery:** every delivery (certified, improved but not certified, an accepted uncertified candidate, and keeping the incumbent) writes each confirmed prompt test's values file, and its scenario and fixtures when the contract author created or edited them. Trials run under the profile of their cell, as the harness events show. A trial with a read-only service credential and one with a disposable fixture are both eligible, and a known persistent write is refused before dispatch. **Capacity:** the shared capacity bounds sessions across two concurrent CAT processes. **Trial plugins:** a trial installs exactly the plugins that the prompt test configuration lists for its harness, and a campaign whose configuration lists two plugins installs both; a project-built plugin comes from the build that `start` ran on the fork commit, not from the user's installed copy; a candidate's edit to a target that a project-built plugin ships, and a control's emptied copy, reach the plugin that the trial loads; a configuration without CAT runs trials without CAT; and `start` refuses a target without a configuration. **Check programs:** exit status 0 passes, 1 fails and 2, a timeout, an output over the limit and a program that does not compile are program errors that fail the assertion under `on_tool_failure: fail` and go to the judge, with the output as observed value, under `judge`; the program receives the trial's final project, initial project, activity and replies and its arguments with placeholders filled, from the same directory layout for a trial of either harness, and runs once per trial after the last turn, in the owner's driver; a program cannot reach the network, write outside its scratch directory, change its input directory or read the held-out directory (unit tests with the real bubblewrap on Linux and the real `sandbox-exec` on macOS, which a host without them skips with the reason); a test with a check program never ends early; no trial project and no judge prompt holds the program's text or its examples. |
| G8 | **Unit:** representative development trials go only to development cells; the weakest cell is the lowest effort of the least capable model in the harness-specific scope by the proposal's capability ranking, and no trial runs to find it; a cell with a formal failure becomes a development cell; within a prompt test and harness, formal trials go to development cells first and to another scope cell only after every development cell and every cell below it are certified; allocation picks the riskiest prompt test first; control trials run only in cells certified by their built-in tools and judge, and extra formal trials run only to complete pairs; concurrency follows [§3.3](#33-allocation-and-concurrency) exactly, including each unit's starting window, its drop at a consuming failure, its unchanged window at other failures, the halving after infrastructure attempts, the cell limit and the ceilings, and a racer's window within the same ceiling. **Throttling:** it responds to utilization, rejections and provider refusals, and a hold set by one process delays every other process's acquisition. **Volume warning:** the authentication warning appears for a subscription login. |
| G9 | The optimizer and capacity unit tests pass under parallel methods with `HOME` and `user.home` pointing at a nonexistent directory. A source audit finds no static mutable state, no `Thread.sleep` on tested paths, and no mutable test-class fields. Calibration and each Git operation have exactly one owning test, and no Java test starts a runner, a harness process or a model. |
| G10 | Both harness artifacts ship the new skill and the `prompt-optimizer` launcher. No reference to the old procedure remains, `failure-regression-promotion.md` follows D13, every recorded regression scenario is a prompt test directory in the format and location that [§6.3](#63-prompt-tests-and-test-cases) and §8 name, and a proposal that omits one is refused. |

**Shared-campaign acceptance for G1–G8.** With both harnesses installed, one owner starts a campaign whose native
Codex and Claude Code trials load the same tracked target through their respective entry files. Verify that both
use the same prompt tests, case populations, expected outcomes and assertions. The proposal records each harness's
pilot, the development records identify the same candidate on both, and every formal result
in the single certificate names that candidate and attempt index. The delivered Git diff matches the certified
snapshot. Deterministic checks prove that CAT refuses a missing runner before dispatch, a regression on either
harness blocks the commit gate, a runner hold or owner restart preserves the exact assignments and results, and
formal passes on different snapshots cannot produce a shared certificate.
