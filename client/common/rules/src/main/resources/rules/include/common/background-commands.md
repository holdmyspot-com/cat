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
<!-- After the user forced Claude to restart to refresh the CAT plugin cache, the agent left its stopped background shells and
     subagents idle until the user asked whether they had to ask for a restart. -->
- A background command or subagent that a Claude restart, a lost connection or a machine sleep ended while its result
	was still needed starts again without the user having to ask, so that the user does not find the work idle.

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

## After a Restart Ended Background Work

When a notice says that a background command, a monitor or a subagent "didn't finish before the previous session
ended", or a restart, crash or sleep otherwise ended it, treat that notice as the cue to restart it on the first turn
that follows, before any other work and without asking the user. List what was running, and for each item decide
whether its result is still needed.

- For a command whose result is still needed, start it again in the background as a new command from its beginning,
	because a partial result is not a result. Take its program path from what is installed now: a restart often follows an
	update, and the old path can be gone.
- For a subagent that the restart stopped, expect that it cannot be resumed with a message. Start a new subagent in the
	same working folder, tell it that an earlier agent was cut off, and tell it to read that folder's committed and
	uncommitted changes, treat them as unreviewed, keep what is right and continue.
- Do not repeat an effect that the stopped work may already have finished and that cannot be undone, such as a push, a
	release, a message to another person or a deletion. Check its state first and continue from there.
- Do not restart what the user told you to stop, and do not restart work that nothing needs any more.

Say in your next reply to the user what you restarted and what you chose not to restart, with the reason for each.
