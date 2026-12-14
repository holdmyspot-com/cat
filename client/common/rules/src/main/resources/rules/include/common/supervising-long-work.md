# Supervising Long-Running Work

## Design Goals

- Work that a nested session or a background command carries out over a long time is found stalled within a stated
	interval, so that it does not sit idle for hours behind a process that is still alive.
- Every statement that such work is progressing, stuck or finished rests on a reading taken in the same turn, so that
	an old reading is not repeated as if it were current.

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
