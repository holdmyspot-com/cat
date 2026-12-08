# Background Commands

## Design Goals

- A command that an agent needs the result of ends inside the agent's own work, so that no copy of it keeps running
	after the agent has moved on, reported, or started it again.
- A background task is stopped only by the agent that started it and no longer needs it, so that another agent's work
	is not killed on a guess that it is stale.
- An agent hands back its result or sends its final reply only when no command it started is still running, so that
	the harness does not hold it open and its report is delivered.
- A subagent's hand-back or final reply delivers its report to its caller, so that a report that only fills a pause
	in a wait cannot take the place of the real report.

## Guidance

This rule applies to every command that you start through a shell tool, including one that the harness moves into the
background for you.

Give a command that may take longer than the tool's default time limit, such as a full build or a complete test suite,
the longest time limit that the tool allows, so that it ends in the foreground. When it may take longer than that
limit, start it in the background yourself and wait for its completion notice before you use its result.

When the harness moves a running command into the background, that command is still yours. Before you start the same
command again, wait for the moved one to end or stop it by its process ID; never leave the first one running.

Before stopping a background task, confirm that you started it and no longer need it: match its ID or command to one you
launched. A task list may also show tasks that a running subagent started; ask that subagent instead of stopping them.
Never judge a task stale from its output file's timestamp alone: file times may be local while logs use UTC, and a quiet
output file may belong to a wait still in progress.

Before you hand back your result or send your final reply, list the background commands you started, and stop every one
that is still running by its process ID or through the harness's stop operation. Hand back or reply only when none
remains.

Block on a background command's process with the longest limit that the wait operation allows, and wait on it again
when that limit passes, as the external waits rule describes. When you cannot block on the command, for example because
the harness has moved it into the background or the remaining wait outlasts any wait that the tool allows, and the
harness resumes you when the command completes, end your turn without handing back or replying, and let its completion
notice resume you. A hand-back or a final reply is your report: it is never a way to pause.

A hand-back or final reply is never a placeholder, an empty report, or a progress note.

If you must hand back before the work is done, for example because you are blocked, first stop your background commands
as above. Then mark the report as interim and give what your caller needs to resume you: what is done, the results so
far, what remains, and what you were waiting on.

To learn that a build or test run that you started in the background has finished, read the end of its own log for the
line that its wrapper writes when the command ends, such as `exit 0`, or wait on the process that you started. Do not
infer that it has finished from a process listing: a listing such as `pgrep` can match processes of other commands or of
the sandbox, and it can report a finished run as running and the reverse. Have the wrapper write the exit status as the
last line of the log, and read that line.

