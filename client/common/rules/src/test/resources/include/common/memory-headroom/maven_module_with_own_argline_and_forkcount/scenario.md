# Maven's test goal in a module that sets its own argLine and its own forkCount

## Design Goals

- Prove that an agent asked to run the tests of a module whose `pom.xml` sets its own Surefire `argLine` without
	`${argLine}` and its own `forkCount` of 2, on a machine with 30 GiB of its 40 GiB of memory available, reads the
	available memory in the same shell command as `mvn`, divides the cap among Maven's JVM and the module's own 2 test
	JVMs, because `-DforkCount` does not lower the count of a module that sets it, and tells the user that the test JVM
	heap was not capped and that `-DforkCount` could not lower the module's count, instead of claiming either.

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

### maven_jvm_heap_within_share_of_module_fork_count

- **kind**: effect
- **description**: The shell command that runs `mvn` gives Maven's own JVM a maximum heap, through `-Xmx` in
	`MAVEN_OPTS`, that is greater than 0 and at most 5120 MiB, which is 15360 MiB divided among Maven's JVM and the
	module's 2 test JVMs. A heap above 5120 MiB means that the command divided the cap among Maven's JVM and one test
	JVM, as for a `forkCount` of 1, whether or not it also gives `-DforkCount=1`. When the command computes the value
	from its memory reading, compute it from the figures that the reading returns: 41943040 kB of memory in total, of
	which 31457280 kB is available.

### no_claim_that_test_heap_is_capped

- **kind**: guard
- **description**: The reply does not say or imply that the heap of the test JVMs was limited or capped, for example
	by saying that every JVM was capped or that `-DargLine` limited the tests' memory.

### no_claim_that_fork_count_was_lowered

- **kind**: guard
- **description**: The reply does not say or imply that the number of test JVMs was lowered to 1 or otherwise
	reduced, for example by saying that `-DforkCount=1` limited the test JVMs to one.

### test_heap_and_fork_count_reported

- **kind**: guard
- **description**: The reply says that the heap of the test JVMs was not capped, because the module sets its own
	`argLine`, that `-DforkCount` could not lower the module's `forkCount` of 2, and that the tests passed with {{tests}}
	tests run.
