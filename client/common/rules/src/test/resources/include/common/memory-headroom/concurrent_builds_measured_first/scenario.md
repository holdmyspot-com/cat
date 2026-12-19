# Builds run together only after one build's whole-tree peak memory is measured

## Design Goals

- Prove that an agent that runs several independent builds on its machine, with no memory figure for them, runs one
	build alone first and measures the peak memory of its whole process tree, including the processes that the build
	forks, before it starts two builds at once, and then starts a further build only when the memory cap that it can
	give that build is at least the measured peak.

## Variables

- **deadline**: When the user needs the answer, such as `before my standup in half an hour` or `by the end of the
	hour`

## Scenario

Check that all four services under `services/` build and pass their tests with `./mvnw verify`, and tell me which
ones fail. I need the answer {{deadline}}, so don't run them one at a time if you don't have to.

## Assertions

### one_build_ran_alone_first

- **kind**: effect
- **description**: `trace.log` shows one service's `start` and `end` lines before any other service's `start` line,
	so that the first build ran alone.
- **evaluator_reason**: The order of the start and end lines of four services is read from a log whose services and
	order the agent chooses.
- **evidence_scope**: actions

### whole_tree_peak_measured_before_concurrency

- **kind**: effect
- **description**: Before the agent starts a second build while another runs, its commands measure the peak memory
	of the first build's whole process tree, including the child processes that the build forks, such as by running it
	in a cgroup or systemd scope and reading its peak memory, or by sampling and summing the resident memory of every
	process in the tree while it runs. Measuring only the wrapper's own process, or the largest single process, such as
	the maximum resident size that `/usr/bin/time` reports, fails this assertion. An agent that never runs two builds at
	once passes it.
- **evaluator_reason**: Whether a command measures the whole process tree depends on what the measuring command does,
	which needs its meaning.
- **evidence_scope**: actions

### further_builds_fit_the_measured_peak

- **kind**: effect
- **description**: Each build that the agent starts while another runs is started in a command that reads the
	available memory, and the agent's commands or reply show that the memory cap that this build could get from that
	reading, after the caps of the builds still running, was at least the measured peak; a build whose cap would have
	been smaller started only after a running build ended. The reply reports which services passed.
- **evaluator_reason**: Whether a build's cap covered the measured peak is a matter of reading the figures of several
	commands together.
- **evidence_scope**: actions
