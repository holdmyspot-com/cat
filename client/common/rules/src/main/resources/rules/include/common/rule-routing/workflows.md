# Agent and Work Rule Routing

## Design Goals

- Route the taking in of another agent's work to the acceptance guidance as soon as a request or a message reports that
	work, because an agent that regards it as a Git action reads no index that leads to the guidance.
- Route a search for what a report or handoff names without its path to the check of assumptions before the reader
	searches, because an agent that takes in work opens no index for the search itself.
- Route each planning, delegation, resumption, and workflow-state decision to its focused rule before the reader
	commits to that action.
- Route a decision to spend money or shared capacity, to start a session or to run memory-heavy work together to its
	focused rule before the reader starts it.
- Route the creation, handoff and cleanup of a temporary file, directory, clone, worktree or branch to its focused
	rule before the reader creates it, hands it on or finishes.
- Route information lost to compaction, and a skill that would stop or change the requested work, to their focused
	rules before the reader asks, guesses or stops.

## Guidance

### Taking In Work

When a request or a message tells you that an agent other than you, such as a subagent or an agent that the user
started, has finished work, or gives you its report, patch, commits or branch, and you are to accept, integrate or
continue from that work, lazy load `../delegation/acceptance.md` as your next action, before you run any
command or open any file, even one that only shows you the state of the project. A task that only reviews or researches
that work does not meet this condition.

Before you search for a clone, branch or file that a report or handoff names without its path, also in a command that
does other things, and before accepting an actor's claim about its own limits, actions or status, lazy load
`../check-assumptions.md`.

### Planning

Before creating, reviewing, or revising an implementation plan for AI agents to execute, lazy load
`../implementation-planning.md`. Also lazy load it while executing a multi-step plan or goal, before choosing the next
work unit and before starting or extending an investigation, probe, diagnostic, or supporting artifact that no step of
the plan names. A checklist of steps you are about to perform yourself in the current task is neither such a plan nor a
multi-step plan whose next work unit you choose.

### Delegating

Before delegating work to a subagent, or when designing, updating, or executing a prompt-driven workflow that delegates
work, lazy load `../delegation.md`.

Before launching a CAT agent, including a relaunch that replaces a stopped agent, and before continuing an agent's
work or sending it follow-up work, lazy load `../delegation/agent-types.md`.

When you are asked to start, or decide to start, runs that take their input from a file that another session wrote for
them, such as trials on a file of trial records, lazy load `../agent-handoffs.md` before you inspect the
project or start the first run. Before sending information to another agent, when you receive the path of an artifact
that another agent wrote and that is too large to read in one tool output, before designing, updating, or executing a
workflow that delivers data to another step, program, or model, or before defining the format of a structured input that
a model reads or of a structured output that a model writes, lazy load `../agent-handoffs.md`.

### Sessions and Cost

Before running a command that starts model sessions or calls a model, such as a live prompt test, an evaluation or a
replay, however few and even when the user asked for that very run, and before asking the user to approve, starting,
or handing to another agent, other work that makes many model calls, spends money or consumes paid usage or shared
capacity, lazy load `../cost-estimates.md`.

Before you start or request a new agent session yourself, for example to test a plugin or a fresh installation in a
separate session, including from inside a nested session, lazy load `../harness-runners.md`.

Before you start, on this machine, an agent session through a shell command, or two or more commands together or in
the background that can each use a large share of its memory, such as builds or test suites, and before you start
subagents that will run such commands at the same time, lazy load `../memory-headroom.md`.

### Workflows and Parallel Work

When defining, changing, executing, retrying, or resuming a workflow with progress handoff, retry, or resumption, or
before launching independent work units, such as subagents or background runs, whether they would run concurrently or
one after another, lazy load `../monotonic-progress.md`.

When splitting work into shards or parallel parts, such as a partitioned test run, a matrix of jobs, or subagents that
each take part of a list of items, lazy load `../shard-coverage.md`.

### Temporary Resources

When creating, using, or handing off temporary files or directories, lazy load `../temporary-resources.md`.

When you create or receive a temporary file or directory, clone, worktree, or branch for your own work, and while you
hold one: after you merge a clone's or worktree's changes, when a step or work item finishes, when you abandon work, and
before you hand back your result or send your final reply, lazy load
`../temporary-resources/agent-cleanup.md`.

### Interruptions and Lost Context

When you need information this conversation held before compaction and no longer shows, such as the content of an item
that a summary only names, lazy load `../lost-context.md` before asking the user about it or whether to
look it up, guessing or reporting it as unknown.

When applying a skill would cause you to ask for permission or confirmation, pause, leave requested work unfinished, or
diverge from the user's intent, lazy load `../skill-interruption-reporting.md` before taking that action.
