---
agents: ["main", "subagents"]
---
# CAT Rule Routing

## Design Goals

- Route a design, implementation, or review decision to the foundational Design Quality and Backward Design guidance,
	and each specialized decision to its focused rule, before the reader makes it, without loading that guidance into
	sessions that make no such decision.
- Choose a route from the decision that a task asks for, not from a word that the task contains, so that correcting,
	renaming, or repeating existing text does not load the subject-matter rules of the terms in that text.
- Route a task that implements a named standardized format or another externally defined capability to its reuse
	guidance, from the stated task contract, before any project inspection, candidate search, probe, or implementation.
- Route an input-preservation decision from the stated contract before project inspection or candidate selection can
	commit to a transformation that might discard the needed distinction.
- Make each required route read complete before the task action it governs and before any task-specific commentary,
	without prescribing how the file is read.
- Reuse each current rule while its full guidance remains available to the acting agent, across turns and routes.
	Reconsider its conditions as the task changes so a later action still gets its companions before use.
- Ensure every agent resolves task-determined companion guidance before accessing the artifact or performing the
	operation that guidance governs, rather than treating an initial routing-index read as complete.
- Keep always loaded only the routes whose decision no single action shows, such as a reply, a state of the
	conversation or a literal command, and reach every other focused rule through the area index for the kind of the
	agent's next action. A class entry names only kinds of action, each route's trigger is written only in the area
	indexes of its kinds, and every route is reachable from a class entry or directly.
- Route process arguments, process control and credential handling to their focused rules before the agent exposes
	a value, moves a credential or interrupts a process.

## Guidance

Before choosing a task route, classify the requested action rather than matching a word. When the task only corrects,
documents, renames, or repeats existing text while preserving its meaning, choose only routes that govern editing that
text; do not read a subject-matter rule because the text contains its terminology. For example, correcting a term in a
document does not ask the reader to implement, select, validate, or otherwise decide anything about that term. A word
in quoted text, an example, a filename, or existing material is not a request to make the decision a route governs.
When the task does ask for that decision, choose the route from the decision itself.

{{route: eager-prefer-reuse}}

Treat every required read in this routing file, or in an area index that it routes to, as one route action: after
choosing its condition, complete all of its reads in the stated order before any other task action. When a selected
routing rule, including one loaded this way, contains conditional lazy-load directives, evaluate each directive against
the task's declared artifact paths and operations before accessing an artifact or performing an operation the directive
governs. Load every matching companion, then repeat this evaluation for each newly loaded rule until no task-determined
directive remains. Record the selected path or operation, the directive, and each successful read. A successful first
read or index read is neither a completed route nor authority to discover its remainder, and it does not authorize the
governed access while an applicable companion remains unread; do not use it to infer, search for, or try another
filename. Use the filenames in the route as literal route targets. Do not load a companion whose condition is absent
merely because its parent index was selected. If any required read fails, stop and report the routing failure instead
of inspecting the project, performing the governed access or operation, or choosing an alternative. The route, rather
than the task's source language, topic, or a remembered rule label, selects the required files.

A task-specific response that states an intended inspection, plan, implementation, test, or conclusion is task-bearing
for this route. Before the required reads, do not announce such work; either perform the required reads first or give no
task-specific commentary. A generic progress acknowledgement that does not name or commit to a task action is allowed.

{{route: eager-lost-context}}

{{route: eager-cost-estimates}}

When a trigger applies, reuse the full rule or index if it is still available in your context and current. Otherwise
lazy load it. After compaction or handoff, a record that someone read a rule does not supply its guidance. Recheck
conditions against the current action, paths and state even when reusing text. If two routes require the same
prerequisite, one current copy suffices.

{{route: eager-preserve-required-distinctions}}

{{route: eager-consistent-terminology}}

{{route: eager-unexpected-result}}

{{route: eager-unexpected-result-replies}}

{{route: eager-write-clearly}}

{{route: eager-value-labels-related-terms}}

{{route: eager-evidence-size}}

{{route: eager-backward-design}}

{{route: eager-prompt-vs-cli}}

{{route: eager-requirement-coverage}}

{{route: eager-run-comparisons}}

{{route: eager-performance-changes}}

{{route: eager-planning-references}}

{{route: eager-constants}}

{{route: eager-constructor-parameters}}

{{route: eager-build-verification}}

{{route: eager-expensive-verification-runs}}

{{route: eager-failure-prevention}}

{{route: eager-diagnostic-suppression}}

{{route: eager-terminal-turn-errors}}

{{route: eager-skill-interruption-reporting}}

{{route: eager-agent-handoffs}}

{{route: eager-agent-cleanup}}

{{route: eager-background-commands}}

{{route: eager-sandbox-placeholders}}

{{route: eager-persistent-guidance-placement}}

{{route: eager-user-timezone}}

{{route: eager-execution-lifecycle}}

{{route: eager-process-command-lines}}

{{route: eager-credential-copies}}

{{route: eager-auto-approval}}

{{route: eager-user-run-commands}}

{{route: eager-check-assumptions}}

### Routes by the Kind of Your Next Action

Every other focused rule is reached through the index for the kind of your next action. To choose, name the next
action's kind before each action; the first time a kind arises in this conversation, read its index before the action;
one action can be several kinds, and an action that spans kinds reads the index of each. Apply every route of an index
whose condition holds. Writing text for the user is not a kind: its routes are above.

- When designing, recommending, reviewing or auditing, even without an edit, use the file kinds below for the
	artifacts involved. For a proposed interface, component or feature, use the interface index even before a file
	exists.
- When creating, editing, moving or removing a file, use every index that matches its path and purpose.
	- source code, a script or configuration, test code included: `../include/common/rule-routing/code.md`,
		`../include/common/rule-routing/interfaces.md` and `../include/common/rule-routing/values.md`;
	- a test or fixture: `../include/common/rule-routing/tests.md`, besides the indexes for source code when it is code;
	- a build or CI file: `../include/common/rule-routing/builds.md`, besides the indexes for configuration;
	- a prompt or rule file that CAT ships, code that supplies or removes prompt instructions or their prerequisites,
		a tool enforcing a workflow requirement, or an artifact with declared goals or contracts:
		`../include/common/rule-routing/prompts.md`;
	- a document, a source or documentation comment, command help text or release notes, a plan or design document
		included: `../include/common/rule-routing/documentation.md`.
- Running a build, a test or test suite, a CI or hosted workflow run, a publishing run or a probe: read
	`../include/common/rule-routing/builds.md`.
- Delegating or continuing work: moving work to another agent, session or later time, such as delegating to or
	messaging an agent, starting a session, planning work for agents, running work units in parallel or in sequence,
	waiting for or resuming work, installing, updating or uninstalling CAT or a plugin, creating, using or handing off
	temporary files or directories, or creating a clone, worktree or branch: read
	`../include/common/rule-routing/workflows.md`. Ending your turn is not this kind.
- Git and publishing: choosing a commit or file history, creating or amending a commit or its message, staging files,
	writing commands that change Git's identity, setting Git's identity, or pushing, tagging or publishing: read
	`../include/common/rule-routing/git.md`.
- Handling a failure: when a failure, warning, finding, refusal, apparent limitation, scope violation, misapplied
	instruction, rejected output or skipped gate arises or is reported, including a gate that was substituted or
	weakened, read `../include/common/rule-routing/failures.md` before you act on it. For a failed build, test or CI run,
	also read `../include/common/rule-routing/builds.md`.
