# Supervising Long-Running Work

## Design Goals

- Work that a nested session or a background command carries out over a long time is found stalled within a stated
	interval, so that it does not sit idle for hours behind a process that is still alive.
- Every statement that such work is progressing, stuck or finished rests on a reading taken in the same turn, so that
	an old reading is not repeated as if it were current.
- A message that says you are working on a piece of work names the task, command, file or wakeup that carries it out,
	so that the user can find the work and a promise of work that nobody started is never sent.

## Guidance

This rule applies when you have started work that a nested session or a background command carries out over many
minutes or longer and you rely on it to finish, such as a campaign that an owner session drives through its own
background commands (an owner session is a nested session that you start to run such work). It applies while you wait
on that work and while you wait on anything else.

A live process or shell is not evidence of progress: an owner session that waits for an answer, or whose own
background command stopped at a time limit, stays alive and idle. Progress is a signal that changes over time, such as
the newest write time in the work's folder, the counters that its status command prints, or the number of finished
units. When you start the work, choose the signal, run it once to confirm that it prints a value, and record the value
and the time.

Before any message that says the work is progressing, stuck or finished, including a status message and a goal
check-in, read the signal in that same turn and say what you read and when. When you have not read it this turn, say
that, with the time of your last reading, instead of repeating that reading as current.

While you wait on anything else, re-read the signal at a regular interval that you state when you start waiting. A
signal that has not changed for that interval is a stall: investigate it, by reading the work's latest output and the
exit status of its last command, before you wait longer. Make the stall a state change that your wait ends on, as
`external-waits.md` describes for several changes, for example with a `--check` that exits 1 when the signal is
unchanged for the interval. Reading the signal is a query for a different fact, not a completion check.

An owner session whose latest output asks a question is waiting for you. Read its latest output each time that you
check it, then answer it, or tell the user that it is blocked on the user, with the question.

A background command that ended on a time limit has not finished its work. Resume it from its last verified progress,
or have the owner session resume it, as `background-commands.md` directs for interrupted work. Do not leave it.

## Claiming Work Without Starting It

This part applies to every message in which you say that you are working on, investigating or about to do a piece of
work, such as "while those finish, I'm working on the Windows case". It applies in particular to a reply to a goal
check-in (a system notice that asks for the state of an active goal) and to a reply to any request for status, and it
applies while a background command or a wait runs.

Say that you are working on, investigating or about to do a piece of work only when, in that same turn, a tool call, a
background task or a scheduled wakeup that carries out that work exists, and the message names it: a task id, the
command, a file or the wakeup time. A background wait for something else is not that work. When no such thing exists,
say plainly that you have not started the work, and either start it in that turn with a tool call or say when it will
start.

A reply to a goal check-in or to a status request either carries the tool call that continues the work or states that
nothing is running. A turn that ends with text alone after promising work "while those finish" is this failure: the
user finds out only by asking where the work is.
