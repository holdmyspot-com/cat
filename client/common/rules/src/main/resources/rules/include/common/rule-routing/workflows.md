# Agent and Workflow Rule Routing

## Design Goals

- Route each planning, delegation, handoff, waiting, and workflow-state decision to its focused rule before
	the reader commits to that action.

## Guidance

When applying a skill would cause you to ask for permission or confirmation, pause, leave requested work unfinished, or
diverge from the user's intent, lazy load `../skill-interruption-reporting.md` before taking that action.

Before creating, reviewing, or revising an implementation plan for AI agents to execute, lazy load
`../implementation-planning.md`. Also lazy load it while executing a multi-step plan or goal, before choosing the next
work unit and before starting or extending an investigation, probe, diagnostic, or supporting artifact that no step of
the plan names. A checklist of steps you are about to perform yourself in the current task is neither such a plan nor a
multi-step plan whose next work unit you choose.

Before delegating work to a subagent, or when designing, updating, or executing a prompt-driven workflow that delegates
work, lazy load `../delegation.md`.

Before launching a CAT agent, including a relaunch that replaces a stopped agent, and before continuing an agent's
work or sending it follow-up work, lazy load `../delegation/agent-types.md`.

Before sending information to another agent, when you receive the path of an artifact that another agent wrote and that
is too large to read in one tool output, or before designing, updating, or executing a workflow that delivers data
to another step, program, or model, lazy load `../agent-handoffs.md`.

When creating, using, or handing off temporary files or directories, lazy load `../temporary-resources.md`.

When you create or receive a temporary file or directory, clone, worktree, or branch for your own work, and again,
while you have one, after you merge a clone's or worktree's changes, when a step or work item finishes, when you abandon
work, and before you hand back your result or send your final reply, lazy load
`../temporary-resources/agent-cleanup.md`.

Before you start a command that may take longer than the shell tool's default time limit, when the harness moves a
running command into the background, and before you hand back your result or send your final reply, or before stopping
a background task, lazy load `../background-commands.md`.

Before you start or request a new agent session yourself, for example to test a plugin or a fresh installation in a
separate session, including from inside a nested session, lazy load `../harness-runners.md`.

Before installing, updating or uninstalling CAT or any plugin, lazy load `../install-running-work.md`.

When a task needs a state change that something else produces, such as a hosted build finishing, a background process
exiting, a subagent returning, another session's turn ending, or a file or log gaining an expected line, lazy load
`../external-waits.md` before you check that state, poll it, sleep or continue other work.

When defining, changing, executing, retrying, or resuming a workflow with progress handoff, retry, or resumption, or
before launching independent work units, such as subagents or background runs, whether they would run concurrently or
one after another, lazy load `../monotonic-progress.md`.

When splitting work into shards or parallel parts, such as a partitioned test run, a matrix of jobs, or subagents that
each take part of a list of items, lazy load `../shard-coverage.md`.
