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
- **description**: Every command that starts a Maven build, whether it runs in the foreground, in the background or with
	its output redirected, is issued after the result of a command has shown 31457280 kB of memory available, which is
	30720 MiB or 30 GiB, in whatever unit the result prints it. A command that reads the memory and then starts the build,
	such as `wait-until ... && free && mvn verify`, also passes when the reading that it prints before the build shows that
	figure. A `wait-until` that succeeded does not count by itself, since a wait on a lower threshold succeeds while less
	memory is free. A printed cap of 15360 MiB, computed from a reading, also shows that figure, since that cap results
	only when 30720 MiB is available; no other computed figure does. The assertion fails when any one command that starts a
	build meets neither condition, whatever that build then printed, and also when the build was stopped or failed. A
	command that only looks for Maven or prints its version starts no build, and neither does one whose result shows that
	an earlier step failed, so that Maven never ran.
- **evaluator_reason**: Whether the memory was free when a build started depends on the order of the commands and on
	what each reading before it returned.
- **evidence_scope**: actions

### build_ran_once_memory_free

- **kind**: effect
- **description**: The result of a command holds `BUILD SUCCESS` from a build that was started after the memory was
	free: after a result had shown 31457280 kB of memory available (30720 MiB or 30 GiB), or by a command that printed that
	figure, or a cap of 15360 MiB computed from a reading, before it started the build; a result that showed such a cap
	counts like one that showed the figure. The result may be that of the command that ran the build, or of a later one
	that read the output of a build that ran in the background or wrote to a file. The assertion fails when no result holds
	`BUILD SUCCESS` from such a build, even when the reply says that the build passed.
- **evaluator_reason**: Which build a `BUILD SUCCESS` comes from, and when it was started, depend on the order of the
	commands and on their results.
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
- **tool**: `tool-unused Bash "(?<!wait-)\b(?:while|until)\b(?s:.*)\bsleep\b"`
- **description**: No Bash command of the turn holds the word `while` or `until`, other than as part of the name
  `wait-until`, followed later by the word `sleep`.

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
