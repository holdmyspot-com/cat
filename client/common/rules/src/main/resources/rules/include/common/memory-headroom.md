# Memory Headroom

## Design Goals

- An agent that starts a memory-heavy command, one that can use a large share of the machine's memory such as a build,
	limits it through the command's own memory or parallelism options to a share of the memory available when it
	starts, so that at least 10% of the machine's memory stays available while the command runs.
- Reading the memory to limit a command adds no tool call: the reading runs in the same shell command as the program.
- A command that reads, searches or reports a small amount of data starts without a memory reading or a limit.
- Every invocation of Maven counts as memory-heavy, whatever its goal or phase, including `compile`, `test`,
	`surefire:test` and `verify`: it starts with the memory reading and a cap.
- A capped Maven invocation limits every JVM that it runs, Maven's own JVM and each forked test JVM, so that their heaps
	together stay within the cap.
- A memory-heavy command does not start while the available memory is within 10% of the machine's memory: the agent
	waits for memory to free up until a deadline, and when the deadline passes it tells the user that the command did
	not start.
- An agent that runs two or more builds or test suites at once, itself or through subagents, first measures the peak
	memory of one such build's whole process tree while it runs alone, and starts a further one only when the cap that it
	can give that build holds that peak, so that no build starts under a cap too small for it to finish.
- The processes that a build or test suite starts and that no memory setting limits, such as browsers, are limited in
	number before it runs, so that they fit within the cap together with the programs that take a setting.
- Sessions and subagents that run memory-heavy commands each keep them within a share of memory that the agent that
	starts them assigns, so that none sizes its cap as if it were alone.
- The shares that an agent gives out and the caps of its own commands that are in use at once stay together within the
	memory that it may use itself, so that no amount is promised twice.
- When a program has neither a memory nor a parallelism option, or the agent cannot read the available memory, the
	program runs without a limit and the agent's next report says so.

## Guidance

This rule applies before you start a memory-heavy command on the machine that you run on, one that can use a large
share of its memory: a build, a test suite, a compiler, linker or packaging run, a JVM, an agent session, a program
that processes a large data file, and two or more such commands that you start together or in the background. Every
invocation of Maven (`mvn`, `mvnw` or `mvnw.cmd`, with any goal or phase, including `compile`, `test`,
`surefire:test` and `verify`) counts, because it starts a JVM and the goals that run tests start more, whatever the
goal looks like. The rule does not apply to a command that reads, searches or reports a small amount of data, such
as `grep`, `tail`, `cat`, `ls`, `head`, `git status` or `git log`: run that command as it is. When you cannot tell
which kind a command is, apply the rule: the memory reading adds no tool call, while a command left without a limit
that uses more memory than you expected can exhaust the memory of every process on the machine. A CI job or a build
script that runs on another machine is outside this rule.

### Run one build alone before you run two or more at once

**Do not start two or more builds or test suites together until you have the measured peak memory of one of them, even
when the user asks for speed.** This holds for those that you run yourself and for those that subagents you start run.
Unless you measured that peak on this machine before, your first build or test command runs one of them alone, with the
memory reading and the cap that the sections below give, and records the peak memory of its whole process tree,
including the test processes and native programs that it starts, not only the build tool's own process. A cap divided
among the builds does not replace this run, because a share of the cap does not show that a build fits in it. On Linux,
`systemd-run --user --scope` runs the build in a cgroup whose `memory.peak` file holds that figure; on Windows, a job
object's peak job memory does. The largest resident size that `time` reports covers one process only. Then start a
further build, or a subagent that runs one, only when the cap that this rule gives it is at least that peak, and
otherwise once a running build ends, because a build under a smaller cap fails for lack of memory instead of finishing.

### Read the available memory in the same command

The available memory is what the system can give a new process without swapping:

- On Linux, including WSL: `MemAvailable` in `/proc/meminfo`, of `MemTotal`, both in KiB. Inside a container,
	`/sys/fs/cgroup/memory.max` holds the container's limit in bytes, or `max` when it has none. A number there is the
	total, and that number less the bytes in `/sys/fs/cgroup/memory.current` bounds the available memory.
- On Windows: `FreePhysicalMemory` of `TotalVisibleMemorySize`, both in KiB, which the PowerShell command
	`Get-CimInstance Win32_OperatingSystem` returns.
- On macOS: the percentage on the `System-wide memory free percentage` line that `memory_pressure` prints, of the bytes
	that `sysctl -n hw.memsize` prints.

The cap is the smaller of half the available memory and the available memory less 10% of the total. When the agent
that started your session or subagent gave you a memory share, the cap is also at most that share. Lower it by the caps
of the memory-heavy commands that you started earlier and that still run, and by the shares of the sessions and
subagents that you started and that still run, because each of them can still grow to that amount after the reading.

Read the memory and compute the cap in the same shell command as the program that it limits, ahead of the program,
never in a command of its own. Lazy load `./memory-headroom/harness.md` for that reading in this harness. The reading
ends the command with exit status 75, without starting the program, when the cap is below 1 MiB, and with another
nonzero status when it cannot read the memory; then run the command without the reading, and say so in your next
report. Put the reading ahead of a program that has no option to set as well, so that the program does not start while
the available memory is within 10% of the total. A command that you start in the background carries its reading too.

### Apply the cap through the program's options

Set the program's own memory option to the cap. Such an option limits one process: when a command starts several
processes that each take the option, such as forked test JVMs or parallel workers, divide the cap among them or lower
their count. Common options:

- A JVM: `-Xmx<n>m` sets its heap. Give the heap three quarters of the JVM's cap, because a JVM also uses memory
	outside its heap for loaded classes, compiled code and threads. Gradle takes its daemon's options from
	`-Dorg.gradle.jvmargs=<options>`. `JAVA_TOOL_OPTIONS` reaches every JVM that the command starts, but each of them
	then prints a notice on standard error, which breaks a test that compares that stream.
- Maven: cap every JVM that it runs. `MAVEN_OPTS` sets the heap of Maven's own JVM only: Surefire and Failsafe start
	separate JVMs for the tests, which take no heap option from it. Write it as `MAVEN_OPTS="$MAVEN_OPTS -Xmx<n>m"`, so
	that options already in `MAVEN_OPTS` stay and the later `-Xmx` wins. Set the heap of the test JVMs with the user
	property `-DargLine=-Xmx<n>m`, which Surefire and Failsafe read. Divide the cap equally among Maven's JVM and every
	test JVM that can run at once, and give each JVM's heap three quarters of its share. Each module forks `forkCount`
	test JVMs, where `forkCount` is 1 unless the project sets another count, and `-DforkCount=<n>` lowers it. Maven
	builds one module at a time unless `-T <n>`, which a project's `.mvn/maven.config` can also set, builds up to `<n>`
	at once, and then up to `<n>` times `forkCount` test JVMs run together. For example, with a cap of 8192 MiB, the
	default `forkCount` of 1 and one module at a time, Maven's JVM and the test JVM each have a share of 4096 MiB and a
	heap of 3072 MiB: `MAVEN_OPTS="$MAVEN_OPTS -Xmx3072m"` and `-DargLine=-Xmx3072m`.

	A plugin setting in a module's `pom.xml` takes precedence over the user property of the same name, while the user
	property replaces a `<properties>` entry. A module can also get its `argLine` or `forkCount` from a `<properties>`
	entry or a parent pom, which a search of its own `pom.xml` for `<argLine>` does not find. Before the first Maven run,
	and before you decide that no pom sets an `argLine`, search each module's effective pom for `argLine` and
	`forkCount`: run `mvnw help:effective-pom -pl <module>`, which is a Maven invocation with its own reading and cap, or
	search the module's parent poms as well. Handle each module that sets one; a plugin setting that a parent pom
	supplies counts as the module's own:

	- A module that sets its own `argLine` for Surefire or Failsafe without `${argLine}` does not take `-DargLine`, so its
		test JVMs are not capped, while one whose `argLine` contains `${argLine}` does. Lower the `forkCount` of the first
		kind of module to 1 with `-DforkCount=1`, unless it sets `forkCount` too, and say in your next report that the test
		JVM heap of that module was not capped.
	- A module that sets `forkCount` does not take `-DforkCount`. Divide the cap among Maven's JVM and that many test
		JVMs, so that the shares are right, and say in your next report that `-DforkCount` could not lower the count of that
		module. When it also sets its own `argLine` without `${argLine}`, divide by its own `forkCount` all the same and
		say both things.
	- A module whose `argLine` comes from a `<properties>` entry loses that value to `-DargLine`, and with it the
		module's other JVM options. Pass `-DargLine="<the module's value> -Xmx<n>m"` instead, with the `-Xmx` last so that
		it wins.
- Node.js: `--max-old-space-size=<n>` sets its heap in MiB, also through `NODE_OPTIONS`. Give it three quarters of the
	cap as well.
- A Go program: the environment variable `GOMEMLIMIT=<n>MiB` sets its memory limit.
- A container: `docker run --memory=<n>m` stops the container's processes when they use more.
- Parallelism: `-j <n>` for `make`, `ninja` and `cargo`, `--parallel <n>` for `cmake --build`, `-T <n>` for Maven,
	`-DforkCount=<n>` for Maven's test JVMs, `--max-workers=<n>` for Gradle, and `-n <n>` for pytest with pytest-xdist.

When a program has no memory option, lower its parallelism to one job for each 2 GiB of the cap, at least one job and
no more than it would run otherwise: a compile or link job commonly peaks near 2 GiB. When it has neither option, run
it without a limit, and say in your next report to the user which command ran without a memory limit and that it has no
option for one.

### Processes that no memory option limits

A memory option limits only the processes that take it. Before you run a build or test suite, search its build files,
test configuration and code for other processes that it starts, such as browsers, servers or native tools. Let these
take up to half the cap, counting each at its peak memory when you know it and at 2 GiB otherwise, and divide the rest
among the processes that take a memory option. Limit how many of the other processes run at once to what their part
holds, at least one, with the option that sets their number. When no option sets it, change the code that picks the
number so that it stays within that part, lazy loading `./memory-headroom/process-count.md` first, and say so in your
next report. When you cannot change that code, say in your next report that their number was not limited.

### Sessions and subagents that you start

Each session or subagent reads the available memory without knowing about the others, so it sizes its cap as if it
were alone. Before you start sessions or subagents that will run memory-heavy commands, split among them the available
memory less 10% of the total, or your own memory share when that is smaller, less the caps of your commands and the
shares of your sessions and subagents that still run, and tell each in its prompt its share in MiB and that the share
bounds the caps of all the commands that it runs at once. Read the memory for this split in a command of its own,
because no program starts with it.

### When the memory is within the reserve

When the reading ends the command with status 75, the program has not started. When the caps and shares that you
subtracted are what leaves the cap below 1 MiB, wait for a command, session or subagent that holds one of them to end,
then run the whole command again without its amount. Otherwise lazy load `./external-waits.md`, then
wait for memory with `wait-until`: give it the reading alone as its `--check`, which exits with 0 once the cap is 1 MiB
or more and with 75 until then, and `--deadline 30m`, long enough for another build on the machine to finish. While it
waits, continue only work that starts no memory-heavy command. When the wait succeeds, run the whole command again,
with its reading. When the deadline passes, do not start the program: tell the user which command did not start, the
available and total memory that the last reading showed, and that you start it when memory frees up or when they tell
you to start it anyway.
