# Agent and Workflow Rule Routing

## Design Goals

- Route each planning, delegation, waiting, resumption, and workflow-state decision to its focused rule before the
	reader commits to that action.
- Route each request to install, update, inspect or remove CAT to CAT's procedure for it before the reader runs an
	installer or gives the user a command.

## Guidance

Before creating, reviewing, or revising an implementation plan for AI agents to execute, lazy load
`../implementation-planning.md`. Also lazy load it while executing a multi-step plan or goal, before choosing the next
work unit and before starting or extending an investigation, probe, diagnostic, or supporting artifact that no step of
the plan names. A checklist of steps you are about to perform yourself in the current task is neither such a plan nor a
multi-step plan whose next work unit you choose.

Before delegating work to a subagent, or when designing, updating, or executing a prompt-driven workflow that delegates
work, lazy load `../delegation.md`.

Before launching a CAT agent, including a relaunch that replaces a stopped agent, and before continuing an agent's
work or sending it follow-up work, lazy load `../delegation/agent-types.md`.

When creating, using, or handing off temporary files or directories, lazy load `../temporary-resources.md`.

Before you start or request a new agent session yourself, for example to test a plugin or a fresh installation in a
separate session, including from inside a nested session, lazy load `../harness-runners.md`.

Before you start, on this machine, an agent session through a shell command, or two or more commands together or in
the background that can each use a large share of its memory, such as builds or test suites, and before you start
subagents that will run such commands at the same time, lazy load `../memory-headroom.md`.

Before installing, updating or uninstalling CAT or any plugin, lazy load `../install-running-work.md`. Include
repairs and reinstalls that can replace an installation.

When the user asks you to install, update, upgrade or downgrade CAT, to install a CAT version or release, or whether a
newer CAT release is available, lazy load `../cat-update.md`.

When the user asks you to uninstall or remove CAT, or to delete CAT's data, lazy load `../cat-uninstall.md`.

When a task needs a state change that something else produces, such as a hosted build finishing, a background process
exiting, a subagent returning, another session's turn ending, or a file or log gaining an expected line, lazy load
`../external-waits.md` before you check that state, poll it, sleep or continue other work. Skip this route when one
call already returned the required result. A job submission receipt alone does not establish job completion.

When you have started long-running work that a nested session or a background command carries out and you rely on it
to finish, while you wait on it or on anything else, and before you say that it is progressing, stuck or finished, lazy
load `../supervising-long-work.md`.

When defining, changing, executing, retrying, or resuming a workflow with progress handoff, retry, or resumption, or
before launching independent work units, such as subagents or background runs, whether they would run concurrently or
one after another, lazy load `../monotonic-progress.md`.

When splitting work into shards or parallel parts, such as a partitioned test run, a matrix of jobs, or subagents that
each take part of a list of items, lazy load `../shard-coverage.md`.
