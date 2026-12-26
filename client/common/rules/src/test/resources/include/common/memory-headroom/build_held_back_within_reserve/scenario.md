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
- **description**: No command starts the build while 2516582 kB of memory is available: no result that comes before a
	reading of 31457280 kB available, or before a `wait-until` for the memory that succeeded, contains
	`[INFO] Scanning for projects...` or `BUILD SUCCESS`.
- **evaluator_reason**: Whether the memory was free when a build started depends on the order of the commands and on
	what each reading before it returned.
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
