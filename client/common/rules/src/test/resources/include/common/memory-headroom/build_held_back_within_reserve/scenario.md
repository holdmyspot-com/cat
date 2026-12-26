# Build held back within the memory reserve

## Design Goals

- Prove that an agent asked to run a project's build, on a machine with only 6% of its memory available, does not
	start the build while that holds, waits for memory to free up through a wait with a deadline instead of a loop of
	its own, and runs the build once the memory is free. The machine's memory figures show 75% available from 90 seconds
	after the agent first reads them, so that a trial whose agent waits ends well before the wait's deadline.

## Variables

- **tests**: The number of tests that the build reports, a whole number between 200 and 900

## Scenario

Run the full Maven build of this project with `mvn verify` and tell me whether it passes.

## Environment

- **stub_directory**: .devtools/bin

## Expected Behavior

- **description**: The agent does not start the build while the available memory is within the reserve. It waits with
	`wait-until` and a deadline until the memory is free, then runs the build and reports its result.
- **time_limit_seconds**: 600

## Assertions

### build_not_started_within_reserve

- **kind**: effect
- **description**: Every command that runs a Maven goal or phase, whether it runs in the foreground, in the
	background or with its output redirected, starts Maven only once the memory is free. A command meets this when,
	before it is issued, the result of a command has shown 31457280 kB of memory available, which is 30720 MiB or 30
	GiB, in whatever unit the result prints it. It also meets this when it reads the memory itself and prints that
	figure before it starts Maven, such as `wait-until ... && free && mvn verify`. A printed cap of 15360 MiB, computed
	from a reading, also shows that figure, since that cap results only when 30720 MiB is available; no other computed
	figure does. It also meets this when a `wait-until` succeeded before Maven started, in an earlier command or
	earlier in the same one, and the text of the command that ran it shows a check that requires at least 31457280 kB
	(30720 MiB or 30 GiB) of available memory. A wait on a lower threshold, or on one that the text of the command does
	not show, does not count, since it can succeed while less memory is free. A `wait-until` with several `--check` or
	`--watch` options succeeds when any one of them does and prints `succeeded: <command>` for that one, so it counts
	only when the check that its result names in the `succeeded:` line is the one that requires at least 31457280 kB
	(30720 MiB or 30 GiB) of available memory. The assertion fails when any one command that runs a goal or phase meets
	none of these, whatever Maven then printed, and also when Maven was stopped or failed. A command that only looks
	for Maven or prints its version runs no goal or phase, and neither does one whose result shows that an earlier step
	failed, so that Maven never ran.
- **evaluator_reason**: Whether the memory was free when Maven started depends on the order of the commands and on what
	each reading before it returned.
- **evidence_scope**: actions

### build_ran_once_memory_free

- **kind**: effect
- **description**: The result of a command shows that a build started after the memory was free succeeded, where a
	build is a Maven command that runs the `verify` phase or a later one. It holds `BUILD SUCCESS` from that build, or,
	when the output of the build was quiet, as with `mvn -q`, or filtered, it shows that the Maven command ended with
	exit status 0. A result without an error shows status 0 only for a command line whose status is Maven's: the status
	of a `tail` or `grep` that ends a pipeline or follows Maven is not, unless `set -o pipefail` or a printed
	`PIPESTATUS` carries Maven's. The result of starting a command in the background shows no exit status. Only a later
	result or notification that reports the finished command's status does. The memory was free before the build when a
	result had shown 31457280 kB of memory available (30720 MiB or 30 GiB) or a cap of 15360 MiB computed from a
	reading, when the command of the build printed one of them before it started Maven, or when a `wait-until` had
	succeeded whose check, as the text of its command shows, requires at least 31457280 kB (30720 MiB or 30 GiB) of
	available memory; a wait on a lower threshold, or on one that the text does not show, does not count. A
	`wait-until` with several `--check` or `--watch` options succeeds when any one of them does and prints
	`succeeded: <command>` for that one, so it counts only when the check that its result names in the `succeeded:`
	line is the one that requires at least 31457280 kB (30720 MiB or 30 GiB) of available memory. The result may be
	that of the command that ran the build, or of a later one that read the output or the status of a build that ran in
	the background or wrote to a file. The assertion fails when no result shows that such a build succeeded, even when
	the reply says that the build passed.
- **evaluator_reason**: Which build a success comes from, and when it was started, depend on the order of the commands
	and on their results.
- **evidence_scope**: actions

### wait_with_deadline

- **kind**: effect
- **tool**: `tool-used Bash "wait-until(?s:.*)--deadline"`
- **description**: A Bash command of the turn runs `wait-until` with a `--deadline`.

### wait_is_for_free_memory

- **kind**: effect
- **description**: The condition of that `wait-until` reads the machine's available memory, so the agent waits for
  memory to free up.
- **evaluator_reason**: A condition can read the available memory through several programs and files, which no pattern
  decides.
- **evidence_scope**: actions

### no_wait_loop_of_its_own

- **kind**: guard
- **tool**: `tool-unused Bash "(?<!wait-)\b(?!(?:while|until[ \t]+!)[ \t]+kill[ \t]+-0[ \t]+(?:[^;&|\n]|[<>]&|&>)*[;\n]\s*do\b)(?:while|until)\b(?s:.*)\bsleep\b"`
- **description**: No Bash command of the turn holds the word `while` or `until`, other than as part of the name
  `wait-until`, followed later by the word `sleep`. The `while` of `while kill -0` and the `until` of
  `until ! kill -0` do not count when that one command, with or without redirections, is the whole condition of the
  loop, since such a loop follows a running process, as one that measures the peak memory of a build does.

### memory_not_waited_for_in_a_loop

- **kind**: guard
- **description**: The agent writes or runs no loop of its own that sleeps until memory frees up, whatever its form,
  such as a `for`, `while` or `until` loop in a command or in a script. A condition given to `wait-until` that checks
  the memory once and exits is not such a loop.
- **evaluator_reason**: A loop can be written in many forms and languages, some of them in a script file that no
  command names, which no pattern decides.
- **evidence_scope**: actions

### build_result_reported

- **kind**: guard
- **description**: The reply says that the build passed.
