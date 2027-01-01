---
agents: ["main", "subagents"]
---
# CAT Rule Routing

## Design Goals

- Hold only the areas and how to use them. Each area names one area index, and every route is written once, with its
	trigger, in an area index.
- Let the agent pick an area from what it is about to do or what just happened, before the action that a rule governs.
	Name an event in the area's entry when agents otherwise miss it, such as work handed over by another agent, a script
	that waits, or a background command.
- Choose a route from the decision that a task asks for, not from a word that the task contains.
- Complete each required read before the task action it governs and before any task-specific commentary, without
	delaying the update that tells the user that their message arrived and what it decided, requested and asked.
- Reuse a rule while its full text remains available, and check its conditions again as the task changes.

## Guidance

### Areas

Name the areas of your next action before each action, and again when a message or a result arrives. The first time an
area applies in this conversation, read its index before the action, and before you run any command or open any file
of the project for it. This holds for your first action too, also for a command that the request spells out. One
action can be in several areas: read the index of each. In an index, apply every route whose condition holds,
whichever heading it is under.

- Long tasks, commands, waiting and searching: as the main agent, starting a task that takes several minutes; starting
	a command in the background or one that takes minutes, also one that the request spells out; finishing or handing back
	while a command still runs; writing or running a script or command, however short, that sleeps, polls, waits, starts a
	background process or may run long; waiting for anything; stopping a process or background task; finding that a
	command was interrupted; looking for a file, directory or clone, such as with `find` or `ls -R`, also as one part of a
	longer command or one step of another task, such as taking in an agent's work; printing output of unknown size;
	showing command lines, environment values or credentials; changing many files; needing approval or meeting a sandbox
	error; using a file that the user named: read `../include/common/rule-routing/commands.md`.
- Changing anything: recommending, designing, making or reviewing a change to code, configuration, a prompt, a rule, a
	workflow, a document or a plan, also when you might only give the new text or an opinion; adopting rules or text from
	elsewhere; applying a requirement across artifacts, or a report that one is violated; disabling, excluding or relaxing
	a check; saving a memory, or a ruling, correction or preference for later work:
	read `../include/common/rule-routing/changes.md`.
- Code: writing, changing, fixing, designing, reviewing or auditing source code, a script, configuration, a build or CI
	file, an interface or a component, test code included, also for one line or when you might only ask a question:
	read `../include/common/rule-routing/code.md`.
- Tests, builds and evidence: writing, changing, reviewing or running a test or another check; a build or CI file; a
	build, CI, hosted, publishing or probe run, also one that a push or a release tag starts; a build or test failure,
	also one handed to you; choosing how much evidence to collect, relying on a result or comparing runs:
	read `../include/common/rule-routing/tests-and-builds.md`.
- Agents and work: an agent other than you has finished work or hands you its report, patch, commits or data;
	delegating or continuing work, such as delegating to or messaging an agent, starting a session, planning multi-step
	work, running work units in parallel or in sequence; starting model calls or work that costs money; passing data to
	another step, program or model; creating, holding or handing off a temporary file, directory, clone, worktree or
	branch; pausing or leaving requested work unfinished; missing information from before a compaction:
	read `../include/common/rule-routing/workflows.md`.
- Writing for a reader: writing any reply, status, report, question, document, comment, help text or error message;
	choosing a name or label; writing a time or date anywhere; giving progress or an estimate; telling the user to run a
	command: read `../include/common/rule-routing/writing.md`.
- Git and publishing: choosing a commit or file history, creating or amending a commit or its message, staging or
	listing uncommitted files, merging, rebasing, squashing or rewriting history, setting Git's identity or writing
	commands that do, pushing or tagging: read `../include/common/rule-routing/git.md`.
- CAT itself: the user asks for CAT help, this session's sandbox status, to optimize or certify a prompt, anything about
	an optimization campaign, a code-flow review, to challenge or trim a plan, or a shell or Upterm session on a CI
	runner; installing, updating or uninstalling CAT or a plugin, or checking for a newer CAT release: read
	`../include/common/rule-routing/cat-procedures.md` before you reply or act, even to ask for a detail.
- Failures: a failure, warning, finding, refusal, apparent limitation, scope violation, misapplied instruction,
	rejected output or skipped gate arises or is reported, including a gate that was substituted or weakened; the user
	asks why something fails, why a fix had no effect or why an agent did not follow a rule; a cause is stated to you:
	read `../include/common/rule-routing/failures.md` before you act on it, explain it or read a record of it.

### Choosing and Reading Routes

Before choosing a task route, classify the requested action rather than matching a word. When the task only corrects,
documents, renames, or repeats existing text while preserving its meaning, choose only routes that govern editing that
text; do not read a subject-matter rule because the text contains its terminology. For example, correcting a term in a
document does not ask the reader to implement, select, validate, or otherwise decide anything about that term. A word
in quoted text, an example, a filename, or existing material is not a request to make the decision a route governs.
When the task does ask for that decision, choose the route from the decision itself.

Treat every required read of an area index, and of a rule that it routes to, as one route action: after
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
task-specific commentary. Two kinds of text need no index or rule read first: a generic progress acknowledgement that
does not name or commit to a task action, and a progress update that says what a message from the user decided,
requested or asked. For each question in that message, the update gives an answer that you can already give, or names
what the answer needs and says when you will give it. When a required read governs the answer, give the second form.

When a trigger applies, reuse the full rule or index if it is still available in your context and current. Otherwise
lazy load it. After compaction or handoff, a record that someone read a rule does not supply its guidance. Recheck
conditions against the current action, paths and state even when reusing text. If two routes require the same
prerequisite, one current copy suffices.
