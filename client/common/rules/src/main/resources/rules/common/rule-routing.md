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
- Route the writing of a script or command of which any step polls, sleeps, waits or starts a background process, and
	an edit that adds or changes such a step, to the rule for waiting before the agent writes it, because an agent that
	writes such a step classifies its action as writing code and does not read the index for waiting, because an agent
	that sleeps in a one-off command before it asks again does not regard that command as one to write, and because an
	agent that learns of the wait only from the project's files, for a script with another main purpose, otherwise writes
	its own loop. An edit that changes only other lines of such a script decides nothing about waiting and does not load
	the rule.
- Route the taking in of another agent's work to the acceptance guidance as soon as a request or a message reports that
	work, because an agent that regards taking it in as a Git action reads no index that leads to the guidance.
- Route the adoption of rules from another source to the design rules before a candidate is opened, because an agent
	passes over it inside the longer trigger for changes and briefs a reviewer without the method.
- Name source code as a kind that a request to change it already has, and give it the first class entry, because an
	agent that starts by exploring the project goes from what it finds to an edit, or to a question, without naming the
	kind of its next action.
- Route the start of a background command to the rule for background commands, because an agent that has started one
	does not open the rule when it hands back.

## Guidance

When a request or a message tells you that an agent other than you, such as a subagent or an agent that the user
started, has finished work, or gives you its report, patch, commits or branch, and you are to accept, integrate or
continue from that work, lazy load `../include/common/delegation/acceptance.md` as your next action, before you run any
command or open any file, even one that only shows you the state of the project. A task that only reviews or researches
that work does not meet this condition.
<!-- eager: conversation-state -->

When a request asks you to start a command in the background, such as a server or a watch, lazy load
`../include/common/background-commands.md` before you run any command or open any file of the project. Before you start
any other command in the background, before you start a command that may take longer than the shell tool's default time
limit, when the harness moves a running command into the background, before you hand back your result or send your
final reply while a command you started through a shell tool may still be running, before stopping a background task,
and when a notice says that a background command, a monitor or a subagent did not finish before the previous session
ended, lazy load `../include/common/background-commands.md`. Also apply this route when a restart, crash or sleep
interrupted such work without a notice.
<!-- eager: conversation-state -->

When the user reports that you or another agent ignored or misapplied a rule or instruction, or asks why that happened,
lazy load `../include/common/failure-prevention.md` before you explain it, read a record of it or propose a fix.
<!-- eager: conversation-state -->

When the user asks why something still fails, or why a fix, change or update did not work or had no effect, lazy load
`../include/common/distinguishing-causes.md` before you investigate or answer.
<!-- eager: conversation-state -->

When a summary of this conversation or another agent hands you the investigation of a build or test that fails or hangs
in CI or on another machine, lazy load `../include/common/ci-debugging.md` before you continue it, except where the
build and CI routing index excludes it: an infrastructure failure, or the first occurrence of a job killed abruptly or a
lost runner.
<!-- eager: conversation-state -->

Before choosing a task route, classify the requested action rather than matching a word. When the task only corrects,
documents, renames, or repeats existing text while preserving its meaning, choose only routes that govern editing that
text; do not read a subject-matter rule because the text contains its terminology. For example, correcting a term in a
document does not ask the reader to implement, select, validate, or otherwise decide anything about that term. A word
in quoted text, an example, a filename, or existing material is not a request to make the decision a route governs.
When the task does ask for that decision, choose the route from the decision itself.

When a task requests parsing, serializing, validating, or otherwise implementing a named standardized format or another
externally defined capability, choose its complete initial route from the stated task contract before any project
inspection, candidate search, probe, or implementation: read `../include/common/prefer-reuse.md` and complete the route
that it gives for that contract. This trigger includes a standard-format parser or serializer, protocol handling,
cryptography, scheduling, and decimal arithmetic. When the trigger is false, this read does not apply.
<!-- eager: conversation-state -->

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

Before writing a script or command in which any step polls, sleeps, waits or starts a background process, such as a
loop that sleeps until a file appears or a server answers, and before an edit that adds or changes such a step, lazy
load `../include/common/external-waits.md`. A command that you write to run only once counts, such as
`sleep 30; sh status.sh` to ask again for a result that was not ready. This holds even when the main purpose of the
script or command is something else, and when only the project's files show that it must wait. An edit that changes
only other lines of such a script does not need it.
<!-- eager: literal-command -->

When you need information this conversation held before compaction and no longer shows, such as the content of an item
that a summary only names, lazy load `../include/common/lost-context.md` before asking the user about it or whether to
look it up, guessing or reporting it as unknown.
<!-- eager: conversation-state -->

Before running a command that starts model sessions or calls a model, such as a live prompt test, an evaluation or a
replay, however few and even when the user asked for that very run, and before asking the user to approve, starting,
or handing to another agent, other work that makes many model calls, spends money or consumes paid usage or shared
capacity, lazy load `../include/common/cost-estimates.md`.
<!-- eager: conversation-state -->

When a trigger applies, reuse the full rule or index if it is still available in your context and current. Otherwise
lazy load it. After compaction or handoff, a record that someone read a rule does not supply its guidance. Recheck
conditions against the current action, paths and state even when reusing text. If two routes require the same
prerequisite, one current copy suffices.

Outside the externally defined-capability route above, before selecting or changing a component, API, storage mapping,
or configuration that transforms input, successfully read `../include/common/preserve-required-distinctions.md` when
the contract requires an operation to make different decisions for two representations that the transformation could
collapse. This includes treating an absent configuration field differently from an explicit value, preserving identifier
case, and distinguishing an omitted timestamp offset from an explicit one. Do not load this rule when the contract
expressly permits the forms to be treated alike.
<!-- eager: conversation-state -->

When defining, changing, or auditing terminology used for a shared concept across source code, configuration,
documentation, commands, or rules, lazy load `../include/common/consistent-terminology.md`. This includes naming a
shared concept while designing a format, interface, workflow, or proposal, and noticing during any other work that two
terms may denote one shared concept.
<!-- eager: conversation-state -->

Before writing or editing a reader-facing update whose new evidence requires an actor to correct, narrow, or otherwise
change an action, read `../include/common/write-clearly/unexpected-result.md`.
<!-- eager: reply -->

This includes a failed test, review, or observed result that requires a corrective action even when the task never
states an earlier plan. Do this after the task gives the update's facts and before drafting it. This is the complete
route for that update, apart from `../include/common/write-clearly/replies.md`, which every response and report follows:
do not add a general reporting or failure-analysis rule merely because the update names a failure. Add a
failure-analysis route only when the task also asks to investigate its cause, determine why it occurred, or design its
prevention. Do not replace it with the general Clear Writing routes below.
<!-- eager: reply -->

Before writing or editing a prompt or rule file, another document, a source comment or Javadoc, command help text, or an
error message whose new evidence does not change the action the author planned to take, read
`../include/common/write-clearly.md` after the task gives the reader-facing content and before drafting it. Before
naming a new concept in any text, including a response, read `../include/common/write-clearly/naming.md`. When you are
not the main agent, read `../include/common/write-clearly/replies.md` before writing a response or a report. When the
text explains a cause, a diagnosis, a behavior that its reader would not predict, or what
places a case inside a category, threshold, or decision setting, or states an instruction that depends on two inputs or
states being different, also read `../include/common/write-clearly/explanations.md` and
`../include/common/write-clearly/change-claims.md`. Before writing text that asks a reader to choose among alternatives,
including a question to the user, a report to a delegating agent or a document, read
`../include/common/write-clearly/questions.md`. Do not load these routes merely because a task mentions prose that the
reader will not receive.
<!-- eager: reply -->

Before telling the user that you are working on, investigating or about to do a piece of work, including in a reply
to a goal check-in or a status request, lazy load `../include/common/supervising-long-work.md`.
<!-- eager: reply -->

Before writing or reviewing labels for user-facing dates, estimates, metrics, or statuses, lazy load
`../include/common/write-clearly/value-labels.md`. Before writing or reviewing two or more names, labels, headings or
terms that a reader will see together or that name members of one category, in any text, interface or code, such as
scenarios, stages, levels, options, columns, flags or identifiers, lazy load
`../include/common/write-clearly/related-terms.md`.
<!-- eager: reply -->

Before proposing, choosing or reviewing a number that sets how much evidence a check collects or how large a problem it
can miss, such as a sample size, a trial count, an audit count, a tolerance, a detection rate or a confidence level,
lazy load `../include/common/evidence-size.md`.
<!-- eager: conversation-state -->

When a request asks you to adopt, copy, port, or bring over rules, guidelines, or prompt text from another project or an
external source, lazy load `../include/common/backward-design.md`, then `../include/common/design-quality.md`, then
`../include/common/write-clearly/change-claims.md` before you open a candidate or brief an agent to evaluate one.
<!-- eager: backward-design -->

Before recommending, designing, implementing, or reviewing a change to code, configuration, a prompt, a workflow, or a
plan, including recommending or adopting a rule, guideline, or prompt text taken from an external source, even when the
user only asks whether to adopt it, lazy load `../include/common/backward-design.md`, then
`../include/common/design-quality.md`, then `../include/common/write-clearly/change-claims.md`. A local rename,
formatting edit, or other mechanical change that preserves the existing design does not need them.
<!-- eager: backward-design -->

When a model evaluator is one of the tools available for a check, lazy load `../include/common/prompt-vs-cli.md` before
you make the check, whichever tool you prefer. Before designing, implementing, reviewing, or auditing a workflow that
assigns operations to a model, lazy load `../include/common/prompt-vs-cli.md`.
<!-- eager: conversation-state -->

When asked to apply a convention, policy, standard, migration, or systematic correction across existing artifacts, or
when the user reports a recurring or representative violation of an established requirement, lazy load
`../include/common/requirement-coverage.md`.
<!-- eager: conversation-state -->

Before counting a conclusion drawn from two or more separate runs, such as a resumed run compared with the run it
resumed, timings before and after a change, or the results of two prompt or configuration variants, including an
ad-hoc comparison that is neither test nor build evidence, lazy load `../include/common/run-comparisons.md`.
<!-- eager: conversation-state -->

When writing or changing code, comments, tests, commit messages or shipped text while a planning document that the
project does not ship describes the work, lazy load `../include/common/planning-references.md`.
<!-- eager: conversation-state -->

When a repeated value represents one shared concept, or when writing a literal that is a directory segment, persisted
filename prefix, configuration key, or generated artifact name, lazy load `../include/common/constants.md`.
<!-- eager: conversation-state -->

Before selecting or reporting a command or a CI run as evidence that a project's build or tests pass, lazy load
`../include/common/build-verification.md`.
<!-- eager: reply -->

Before preparing, starting, dispatching or requesting, or handing to an agent, a build, test suite, workflow run, live
check, end-to-end run or probe whose setup or execution takes many minutes or draws on shared capacity, such as the
runners of a hosted workflow, before pushing integrated work that needs a slow or queued hosted run, before publishing a
new build while such a run uses the current one, when a change lands while such a run that you started is in progress,
and when a job of such a run that you started has failed while other jobs of it are queued or running, lazy load
`../include/common/expensive-verification-runs.md`.
<!-- eager: conversation-state -->

Before invoking an operation that can modify multiple artifacts or whose actual write set is unproven, lazy load
`../include/common/failure-prevention.md`.
<!-- eager: conversation-state -->

Before attempting an operation whose effects or required access may cross an applicable safety or authorization
boundary, assembling a harness or provider request directly, or changing how CAT constructs such a request, lazy
load `../include/common/terminal-turn-errors.md`. Also lazy load it when a safeguard stops an operation or the
available turn record shows a non-retryable policy or invalid-request error.
<!-- eager: conversation-state -->

When applying a skill would cause you to ask for permission or confirmation, pause, leave requested work unfinished, or
diverge from the user's intent, lazy load `../include/common/skill-interruption-reporting.md` before taking that action.
<!-- eager: conversation-state -->

When you are asked to start, or decide to start, runs that take their input from a file that another session wrote for
them, such as trials on a file of trial records, lazy load `../include/common/agent-handoffs.md` before you inspect the
project or start the first run. Before sending information to another agent, when you receive the path of an artifact
that another agent wrote and that is too large to read in one tool output, before designing, updating, or executing a
workflow that delivers data to another step, program, or model, or before defining the format of a structured input that
a model reads or of a structured output that a model writes, lazy load `../include/common/agent-handoffs.md`.
<!-- eager: conversation-state -->

When you create or receive a temporary file or directory, clone, worktree, or branch for your own work, and while you
hold one: after you merge a clone's or worktree's changes, when a step or work item finishes, when you abandon work, and
before you hand back your result or send your final reply, lazy load
`../include/common/temporary-resources/agent-cleanup.md`.
<!-- eager: conversation-state -->

Before staging or committing files, or listing the untracked or modified files that a commit or release will include or
leave out, in a report or a question to the user, lazy load `../include/common/sandbox-placeholders.md`.
<!-- eager: reply -->

Before saving a memory, or when a user's ruling, correction, preference, convention or a lesson would change how agents
work from now on, lazy load `../include/common/persistent-guidance-placement.md`.
<!-- eager: conversation-state -->

Before writing a time or date in a response, report, or other text for the user, or in a file, command, data format,
log, identifier, or commit message, including a timestamp that a tool, log, API, or command returned, lazy load
`../include/common/user-timezone.md`.
<!-- eager: reply -->

When starting, waiting for, or resuming an external command that can outlast one tool result, a harness, or a tool
session, or when defining or changing a resumable workflow's controller or its status or recovery operation, lazy load
`../include/common/execution-lifecycle.md`.
<!-- eager: conversation-state -->

Before running a command that prints another process's command line, such as `ps -ef`, `ps -o args`, `pgrep -a`, or a
read of `/proc/<pid>/cmdline`, or before stopping, restarting or replacing a process, lazy load
`../include/common/process-command-lines.md`.
<!-- eager: literal-command -->

Before copying, moving, linking, or writing a credential file, such as a token, a key, `auth.json`, or
`.credentials.json`, to another location, or printing an environment value or a file that may hold a credential, such as
with `env`, `printenv`, or `cat` of a settings file, lazy load `../include/common/credential-copies.md`.
<!-- eager: literal-command -->

When writing a shell command that may need approval or a sandbox exception, or that an approval reviewer agent may
judge before it runs, such as Claude Code's auto mode classifier or Codex's automatic approval reviewer, and when a Bash
command run in the sandbox fails with a sandbox start error such as `bwrap: Can't get type of source`, lazy load
`../include/common/auto-approval.md`.
<!-- eager: literal-command -->

When telling the user to run a command in their own terminal or in any other shell outside this session's tool shell,
whether in a reply, a document, a skill, or a rule, lazy load `../include/common/user-run-commands.md`.
<!-- eager: reply -->

When a recommendation, procedure, or workflow relies on an input, authority, handoff, or deferred action; before running
a search across a directory tree, or a command that prints files or records whose size you have not established, such as
generated, minified, or dependency data; when claiming that a tool, skill, subagent, command, test, or investigation has
run or is unavailable, or when a response, report or other reader-facing text reports a tool, skill, subagent, command,
test, or investigation as completed, failed, or unavailable (a task-supplied result is still a reported claim); before
stating to the user as fact that a file exists or that an account, plan or product feature is available; before stating
or acting on what a file or other artifact that the user named holds or is, such as its content, format, type or
validity, or setting aside the user's explicit answer about it; before recommending that a rule, guideline, or prompt
text be adopted, added, or created, or reporting one as not covered; and before drafting an answer to a user question
whose relevant research, authoritative source, or supported probe remains inconclusive, lazy load
`../include/common/check-assumptions.md`. Lazy load it also before directly operating on a
named artifact whose exact target the task, a route or an inventory does not establish, and before accepting a stated
cause or an actor's claim about its own limits, actions or status.
<!-- eager: reply -->

### Routes by the Kind of Your Next Action

Every other focused rule is reached through the index for the kind of your next action. To choose, name the next
action's kind before each action; the first time a kind arises in this conversation, read its index before the action;
one action can be several kinds, and an action that spans kinds reads the index of each. Apply every route of an index
whose condition holds. Writing text for the user is not a kind: its routes are above.

- Source code, a script or configuration, test code included, that you are asked to write, change, fix or patch, or
	that you create, edit, move, remove, design, review, audit or recommend a change to: read
	`../include/common/rule-routing/code.md`, `../include/common/rule-routing/interfaces.md` and
	`../include/common/rule-routing/values.md` before you run any command or open any file of the project for it. Read
	them for a one-line change too, and also when you might end up asking a question instead of editing. They only name
	rules: once you have seen the project's files, read every rule whose condition in them holds before you edit a file
	or ask that question.
- When a request asks you to write, rewrite, change or review a prompt or rule file, such as a file in a `rules`
	folder, a routing entry, a skill, an agent definition or a command: read
	`../include/common/rule-routing/prompts.md` before you run any command or open any file of the project for it,
	also when you might only give the new text or ask a question. When creating, editing, moving or removing a file,
	use every index that matches its path and purpose. When designing, recommending, reviewing or auditing, even
	without an edit, use the file kinds below for the artifacts involved. For a proposed interface, component or
	feature, use the interface index even before a file exists.
	- a test or fixture: `../include/common/rule-routing/tests.md`, besides the indexes for source code when it is code;
	- a build or CI file: `../include/common/rule-routing/builds.md`, besides the indexes for configuration;
	- a prompt or rule file, code that supplies or removes prompt instructions or their prerequisites,
		a tool enforcing a workflow requirement, or an artifact with declared goals or contracts:
		`../include/common/rule-routing/prompts.md`;
	- a document, a source or documentation comment, command help text or release notes, a plan or design document
		included: `../include/common/rule-routing/documentation.md`.
- Writing, changing or running a test or its fixture, such as when asked to add a test for a method and run it: read
	`../include/common/rule-routing/tests.md`, besides the indexes for the other file kinds when you write a file.
- Running a build, a test or test suite, a CI or hosted workflow run, a publishing run or a probe: read
	`../include/common/rule-routing/builds.md`.
- Delegating or continuing work: moving work to another agent, session or later time, such as delegating to or
	messaging an agent, starting a session, planning work for agents, running work units in parallel or in sequence,
	waiting for or resuming work, installing, updating or uninstalling CAT or a plugin, checking for a newer CAT release,
	creating, using or handing off temporary files or directories, or creating a clone, worktree or branch: read
	`../include/common/rule-routing/workflows.md`. Ending your turn is not this kind.
- Git and publishing: choosing a commit or file history, creating or amending a commit or its message, staging files,
	merging, rebasing or squashing commits, rewriting history, writing commands that change Git's identity, setting
	Git's identity, or pushing, tagging or publishing: read `../include/common/rule-routing/git.md`.
- Using a CAT procedure: when the user asks for CAT help, this session's sandbox status or write access, to optimize or
	certify a prompt, anything about an optimization campaign, such as stopping it or changing its proposal or contract,
	a code-flow review of a change, to challenge, question or trim a plan or confirm which features it needs, or a shell
	or Upterm session on a CI runner: read `../include/common/rule-routing/cat-procedures.md` before you reply or act,
	even to ask for a detail.
- Handling a failure: when a failure, warning, finding, refusal, apparent limitation, scope violation, misapplied
	instruction, rejected output or skipped gate arises or is reported, including a gate that was substituted or
	weakened, or when the user asks why an agent did not follow a rule, read
	`../include/common/rule-routing/failures.md` before you act on it. For a failed build, test or CI run,
	also read `../include/common/rule-routing/builds.md`.
