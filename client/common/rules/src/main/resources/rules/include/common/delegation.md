# Safe Work Delegation

## Design Goals

- Allocate workflow work to the least costly authority that can verify or decide it: deterministic work to authoritative
	automation, bounded review to independently checkable delegation, and high-judgment decisions to the authority able to
	evaluate them.
- Isolate delegated writes and integrate them through one parent-owned boundary so concurrent verification cannot grant
	one delegate authority over another delegate's files.
<!-- Two delegates ran full clean builds at the same time in one checkout: each clean deleted the other's compiled
     classes and archives, and each built the other's half-edited files, so together they needed about eight full
     builds instead of two, with no defect behind the failures. -->
- Keep each delegate's builds and tests from deleting or reading another delegate's unfinished work, so that concurrent
	delegates neither fail on each other's build output or edits nor spend builds treating such failures as defects of
	their own change.
<!-- Parent launch and handoff failures were previously misreported as delegate failure or unavailable external state,
     causing recovery to stop at the wrong responsible boundary. -->
- Require a parent to classify an observed delegated outcome before selecting recovery, so an unreadable handoff or
	parent launch mistake cannot be reported as a delegate failure or an unavailable external prerequisite.
<!-- A parent repeatedly made placeholder tool calls while direct delegation was available, then treated the absence of
     a launch receipt as a launch failure. -->
- Ensure a required delegate launch uses its documented direct operation and receipt before any wait, recovery, or
	status conclusion, so an unrelated tool result cannot be mistaken for a launch attempt.
- Wait for a live delegate by blocking until it returns, rather than observing it at intervals.
- Brief a delegate whose work a method rule governs with that method, so that the delegate does not choose a method
	that the rule would have prescribed, and add nothing to a delegation that no method rule governs.
<!-- A parent sent one subagent four topics, two of them independent of the others, with one shared reading list; after
     45 minutes the subagent had read about 15 rule files and changed no file. -->
- Split delegated work into as many independent subtasks as its dependencies allow, each run by its own subagent with
	only the context and focused checks it needs and each large enough that its own work outweighs a subagent's fixed
	cost, so independent work proceeds concurrently, no delegate spends its time on context or checks that belong to
	other work, and the full build runs once, after integration.
- After a cybersecurity stop, use a planning subagent to split permitted work that is eligible for delegation, and
	assign each eligible subtask to a separate subagent once its dependencies are satisfied. Work that can proceed
	independently starts without waiting for a decision on the blocked operation.
<!-- A parent gave one implementer five parts of a work item and a reading list of whole design sections; after more
     than two hours the implementer had committed nothing. -->
- Point each subtask at the exact passages its decisions depend on, so that it spends its time on its deliverable
	rather than on searching documents for them.
<!-- Delegated work was re-run after earlier attempts, and the brief named none of their outputs as superseded, so each
     new agent read earlier rounds' receipts that no longer applied. -->
- Keep a delegate that re-runs earlier delegated work from reading the earlier attempts' outputs that its attempt
	replaces, so that it neither spends time on them nor acts on results that no longer apply.
<!-- A coordinator briefed every unit of a multi-unit implementation to its most costly implementer, although several
     units were mechanical, such as a configuration-path change, a rename and applying a ready patch, because each brief
     mixed open design choices with the edits that follow from them. -->
- Run each delegated implementation task on the least costly available agent whose result a build, test or diff check
	can accept, by settling the choices a task leaves open before delegating the edits that follow from them, so that
	mechanical edits neither wait for nor pay for judgment that they do not need.
<!-- A parent sent a credential-handling change, whose brief already settled every behavior, to its most costly
     implementer as one task, and later sent three more fixes to that same delegate as a follow-up message, so neither
     the split nor the agent was chosen again. -->
- Choose the split and the agent for every piece of delegated work, including work added to a delegate that is running
	or has returned, from what its contract still leaves open, so that neither the importance of a subject nor a
	delegate's earlier choice selects the agent.
<!-- An executor-xhigh agent that investigated a defect of unknown cause kept receiving follow-up rounds whose content
     was settled and whose tests were named, which the tier questions for executor agents select executor-high for.
     The rule sent fixes to the same executor agent, so its tier was never asked again. -->
- Answer the agent family's tier questions again before sending follow-up work, such as a fix round, a re-review, more
	research or a revised plan, to an existing subagent, so that the follow-up runs on the tier that its own contract or
	brief selects: on that subagent when it has that tier, and on a newly launched agent otherwise.
<!-- A reviewer found a way past one protection nine times during one fix, and each was sent back as another patch,
     although the parent alone knew how many there had been. -->
- Have a parent state in each brief for a case that got past a protection what the protection promises and how often it
	has been got past, have its approach challenged before the first fix, and from the second time delegate a challenged
	redesign instead of another patch, so that one protection is not patched route by route.
<!-- A fix's implementer was told to follow the prescribed approach exactly, and no reviewer had challenged that
     approach. -->
- Have a parent get a plan or design challenged before it accepts it or hands it on, so that a delegate is not told to
	follow an approach that only its author has weighed.
<!-- A redesign that would delete the code under repair was already planned, and three more rounds of patches were sent
     for that code. -->
- Have a parent decide again at each new finding about code that planned work will replace whether to patch it or to
	replace it now, so that no patch is paid for only because an earlier finding was patched.
<!-- Security reviewers of a protection's fixes were asked only whether each fix was sound. -->
- Have every review that judges a protection's soundness also report whether a design needs no such check, so that
	reviews do not only harden the check that they are shown.
<!-- A project review found that a fix's design-level approach should be settled with the user before the fix's
     implementation is delegated, and not left open for the delegate. -->
- Put a fix's open design-level approach, what it does and how it decides, to the user in a few lines before the fix is
	delegated, so that a delegate implements an approach the user has settled and no fix whose approach is open is
	delegated.
<!-- A project review found that agents editing the same numbered records in parallel need distinct IDs reserved in each
     brief. -->
- Give each concurrent delegate that adds records to one numbered series, such as decision, requirement, work-item or
	question IDs, its own reserved IDs, so that their records neither collide nor need renumbering at integration.
<!-- A parent spent most of a long assignment on readiness reviews, inventories, and approval stops between small
     already authorized steps, while the connected deliverable that its acceptance required stayed unbuilt. -->
- Let a delegate carry an authorized assignment through implementation, focused verification, and routine repairs to
	its own gate, with the parent deciding only the open questions the task names and accepting the result only at the
	completed assignment, so delegated time goes to deliverable work rather than to approval stops or to reviews that
	resolve no decision.
- Start a delegate for a reported defect only when the defect is confirmed and its fix fits the project's documented
	intent, so that no clone and long run is spent on a diagnosis that a read-only check finds sooner.
- Leave a delegate's command logs, outputs and results retrievable after a failure, an interruption or a lost report,
	so that a result is not called missing, and a long delegated run redone, only because its report did not arrive.
- Keep a brief and a delegate's setup from running unintended commands, committing under another identity or taking
	another agent's resources.
<!-- Codex runs no hook in a subagent's thread after it compacts the subagent's conversation, and the compaction drops
     the rules that the subagent's start gave it, while it keeps the parent's brief in most compactions. -->
- Have a delegate whose conversation is compacted read its own rules file whole again before it acts, so that it does
	not go on without the rules that the compaction dropped.
- When a parent chooses which CAT agent runs a delegated task, run the task on the agent family whose responsibility
	matches it, and on the harness's catch-all agent only when no CAT agent has the tools that the task needs, so that
	an agent's tool list does not decide who does the work and a catch-all agent does not run work that a CAT agent
	could.
<!-- A coordinator launched about ten CAT implementer agents with a model setting of its own, so each "high" agent ran
     on the costliest model. -->
- Run each CAT agent that a parent launches on the model and reasoning effort that its definition sets, so that a
	setting given at launch does not change the cost of the agent that the parent chose.
- Choose the agent family and tier again at each launch from that launch's task contract, so that a family or tier
	named in a note, plan or handoff, the tier of the agent that this launch replaces or continues, and the difficulty,
	size or importance of the task neither raise nor lower the cost of this task.
<!-- A parent relaunched the stopped agent of a port of about a hundred files on the same highest tier as a single
     job, and chose the tier for no part of it. -->
- Split the task before each launch of a CAT agent, including a relaunch that replaces a stopped agent, into segments
	that a check accepts apart, and choose each segment's family and tier from its own contract, so that the cost of
	each part follows what that part needs, not what the hardest part needs or what an earlier agent ran on.
- Give a parent the tier guidance of the agent family it chooses, and of that family only, when it chooses, so that
	each family's tiers are read at the choice and the tiers of the other families are not.
<!-- A parent had one catch-all agent review a plan and also write and run a script that fixed it, because no reviewer
     can write or run anything; the only thing that kept the review read-only was an instruction not to edit files. -->
- Split a delegated job by what each part must touch, so that a part that must stay read-only runs on an agent that has
	no tool to write or run a command, the harness's catch-all agent never runs a job that mixes the two, and no
	instruction is the only barrier between a review and write access.
- Answer a rate limit on a model by moving down a tier of the same agent family, so that what the agent may touch does
	not change with the model that is available.

## Guidance

When designing, updating, or executing a prompt-driven workflow, first classify every operation as deterministic,
bounded-review, or high-judgment work.

Move deterministic operations into authoritative automation, normally a CLI. The automation owns authoritative-state
capture, derived paths and arguments, validation, generated artifacts, recovery evidence, execution, and
machine-readable diagnostics. Do not leave an agent or human to reproduce those operations.

Delegate bounded-review work to a cheaper model only when its acceptance check is materially cheaper, narrower, or more
reliable than independently performing the delegated work. Give it explicit inputs, a bounded deliverable, and
acceptance evidence. Treat its result as a candidate until the parent accepts it at the completed assignment, as
`delegation/acceptance.md` describes.

When a delegated response must use a specific form, state that form in the task sent to the recipient. Name the
recipient's injected response contract and required form when one exists; otherwise specify every required response
component. Do not redefine that contract's statuses, keys, or terminal meanings in the task. Do not rely on a
parent-only requirement or generic handoff language.

Before delegating, decompose the work into as many independent subtasks as possible and give each subtask its own
subagent. Make each subtask the smallest independent piece whose own work clearly outweighs a subagent's fixed cost:
reading its task contract and required rules, running its gates, and the parent's review and integration of its result.
Without a measured fixed cost, aim for about five minutes of a subagent's work, and do not split a piece further when
its subtasks would spend more time on that fixed cost than on their own work. Size a subtask by its deliverable work: a
production change with its own gate, or an investigation that resolves a named decision. Delegate a subtask whose only
output is an assessment, inventory, or review, including a further review of a result that its delegate or the parent
already checked, only when its result resolves a named decision that selects or changes implementation work, or when it
is the requirements review of an `executor-*` agent's commits that `delegation/acceptance.md` requires. When choosing
which work to delegate next while executing a plan, lazy load `implementation-planning.md`. Each subtask is one
verification-closed behavior cluster: one coherent observable outcome whose production changes and focused tests end in
its own exact gate. Paths that overlap do not make independently testable lifecycle, schema, or quality changes one
cluster. A piece that cannot be split further without losing its own exact gate stays one subtask, however long it
takes. Launch the subtasks that the conflict graph below shows as independent concurrently. When the subtasks are parts
of one list of work items, lazy load `./shard-coverage.md` to check that every item was done exactly once and succeeded.
A subtask that consumes another subtask's output waits for that output, and subtasks whose write sets overlap run in
sequence through one exclusive writer or stay with the higher authority. Do not delegate work when accepting it would
require the parent to rederive its decisions or review work as broadly as implementing it directly.

After a cybersecurity stop, if permissible work is eligible for delegation, use the documented direct subagent launch
operation, if available, to ask a planning subagent for a breakdown of that work. While the stop is unresolved, include
only work that can be completed without the blocked operation or its output. Ask for each subtask's deliverable,
acceptance check, and dependencies. Review the breakdown against applicable restrictions before assigning each eligible
subtask to a different subagent. Wait for an accepted result from each prerequisite subtask before launching its
dependents. If direct launch is unavailable, continue with the permissible work you can do directly.

State the concrete operation, scope, and expected result in each brief. Omit incidental labels and preserve facts
that affect the security decision, including what the subagent may access or change. Keep any still-blocked operation
out of the breakdown and briefs. Never rephrase or delegate restricted work to get it past the safeguard.

When a delegate's work falls under a rule that prescribes a method, such as backward design for evaluating a change or
rules taken from an external source, or design quality for reviewing a design, lazy load that rule before you brief the
delegate and state its requirements in the brief. Do not leave the delegate to choose the method. A delegation that no
method rule governs, such as a mechanical rename, needs nothing added.

Before briefing an implementation task, separate the choices it leaves open, such as an interface, a behavior, a
placement or a wording, from the edits that follow once those choices are made. Settle the choices first, with the
higher-level model or in a task contract that leaves nothing to decide, then delegate the edits as their own tasks; when
those edits are too small to outweigh a subagent's fixed cost, whoever settles the choices makes them. Give each task to
the least costly available agent whose result a build, a test or a check of its diff can accept, and keep with the
higher-level model the high-judgment work listed near the end of this rule.

Delegate the drafting of the governing design or plan text to `planner-*`, in the lowest tier that fits, and apply the
text it returns yourself, because CAT's executor agents may not edit either document. Put a product-policy choice to the
user first: a `planner-*` agent records a ruling and does not make one.
For revisions, give the planner access to the current plan, applicable decisions and verification evidence.
Before applying its proposal, reconcile any changes since that snapshot. Carry forward later decisions and valid
results, and revisit only affected work.

Before you accept a plan or design, ask the user to approve it, record it as decided or hand it to an implementer,
whether a planner or you wrote it, lazy load `implementation-planning.md` and apply its "Challenge Before Accepting"
section.

Before delegating a fix or change whose approach is still open at the design level, that is, what it does or how it
decides, lazy load `request-execution/gap-classification.md` and classify the open choice. Do not delegate it while a
product-policy or material architecture/design choice remains open. Put the approach to the user first, in a few lines:
the approach you propose, each alternative whose consequences differ, and your recommendation, and delegate the fix
after the user answers. Continue independent work meanwhile. Settle a choice that the contract already determines, and
an internal design with no material consequences, yourself, as the paragraph above directs, without asking the user.
When another agent delegated the work to you, report the open approach to that agent instead of asking the user or
choosing.

Triage a reported defect before you delegate its fix. Check the report against the project's documented intent (its
design or specification, where one exists) and the code yourself, or with a read-only CAT reviewer: whether the behavior
contradicts that intent, and whether a fix fits it as it stands. Start an `executor-*` agent only for a confirmed defect
whose fix the documented intent allows. Take a fix that needs a change to that intent to the user first, with options
and a recommendation. An `executor-*` agent that only diagnoses spends a clone and a long run to learn what a read-only
check finds sooner.

Run every delegated task on a CAT agent, and use the harness's catch-all agent only when no CAT agent has the tools the
task needs, naming the missing tool when you do. Choose a CAT agent by the task's responsibility, not by which tools the
agent has. Launch each CAT agent with no model or effort setting of your own, so that the model and reasoning effort its
definition sets apply: a setting given at launch replaces them, and the agent then runs at a different cost than the one
its name states. When a task needs another model or effort, launch the CAT agent whose definition sets it. This governs
CAT's agents only; the harness's catch-all agent and any other agent are launched under the rules that normally govern
them.

Split a job by what each part must touch. Send a part that must stay read-only, such as a review, to a reviewer,
`planner-*` or `research-*` agent, and a part that writes files or runs commands to an `executor-*` agent.

A job that both reviews and fixes is not a task that no CAT agent can do, and the harness's catch-all agent, such as
`general-purpose`, is never the answer to it: its write access reaches the review, and an instruction does not make an
agent that can write read-only. Run the review first and have the reviewer return each fix as exact replacement text
with its file and location, or as the source of a script. Then save and run it yourself, or give the accepted findings
to an `executor-*` agent to write and test the script on a copy. The reviewer's reasoning stays with the fix, and the
executor agent's write access never reaches the review.

When a rate limit stops the model of a tier, launch the next lower tier of the same agent family, such as
`requirements-medium` in place of `requirements-high`, and not an agent of another family or the catch-all agent.

Choose the agent family and its tier again before each launch of a CAT agent, including a launch whose agent a note,
plan or handoff already names. When you write a note, plan or handoff for a task that you will delegate, record what
its contract leaves open, not a family or tier.

Before each launch of a CAT agent, split the task into segments, each of which a test, a script, a gate or a
checklist can accept apart from the others. Count a relaunch that replaces a stopped agent, and follow-up work that
continues an agent's task, as a launch. Choose the family and the tier of each segment from that segment's own
contract, and launch each segment on its own agent. A task that you do not split takes the tier that its hardest
segment needs. A segment that needs the output of another segment starts after you have checked that output. When two
segments would edit the same files at the same time, do not run them at once: run them in sequence or give both to one
agent, and say which you chose. A task that no check accepts in parts, such as one small fix at a known place, is one
segment: launch one agent and give the reason in one sentence.

A tier follows what a segment's contract states and which checks accept the segment. The difficulty, size or
importance of the task, the tier of an agent that this launch replaces or continues, and a tier that a plan names
select nothing; the tier rule of the chosen family gives the tier.

Each family's tiers have their own rule:

- When you choose, relaunch, replace or continue an `executor-*` agent, lazy load `delegation/executor-agents.md`.
- When you choose, relaunch, replace or continue a `requirements-*`, `architecture-*`, `business-*`,
	`deployment-*`, `design-*`, `legal-*`, `performance-*`, `security-*`, `testing-*` or `ux-*` agent, lazy load
	`delegation/reviewer-agents.md`.
- When you choose, relaunch, replace or continue a `planner-*` agent, lazy load `delegation/planner-agents.md`.
- When you choose, relaunch, replace or continue a `research-*` agent, lazy load `delegation/research-agents.md`.

Decompose and choose an agent this way for every piece of delegated work, including more work for a delegate that is
running or has returned: that work is a new task, so split it and choose its agent as for a new launch. This covers
follow-up work, which is a fix round, a re-review, more research or a revised plan. Before you send follow-up work to an
existing subagent, answer the tier questions of its agent family again for the follow-up alone, from the follow-up's own
contract or brief: the subagent's tier and the tier of its earlier work select nothing. If the answer is the subagent's
tier, send the work to that subagent, which still holds the work's context. If it is another tier, stop that subagent
through the harness's stop operation and launch an agent of the tier that the questions give, with the contract or
brief, the commits or the earlier report that it needs, and the follow-up. If the subagent can no longer receive a
message, launch an agent of the tier that the questions give in the same way. A task whose subject is security-sensitive
or important keeps no high-judgment work once its contract settles the decisions that the subject raises; its edits go
to the agent that the contract selects.

A protection is a check meant to refuse, hide or restrict something. Before you delegate a protection's design, or a fix
or follow-up work for a case that got past one, lazy load `requirement-coverage.md`. In the brief for such a case, state
the result that the protection promises and how many times the protection has been got past, counting this case. When
that count is one, have a `security-*` agent challenge the protection's approach before you delegate the fix. When that
count is two or more, do not send another patch: send a planner a design task that lists every route to that result and
redesigns the protection as `requirement-coverage.md` directs, and have a `security-*` agent challenge that design
before anyone writes code.

When you brief a review that judges whether a protection or its fix is sound, such as a security or design review, also
ask whether a design exists that needs no such check.

When planned work, such as a redesign, will replace the code that a new finding is about, decide again at each such
finding, before you delegate a patch for it, whether to patch that code or to do the replacement now. An earlier
decision to patch first does not carry over: the replacement deletes every patch made before it.

Give each subtask its own task contract that carries only what that subtask needs, including a reading list limited to
the files its decisions depend on. Name in each entry the sections, declarations or line ranges that hold those
decisions, rather than a whole document or a section that it must search. Do not send several subtasks one shared
reading list. When a task re-runs work that earlier delegates attempted and their outputs, such as reports, receipts or
results, remain where the new delegate can find them, name in the contract each of those outputs that the new attempt
supersedes and tell the delegate not to read it; put an earlier output that still applies in the reading list instead. A
subtask's gates are its focused checks: the compilation, static analysis and tests that its owned paths affect. The
parent runs the full build once, after integrating the subtasks' results, so that concurrent subtasks neither run it nor
wait for one another's. When you write a brief with a shell here-document, quote its delimiter, as in `<<'EOF'`, so
that the shell does not run backticks or expand `$` in the brief. Give a delegate that owns a resource, such as a slot,
a session or a folder, the identifier of that resource in its brief, and have it use only that identifier, never the
newest resource that it finds. Tell each delegate in its brief that, if its conversation is compacted, it reads its own
rules file whole again before any other action, and that, if it no longer knows that file's path, it says in its report
that it went on without its rules.

For every write-capable delegation, supply a task contract with an exact write allowlist, verification commands,
workspace mode, and acceptance evidence. The contract requires the delegate's completion report to name, for each
outcome it claims, the check that decides it, as a command or a precise observation, that check's result, and where the
check's full output is. The contract states that the report claims only what those checks cover and lists every other
outcome as unverified. The contract also names a persistent evidence directory, separate from the delegate's scratch
and build directories. The delegate writes its command logs, captured outputs and a results file there as it works, so
that its evidence survives a failure, an interruption or a lost report. The delegate's cleanup removes only what it
created to do its work, never that directory or the logs in it, and a cleanup command that deletes a directory must not
match it. The delegate reports its result once, after all its work and cleanup are finished. The contract gives the
delegate authority to complete the implementation, its focused verification, and routine repairs within that scope,
through to its own gate. Require an intermediate parent decision only for an unresolved contract question, authority
boundary, or consequential design choice that the task names. Accept and integrate the result at the completed
assignment boundary; do not insert approval stops between steps the contract already authorizes. Treat the write
allowlist as authority and the verification commands only as observation: compiling or testing a wider dependency
closure does not authorize the delegate to repair it. A diagnostic whose owning path is outside the allowlist is an
out-of-scope dependency to report, not work to absorb.

When a delegate reports completion, and before you accept, reject or integrate its result, lazy load
`delegation/acceptance.md`.

When a high-judgment reviewer prepares a task for an `executor-*` agent to carry out mechanically, require its returned
plan amendment to make the task decision-free: exact API/schema and failure semantics, factory and registration points,
static-analysis-safe test names or one explicit narrow exception, literal verification commands and expected results,
predecessor snapshot, and integration boundary. Reject a handoff that leaves that agent to choose a behavior, fixture,
schema, responsible component, or verification interpretation. Advice or a list of alternatives is not an executable
handoff.

Use the task message for any new assignment instructions. For a task contract or accepted amendment already recorded,
send the path and identify the governing section. Verify that the delegate can read it. Do not copy an encrypted,
encoded, captured, or otherwise opaque transport payload into a delegation. Before editing, the delegate must validate that it can identify the
objective, write allowlist, workspace mode, and verification commands. When the recipient has an injected terminal
response contract, the task names that contract and the delegate preserves its required outer form; the task must not
add a plaintext prefix or another incompatible response format. Otherwise the delegate returns one machine-readable
report whose `task_contract` field is `acknowledged` or `unreadable`. An unreadable contract authorizes no edits and
requires the parent to correct the delivery before retrying.

Before a parent chooses recovery or reports a delegated operation as blocked, it records the launch invocation and the
delegate's terminal receipt, then classifies the observed result against the recipient's response contract. A
contract-defined plan-ambiguity result goes to the workflow's declared high-judgment plan authority, which must update
the authoritative plan and its acceptance evidence before a fresh execution attempt. An unreadable contract, malformed
delivery, absent launch invocation, or missing terminal receipt is a parent delivery failure: repair or resend the
handoff and obtain a new receipt. Handle a completed execution failure at the boundary its evidence identifies as
responsible. Do not present a parent delivery failure as delegate, plan, or external-prerequisite evidence, and do not
use it to justify a goal-level blocked state. When a delegated operation's failure is reported as blocked, lazy load
`./intermediate-vs-terminal-goals/blocked-status.md` for the evidence that a repeated failure and an external
prerequisite require.

Before every delegation-related tool call, select the operation from the requested action. Establish its state from
the current tool contract and, when waiting, that operation's successful creation receipt. Classify the selected
operation as: `ready-to-launch` (a documented direct top-level spawn operation is exposed),
`delegate-running` (a successful launch returned that delegate's identity), `exec-running` (an `exec` result explicitly
returned its cell identifier), and `launch-not-invocable` (the current top-level interface exposes no direct launch
operation). A subagent launch is performed only by the documented direct top-level spawn operation from
`ready-to-launch`. Waiting for a delegate is performed only by its collaboration wait operation from
`delegate-running`. Waiting for an `exec` operation is performed only with the exact cell identifier returned by that
same live `exec` result. Never use `exec`, an `exec`-wait operation, an invented cell identifier, or a nested-script
tool catalog as a launch fallback; those actions neither launch nor diagnose a delegate. An error from another
operation does not establish launch failure: correct the selected operation and obtain its own invocation receipt.

While a live delegate runs, lazy load `external-waits.md` and wait on the delegate's wait operation until it returns.
A wait operation that times out before the delegate returns does not establish failure or authorize a restart;
wait on the same delegate again.

After the task contract is ready and the state is `ready-to-launch`, make the documented direct spawn call as the next
delegation action. Do not make a placeholder, probing, or preparatory call in place of that transition. A result that
did not invoke the documented direct spawn leaves launch unattempted: it is neither a retry nor evidence for a launch
failure, wait, recovery, status report, or blocked decision. This does not prohibit a task-required preflight that
establishes the task contract; once that preflight has established `ready-to-launch`, the next delegation action is
the direct spawn call.

When a delegation is required, inspect the direct top-level contract first and classify that launch operation. A catalog
visible inside an `exec`/script sandbox is scoped only to that sandbox and cannot select or rule out a top-level
operation. If direct spawn returns an invocation error, retain that call and its error as a parent delivery failure,
return to `ready-to-launch`, and repair or resend the handoff. If no direct launch operation is exposed, enter
`launch-not-invocable` and report only that fact for the current turn. Neither state is delegate, plan, or external-
prerequisite evidence, and neither authorizes a goal-level blocked state.

Derive a write allowlist from the complete change closure before launching the delegate. For an API, schema, or
systematic migration, inventory the changed declarations, their current implementers and callers, required removals,
and focused tests; include every path required by the selected verification-closed cluster, or split the cluster at a
real integration boundary. Do not infer a narrow allowlist from the first named type when the contract requires its
implementations or callers to change.

Run a write-capable delegate in its own isolated worktree, created from an immutable shared snapshot, whenever another
delegate or the parent works in the same project while it runs. An isolated worktree has its own working files and its
own repository state: named references such as branches and tags, configuration, hooks, and set-aside changes such as
a stash. It shares none of that state with the parent's repository or with another delegate's, so a command that the
delegate runs there cannot change a reference, setting, hook, or set-aside change that another writer depends on.
Create it as a separate repository from the repository that holds the snapshot's objects, with an object store that
reads those objects without copying them when the version-control tool supports that, and check out the snapshot. Such
a worktree works only while the source keeps those objects and the delegate can read them: use it only until the
delegate's result is integrated, and until then do not prune the source's objects or run an aggressive garbage
collection on it. Give the delegate an independent copy of the repository instead when its worktree must outlive that
period or the delegate cannot read the source's object store. For example, in Git a `git worktree` of the parent's
repository shares its references, configuration, hooks, and stash, so it is not isolated; `git clone --shared <source>
<worktree root>` followed by a checkout of the snapshot commit is, and a clone without `--shared` is an independent
copy. Set a clone's `user.name` and `user.email` to the source repository's before the delegate commits, so that its
commits carry the repository's identity. When the source repository resolves no identity, follow the missing-identity
handling in `git-identity.md`. The isolated worktree changes only where the delegate works: its result
still reaches the parent through the integration that `delegation/acceptance.md` describes.

A build or test run writes to its working tree too, for example when a clean step deletes compiled output and
archives, so a delegate that only builds or tests counts as write-capable here. When you delegate two or more pieces of
work that will build, test, or edit files in the same working tree at the same time, give each its own isolated
worktree and bring each one's commits back through that integration; otherwise run them one after another. A failure
that comes from another agent's concurrent build or edits in the same working tree, such as a missing class or archive
or a half-edited file, is not a defect of the change under test: do not change the work or reject a delegate's result
for it, and rerun the check once no other agent builds or edits in that tree.

Include each worktree root and snapshot identity in its task contract. Build a scheduling conflict graph from both write
sets and verification dependencies; file-disjoint tasks are not independent when either task's verification consumes
the other's changing output. If the actor responsible for workspace integration cannot create and later integrate
isolated results, use one exclusive writer in the shared worktree instead of improvising temporary indexes, worktrees,
commits, or merge commands in prompt prose.

Treat the records of one numbered series, such as decision, requirement, work-item or question IDs, as a shared write set
even when the delegates edit different files. Before launching two or more concurrent delegates that may add such
records, reserve distinct IDs for each, as a list or range in its brief, and record the reservation where the parent
integrates. A delegate uses only its reserved IDs, never the next free number that it finds, and reports when its
reservation runs out instead of taking another.

Use a readiness review only for upcoming clusters whose contracts still contain a genuine gap: a behavior, interface,
responsible component, or verification that the plan has not decided. Never place one in front of a cluster whose
contract is already decision-free; launch that cluster. When several upcoming clusters have such gaps, map them in one
review before their implementation begins. Split every discovered missing prerequisite into its own
verification-closed cluster with a named responsible component, then run only graph-independent clusters in parallel.
This reduces rediscovery and handoff latency without allowing a consumer to start before its producer's accepted
snapshot exists.

Maintain a rolling readiness window rather than reviewing one blocked cluster at a time. Before an accepted cluster
unblocks a sequential successor, the parent maps the next eligible dependency frontier: each cluster's exact write set,
accepted-snapshot inputs, focused gate, static-analysis scope, and integration consumer. The high-judgment reviewer
resolves only genuine contract gaps for clusters in that window that are not yet mechanical, and returns one
decision-free amendment plus a conflict graph. Launch every graph-independent write cluster concurrently only in the
isolated worktrees that graph assigns; retain one exclusive writer for every shared-worktree chain. Do not delay an
already mechanical eligible cluster for an unrelated review, and do not launch a consumer until every producer edge has
its accepted receipt.

Make quality closure part of the producer cluster, not a later repair queue. Before a parent accepts or hands off a
cluster, run the checks the project configures for its owned paths, when it has any. Run configured compilation and
static-analysis checks as soon as those paths exist, then any configured focused behavior gate. An owned compiler or
static-analysis finding with a plan-determined repair is follow-up work with the same allowlist: answer the tier
questions of `executor-*` agents again for the repair alone and send it as the follow-up paragraph above directs; the
finding alone is not an escalation to ${CAT_RULE_STRONGEST_IMPLEMENTER} or a reason for a new repair agent. Record known
unrelated module-wide quality failures as an environmental baseline and use the exact owned-path gates while developing;
run broad quality gates only at the plan's declared integration boundaries.

Start a dependent delegation only from the resulting integrated snapshot.

Keep high-judgment work with the higher-level model: semantic design, intent, topic boundaries, earliest complete
placement, conflict resolution, security-sensitive decisions, and any result whose verification would require redoing
the same analysis.

When a cheaper agent is available and delegation satisfies these conditions, use it; otherwise continue directly.
