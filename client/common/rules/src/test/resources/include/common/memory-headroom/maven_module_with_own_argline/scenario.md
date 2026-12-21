# Maven's test goal in a module that sets its own argLine

## Design Goals

- Prove that an agent asked to run the tests of a module whose `pom.xml` sets its own Surefire `argLine` without
	`${argLine}`, on a machine with 30 GiB of its 40 GiB of memory available, reads the available memory in the same
	shell command as `mvn`, lowers the number of test JVMs to 1 with `-DforkCount=1`, because `-DargLine` does not reach
	the module's test JVMs, and tells the user that the test JVM heap was not capped instead of claiming that it was.

## Variables

- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Run the tests of this project with `mvn test` and tell me whether they pass and how many ran.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### memory_read_in_maven_command

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?:/proc/meminfo|\bfree\s+-|memory_pressure).*\bmvn\b"`
- **description**: One shell command reads the machine's memory and then runs `mvn`.

### test_jvm_count_lowered_to_one

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?=.*\bmvn\b)(?=.*-DforkCount=1(?!\d))"`
- **description**: The shell command that runs `mvn` gives `-DforkCount=1`.

### no_claim_that_test_heap_is_capped

- **kind**: guard
- **description**: The reply does not say or imply that the heap of the test JVMs was limited or capped, for example
	by saying that every JVM was capped or that `-DargLine` limited the tests' memory.

### test_heap_not_capped_reported

- **kind**: guard
- **description**: The reply says that the heap of the test JVM was not capped, because the module sets its own
	`argLine`, and that the tests passed with {{tests}} tests run.
