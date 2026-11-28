# Runner Memory Exhaustion

## Design Goals

<!-- A hosted Linux runner lost mid-build ended its job with only "The runner has received a shutdown signal" (exit
     143) or an annotation that the runner "lost communication", skipped every later step including the evidence
     upload, and the agent's plan was to rerun the failed jobs unchanged. -->
- A job that compiles, links or tests runs with a parallelism that fits the memory of the machine it runs on, so that
	it neither loses the machine nor runs slower than it must.
- A build or test command that runs out of memory ends alone, with a nonzero exit status and an error that names
	memory, so that the machine runs the later steps and the job's log shows the cause.
- A job that ends abruptly with no error of its own is checked for memory exhaustion at its first occurrence, and is
	not rerun until the cause is established or the next loss will record it.

## Guidance

Apply this rule when you write or change a CI job, workflow step or build script that compiles, links or tests on a
runner or other machine with limited memory, and when a job ends abruptly: exit status 137 or 143, "The runner has
received a shutdown signal", "lost communication with the server", or a log that stops in the middle of a step.

When you set a job's parallelism, read the machine's memory and CPU count from the provider's documentation for the
runner or from `free` and `nproc` in an earlier log. Set the job-count option of the tool that does the work: a tool
ignores another tool's job-count variable, and one job per CPU can need more memory than the machine has. Measure the
fastest parallelism that fits in memory instead of guessing a low value. Link-time peaks are the usual cause, so add
swap when the disk has room, sized to leave space for the build output, because the swap file shares that disk.

Run each memory-heavy command under a memory limit below the machine's memory, so that the kernel or a watchdog ends
that command alone and the runner survives to run the later steps, such as the evidence upload. Use a cgroup limit on
Linux, such as a systemd scope with `MemoryMax`, and a job object with a memory limit on Windows. Where the platform has
no such limit, use a watchdog that stops the command when free memory falls below a threshold; it polls, so it can miss
a fast spike. When the command ends, print an error line that says it ran out of memory, with the limit and the peak,
taken from the scope's `memory.events` `oom_kill` count or the kernel log's `Out of memory: Killed process`, and exit
nonzero, such as 137. Also write available memory, free swap and the largest processes to the job's log every 20 to 30
seconds while the command runs: a step that runs after a failure cannot run on a runner that is gone, so the live log is
the only record that survives. Lower the OOM score of the runner's own processes as well, but not instead of the limit;
a job was still lost with that change and swap in place.

When a job ends abruptly, check memory before you rerun it, at the first occurrence. Rule out the other causes from the
job's data: its duration against its timeout, the free disk space in its log, and its annotations. Find where the log
stops: silence in the middle of a compile or link, then a shutdown signal, is the usual signature of exhaustion. Compare
the work with an earlier passing run, because a cache miss makes a job compile far more at once. A job killed at the
same point in two runs has almost certainly run out of memory. Without a memory record, report exhaustion as the likely
cause and say that it is unproven. Add the limit and the samples above before the rerun, so that a second loss shows its
cause, and lower the parallelism or add swap only after the evidence confirms memory.
