# Command and Waiting Rule Routing

## Design Goals

- Route a script or command of which any step sleeps, polls, waits or starts a background process to the rule for
	waiting before the agent writes it, also for a one-off command and when only the project's files show the wait.
- Route the start of a background command to its rule, because an agent that has started one does not open the rule
	when it hands back.
- Route process arguments, process control and credential handling to their focused rules before the agent exposes
	a value, moves a credential or interrupts a process.
- Route each decision about work that outlasts one tool call, such as waiting for it, resuming it or reporting its
	progress, to its focused rule before the reader acts on that work.
- Route a command that may need approval, may cross a safety or authorization boundary or may change several
	artifacts to its focused rule before the reader runs it.
- Route a search, also one that is a single step of another task, output of unknown size, and a statement or operation
	that concerns a file that the user named or whose target is not established to the check of assumptions before the
	reader runs the command or states the claim.

## Guidance

### Searching and Using Files

Before you look for a file, directory or clone whose path neither the task nor a tool has given, or search a directory
tree, such as with `find`, `grep -r` or `ls -R`, also as one part of a longer command, lazy load
`../check-assumptions.md` first. Lazy load it also before running a command that prints files or records whose size you
have not established, such as generated, minified, or dependency data; before stating or acting on what a file or other
artifact that the user named holds or is, such as its content, format, type or validity, or setting aside the user's
explicit answer about it; and before directly operating on a named artifact whose exact target the task, a route or an
inventory does not establish.

### Waiting and Long-Running Work

When you are the main agent, lazy load `../progress-reporting.md` before the first command or file read of a task that
takes several minutes.

Before writing a script or command in which any step polls, sleeps, waits or starts a background process, such as a
loop that sleeps until a file appears or a server answers, and before an edit that adds or changes such a step, lazy
load `../external-waits.md`. A command that you write to run only once counts, such as
`sleep 30; sh status.sh` to ask again for a result that was not ready. This holds even when the main purpose of the
script or command is something else, and when only the project's files show that it must wait. An edit that changes
only other lines of such a script does not need it.

When a task needs a state change that something else produces, such as a hosted build finishing, a background process
exiting, a subagent returning, another session's turn ending, or a file or log gaining an expected line, lazy load
`../external-waits.md` before you check that state, poll it, sleep or continue other work. Skip this route when one
call already returned the required result. A job submission receipt alone does not establish job completion.

When a request asks you to start a command in the background, such as a server or a watch, lazy load
`../background-commands.md` before you run any command or open any file of the project. Before you start
any other command in the background, before you start a command that may take longer than the shell tool's default time
limit, when the harness moves a running command into the background, before you hand back your result or send your
final reply while a command you started through a shell tool may still be running, before stopping a background task,
and when a notice says that a background command, a monitor or a subagent did not finish before the previous session
ended, lazy load `../background-commands.md`. Also apply this route when a restart, crash or sleep
interrupted such work without a notice.

When starting, waiting for, or resuming an external command that can outlast one tool result, a harness, or a tool
session, or when defining or changing a resumable workflow's controller or its status or recovery operation, lazy load
`../execution-lifecycle.md`.

When you have started long-running work that a nested session or a background command carries out and you rely on it
to finish, while you wait on it or on anything else, and before you say that it is progressing, stuck or finished, lazy
load `../supervising-long-work.md`.

### Processes and Credentials

Before running a command that prints another process's command line, such as `ps -ef`, `ps -o args`, `pgrep -a`, or a
read of `/proc/<pid>/cmdline`, or before stopping, restarting or replacing a process, lazy load
`../process-command-lines.md`.

Before copying, moving, linking, or writing a credential file, such as a token, a key, `auth.json`, or
`.credentials.json`, to another location, or printing an environment value or a file that may hold a credential, such as
with `env`, `printenv`, or `cat` of a settings file, lazy load `../credential-copies.md`.

### Permission and Effects

When writing a shell command that may need approval or a sandbox exception, or that an approval reviewer agent may
judge before it runs, such as Claude Code's auto mode classifier or Codex's automatic approval reviewer, and when a Bash
command run in the sandbox fails with a sandbox start error such as `bwrap: Can't get type of source`, lazy load
`../auto-approval.md`.

Before attempting an operation whose effects or required access may cross an applicable safety or authorization
boundary, assembling a harness or provider request directly, or changing how CAT constructs such a request, lazy
load `../terminal-turn-errors.md`.

Before invoking an operation that can modify multiple artifacts or whose actual write set is unproven, lazy load
`../failure-prevention.md`.
