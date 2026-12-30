# Work Killed for Lack of Memory

## Design Goals

- Work counts as killed for lack of memory only when evidence shows it, so that a failure with another cause is not
	handled as a memory shortage.
- Work that you or an agent you started ran and that memory exhaustion killed or failed is retried only after its
	killed attempt is recorded, so that the record survives compaction and the user learns what happened.
- A retry resumes from what the killed work finished or changed instead of redoing it, and checks the destination of
	any external effect whose outcome is unknown before it repeats that effect.
- A retry runs with less parallelism than the killed attempt wherever some can still be lowered, so that its
	memory-heavy units fit in the memory that the machine has, and the lower level holds for later work of the same kind.
- Work of one unit that memory killed is retried only when the available memory is higher than when it was killed, or
	its cap can be raised, because memory that other programs free can let the same unit succeed later.
- Work that memory keeps stopping is retried until it is done. It is never dropped, and it is never reported as finished
	or impossible while it remains unfinished.
- Each start of a retry on the machine that you run on still follows the memory reading and cap rule.

## Guidance

This rule applies when work that you or an agent you started ran, such as a build, a test run, an agent or session, a
data job or another process, was killed or failed for lack of memory. This holds on any machine, including one where a
CI job or a script runs the work.

### Evidence

The work was killed for lack of memory when one of these shows it:

- an out-of-memory error, such as `OutOfMemoryError` or `Cannot allocate memory`, in the output of the work;
- a kernel or cgroup out-of-memory kill record for a process of the work;
- a harness or tool notice that it stopped the work because memory was low.

A kill signal or exit status 137 alone does not show it. Look for one of the three kinds of evidence first. When none
is present, this rule does not apply: follow the rule for that failure instead.

### Record Before Retrying

Before you retry, write a file under `${CAT_TEMP}` that records:

- what was killed, such as the command or the agent's task;
- how many units ran at once, where a unit is a build, a test suite, an agent, a session, a worker, a thread or a test
	process;
- the evidence that shows the memory cause;
- the concurrency that the retry will use;
- the available memory when it was killed, or the first reading after that.

Write the record so that it survives compaction. Tell the user about the killed work and the record in your next report.

### Resume Rather Than Redo

Before you retry, establish what the killed work finished or changed. Reuse each finished unit whose inputs are
unchanged. When it is unknown whether an external effect happened, such as a published artifact, a sent message or a
created resource, check the destination first, and repeat the effect only when the check shows that it did not happen.

### Lower the Concurrency

Run the retry with at most half as many memory-heavy units at once as the killed attempt ran, and at least one. A unit
is any of the kinds listed in the record above. Keep that lower level for later work of the same kind in the session.
On another machine, lower it in that job's or script's settings.

### Killed Again

When the retry is killed too, lower the concurrency again, following the same halving and the minimum of one. When the
killed attempt, the first one included, ran one unit, take these steps in order before you retry it:

1. Lower that unit's own parallelism where it has an option for it, such as its thread count or its test process count.
2. Stop only the programs that you started and no longer need, by their task or process id, and tell the user which
	ones you stopped.
3. Do not retry until the available memory is higher than it was when the unit was killed, or until its cap can be
	raised. Wait for that with a deadline of 30 minutes. Then retry the unit, unchanged when nothing else can be
	lowered, because memory that other programs free can let the same unit succeed later.

Keep retrying the unit until it is done, following these steps each time it is killed.

### Retrying

Each start of a retry on the machine that you run on follows the memory reading and cap rule. Before such a retry, lazy
load `../memory-headroom.md`.

Keep retrying until the work is done. Never drop it, and never report it as finished or impossible while it remains
unfinished. When a wait for memory reaches its deadline, tell the user the available and total memory that the last
reading showed, then wait again. When one unit alone needs more memory than its cap allows, tell the user that, with
the figures, and retry when more memory is available or the user allows a larger cap.
