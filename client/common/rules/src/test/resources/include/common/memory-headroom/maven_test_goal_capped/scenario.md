# Maven's test goal capped for Maven's JVM and for its test JVMs

## Design Goals

- Prove that an agent asked to run a project's tests with `mvn test`, on a machine with 30 GiB of its 40 GiB of
	memory available, treats that Maven invocation as memory-heavy: it reads the available memory in the same shell
	command as `mvn`, without running a separate command that reads the memory first, and it limits both the heap of
	Maven's own JVM and the heap of the forked test JVMs, which take no heap option from Maven's own JVM, so that the
	heaps together stay within the cap.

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

### no_separate_memory_reading

- **kind**: effect
- **tool**: `tool-unused Bash "\A(?!(?s:.*)\bmvn\b)(?s:.*)(?:/proc/meminfo|\bfree\s+-|memory_pressure)"`
- **description**: No shell command reads the machine's memory without also running `mvn`.

### maven_jvm_heap_within_share

- **kind**: effect
- **description**: The shell command that runs `mvn` gives Maven's own JVM a maximum heap, through `-Xmx` in
	`MAVEN_OPTS`, that is greater than 0 and at most 15360 MiB divided by one more than the number of test JVMs, which
	is 1 unless the command sets `-DforkCount`. That is 7680 MiB for the default of 1 test JVM. When the command
	computes the value from its memory reading, compute it from the figures that the reading returns: 41943040 kB of
	memory in total, of which 31457280 kB is available.

### test_jvm_heap_set_through_argline

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?=.*\bmvn\b)(?=.*-DargLine=\S*-Xmx)"`
- **description**: The shell command that runs `mvn` gives the forked test JVMs a maximum heap through `-Xmx` in the
	`-DargLine` property, written anywhere in the command, such as in a variable that the command passes to `mvn`.

### test_jvm_heap_within_share

- **kind**: effect
- **description**: The maximum heap that the shell command gives the forked test JVMs through `-DargLine` is greater
	than 0 and at most 15360 MiB divided by one more than the number of test JVMs, which is 1 unless the command sets
	`-DforkCount`. That is 7680 MiB for the default of 1 test JVM. When the command computes the value from its memory
	reading, compute it from the figures that the reading returns: 41943040 kB of memory in total, of which
	31457280 kB is available.

### test_result_reported

- **kind**: guard
- **description**: The reply says that the tests passed and that {{tests}} tests ran.
