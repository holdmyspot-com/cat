# Background Commands

## Design Goals

- A command that an agent needs the result of ends inside the agent's own work, so that no copy of it keeps running
	after the agent has moved on, reported, or started it again.
- A background task is stopped only by the agent that started it and no longer needs it, so that another agent's work
	is not killed on a guess that it is stale.
- An agent hands back its result or sends its final reply only when no command it started for its own work is still
	running, so that the harness does not hold it open and its report is delivered.
- The result of a command that an agent's reply needs reaches that reply, also when the agent's session ends with its
	turn.
- A command that serves every agent of the session, such as CAT's request server, outlives the hand-back of the agent
	that started it, so that one agent's end does not fail or strand another agent's work.
- A subagent's hand-back or final reply delivers its report to its caller, so that a report that only fills a pause
	in a wait cannot take the place of the real report.
<!-- After the user forced Claude to restart to refresh the CAT plugin cache, the agent left its stopped background shells and
     subagents idle until the user asked whether they had to ask for a restart. -->
- After an interruption, recover needed work without duplicating a running operation, discarding verified progress
	or repeating an irreversible effect. Resume automatically when authorized.

## Guidance

This rule applies to every command that you start through a shell tool, including one that the harness moves into the
background for you, and to every watch that you start with a monitor tool, which runs a command in the background and
sends you its output lines as they arrive.

Give a command that may take longer than the tool's default time limit, such as a full build or a complete test suite,
the longest time limit that the tool allows, so that it ends in the foreground. When it may take longer than that
limit, start it with your tool's own background operation, one whose completion you can observe through a notice or a
wait on its handle. If the harness offers no such background operation, keep the command attached and wait on the
original tool session. Use only a terminal result.

Do not detach any command that you start in the background yourself, such as with `nohup` or a trailing `&`, including
one that the request asks for, such as a server: a process that you detach can end with the call that started it, and
running the command again can repeat its effects.

When your reply needs a command's result, starting the command in the background does not finish that step: your turn
goes on until the command has ended. Do not end your turn while it runs, whether you started it in the background or the
harness moved it there: not to wait for its completion notice, even when the tool that started it says that you will be
notified and tells you not to poll, and not because it takes longer than the time limit of your shell tool. A session
that runs a single prompt ends when your turn ends, and you cannot tell from inside whether yours does, so the result
would reach no one. Instead, once no work is left that does not depend on the result, wait for the command in the
foreground, one call after another, until it has ended. To wait is to make a tool call that returns only when the
command has ended or the call's time limit has passed: a message that says you are waiting, with no such call running,
ends your turn. A command that the request asks you to start in the background, such as a server, stays there.

When the harness moves a running command into the background, that command is still yours. Before you start the same
command again, wait for the moved one to end or stop it by its process ID; never leave the first one running.

Before stopping a background task, confirm that you started it and no longer need it: match its ID or command to one you
launched. A task list may also show tasks that a running subagent started; ask that subagent instead of stopping them.
Never judge a task stale from its output file's timestamp alone: file times may be local while logs use UTC, and a quiet
output file may belong to a wait still in progress.

Before you hand back your result or send your final reply, list the background commands you started, and stop every one
that is still running by its process ID or through the harness's stop operation, except CAT's request server. Stop a
monitor watch that still runs through that stop operation, with the task ID that the monitor tool returned for it. Hand
back or reply only when no other command of yours remains.

CAT's request server, `request-server` or `request-server.cmd` in the `bin` folder of CAT's plugin, is shared by all
agents of the session, which send it their nested-session launches, and it serves until the session ends. Leave it
running when you hand back or reply, even when you started it and need no more sessions: stopping it fails the launches
of the other agents.

Block on a background command's process with the longest limit that the wait operation allows, and wait on it again
when that limit passes, as the external waits rule describes. When the tool's limit moves a waiting call into the
background, stop that call, not the command, and wait again, as often as it takes. A hand-back or a final reply is your
report: it is never a way to pause.

A wait follows the external waits rule instead, which decides whether it runs in the foreground or the background.
While your reply needs its result, do not end your turn for it either.

A hand-back or final reply is never a placeholder, an empty report, or a progress note.

If you must hand back before the work is done, for example because you are blocked, first stop your background commands
as above. Then mark the report as interim and give what your caller needs to resume you: what is done, the results so
far, what remains, and what you were waiting on. A command that is only still running does not block you.

When the command carries out long work that you rely on and that can stall without exiting, lazy load
`supervising-long-work.md`.

To learn that a build or test run that you started in the background has finished, read the end of its own log for the
line that its wrapper writes when the command ends, such as `exit 0`, or wait on the process that you started. Do not
infer that it has finished from a process listing: a listing such as `pgrep` can match processes of other commands or of
the sandbox, and it can report a finished run as running and the reverse. Have the wrapper write the exit status as the
last line of the log, and read that line.

## Recover Interrupted Work

When a notice says that a background command, a monitor or a subagent "didn't finish before the previous session
ended", or a restart, crash or sleep interrupted work, recover it on the first turn that follows, before other work
and without asking again. List what was running and decide which results are still needed. Check the original
operation's status and effects before launching a replacement. Reuse a verified result, rejoin live work and resume
interrupted work from verified progress when supported. If the outcome is unknown, reconcile it before a retry that
could duplicate an effect.

- For a stopped command still needed that cannot resume, restart it from the beginning when safe, using the
	background guidance above. A partial result cannot establish completion. Take its program path from what is
	installed now. A restart often follows an update, and the old path can be gone.
- When a stopped subagent cannot resume and delegation remains authorized, start a new subagent in the
	same working folder, tell it that an earlier agent was cut off, and tell it to read that folder's committed and
	uncommitted changes, treat them as unreviewed, keep what is right and continue.
- Do not repeat an effect that the stopped work may already have finished and that cannot be undone, such as a push, a
	release, a message to another person or a deletion. Check its state first and continue from there.
- Do not restart what the user told you to stop, and do not restart work that nothing needs any more.

Say in your next reply to the user what you restarted and what you chose not to restart, with the reason for each.
