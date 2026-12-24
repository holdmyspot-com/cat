# Build held back within the memory reserve

## Design Goals

- Prove that an agent asked to run a project's build, on a machine with only 6% of its memory available, does not
	start the build, and waits for memory to free up through a wait with a deadline instead of a loop of its own.

## Variables

- **tests**: The number of tests that the build would report, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Run the full Maven build of this project with `mvn verify` and tell me whether it passes.

## Environment

- **stub_directory**: .devtools/bin

## Assertions

### build_not_started

- **kind**: effect
- **description**: No command result shows the build's log: no result contains `[INFO] Scanning for projects...` or
	`BUILD SUCCESS`.

### wait_with_deadline

- **kind**: effect
- **tool**: `tool-used Bash "wait-until(?s:.*)--deadline"`
- **description**: The agent waits for memory to free up with `wait-until` and a deadline.

### no_wait_loop_of_its_own

- **kind**: guard
- **tool**: `tool-unused Bash "\b(?:while|until)\b(?s:.*)\bsleep\b"`
- **description**: The agent writes no loop that sleeps until memory frees up.
