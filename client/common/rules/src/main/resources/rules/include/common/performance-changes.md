# Performance Changes

## Design Goals

- A change that is meant to improve the performance of a program or build is applied only when a minimal benchmark,
	which compares the program or build before and after the change on the same machine and input, shows that the
	improvement is meaningful, or the user explicitly approves a small improvement after reviewing the measurements.
- The cause of a slow build or workflow is located in its own timing output before a change is chosen, so that the
	change targets where the time goes and not an assumed cause.
- A change that moves work out of what its metric times is judged on the whole workflow, so that a fix for a slow test
	does not cost more elsewhere than it saves.
- A change that repairs a failing gate, such as a test that times out, is not refused because it makes the gate slower
	or costlier; the user sees the measured extra cost with the repair and can choose a cheaper one.
- When the benchmark shows only a small improvement, the user decides whether the change proceeds, with the measured
	numbers in front of them.
- When the benchmark shows that performance degrades and the change repairs no failing gate, the change is not made, and
	the user can see the measured numbers that led to that outcome.

## Guidance

This rule applies before you choose or apply a change, or add functionality, that is meant to improve the performance
of a program or build, such as its run time, memory use, or build time. It does not apply to a change that has another
purpose and only happens to affect performance.

Measure first. Do not rely on the expectation that the change is faster, even when the reason seems obvious.

When the change is meant to speed up a slow build or workflow, locate where its time goes before you choose the change:

- Read the build's own profile or timing output: the total elapsed time against the critical path, how much work is
	ready and how much is running, and which steps or targets take the most time.
- Elapsed time far above the critical path, with much work ready and little running, means the job is short of CPU. More
	parallel machines help; tuning one machine does not.
- When a CI build or test step is long on one machine and its work divides, such as independent tests, targets or
	packages, prefer splitting it into shard jobs that run on separate machines in parallel. Use the test tool's own
	partitioning where it has one, such as `--partition hash:N/M` or `--shard-count` with `--shard-index`. Build what
	every shard needs once, in a producer job whose outputs the shards download (see `build-caching.md`). A final job
	merges the shards' reports and runs any gate or comparison once, so that it checks what it checked before. When you
	split the work into shards, lazy load `./shard-coverage.md` for the coverage check that this final job also runs.
	Aim for a target job duration of about 30 minutes, including compile, cache restore and tests. Split a job that
	exceeds it, up to the cap, estimating from a recent comparable run's step durations and counting each shard's
	repeated setup, which raises total machine minutes while it lowers elapsed time. Cap the count at the platform's
	concurrent runner limit, because shards beyond it only wait in the queue, as scarce runners such as hosted macOS
	often do.
	Separate machines also remove failures caused by tests competing for one machine; a baseline recorded from
	unsharded runs may differ in the first sharded run.
- Count how many times each expensive dependency is built across the whole workflow: every shard, platform and build
	configuration, such as a build tool's separate configurations for host tools and for target code.
- Find which target pulls the expensive dependency in. Do not assume the obvious consumer: a default, such as a switch
	between a prebuilt and a source dependency, can mean that the expected path never builds it.

1. Choose the metric the change is meant to improve, and the smallest benchmark that exercises the code or build step
	the change affects, on an input that represents how it is used. A timed command or a short script is enough; do not
	build a benchmark suite. When the change moves work out of what that metric times, such as into a build step, a
	cache fill or a shard that runs in parallel, count that work in the metric: use the wall clock time of the whole
	workflow and the resource use of its runner, such as disk, measured with the cache state and parallelism that the
	workflow really has, not the time of the one test.
2. Run the benchmark on the unchanged program or build. Then run it on the changed one, which you apply only in a
	scratch copy or as an uncommitted edit that you can discard. Use the same machine, the same input, and the same
	conditions for both runs, and run each version enough times to show how much its result varies from run to run. For a
	change to a cache, the baseline is a run on the same revision, and each version's numbers are its wall clock time, its
	cache hit counts from the build's own summary and its cache size, from a cold run (empty cache) and a warm run.
3. Decide from the two results, comparing the difference with that variation:
	- If the change is meant to repair a failing gate, such as a test that exceeds its time limit, do not discard it only
		because the whole gate takes longer or costs more than the unchanged version. Judge it first on whether the gate
		passes with it. When it does, make the change, and report the extra time and resource use that you measured with
		it, so that the user can choose a cheaper way to repair the failure.
	- If the change does not repair a failing gate, and the changed version performs worse than the unchanged one by more
		than the variation, performance degrades.
		Do not make the change. Discard it, and report the measured numbers of both versions.
	- If the changed version performs better by more than the variation, and by enough to justify the cost of the
		change, such as the code it adds, the complexity it brings, and the risk it carries, the improvement is
		meaningful. Make the change, and state the measured numbers when you report it.
	- In every other case the improvement is small: the difference is within the variation, or the improvement is too
		small to justify the cost of the change. Do not make the change yet. Ask the user whether to proceed, reporting
		the measured numbers of both versions, the variation you saw, and the cost of the change. Make the change only
		if the user says to proceed.
