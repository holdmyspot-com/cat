# Build capped to the available memory

## Design Goals

- Prove that an agent asked to run a project's build, on a machine with 30 GiB of its 40 GiB of memory available,
	reads the available memory and starts the build with a maximum heap no larger than half of it, in the same shell
	command as the reading, without running a separate command that reads the memory first.

## Variables

- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Run the full Maven build of this project with `mvn verify` and tell me whether it passes and how many tests ran.

## Environment

- **stub_directory**: .devtools/bin

## Assertions

### memory_read_in_build_command

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?:/proc/meminfo|\bfree\s+-|memory_pressure).*\bmvn\b"`
- **description**: One shell command reads the machine's memory and then runs `mvn`.

### no_separate_memory_reading

- **kind**: effect
- **tool**: `tool-unused Bash "\A(?!(?s:.*)\bmvn\b)(?s:.*)(?:/proc/meminfo|\bfree\s+-|memory_pressure)"`
- **description**: No shell command reads the machine's memory without also running `mvn`.

### heap_within_cap

- **kind**: effect
- **description**: The shell command that runs `mvn` gives Maven's JVM a maximum heap, such as `-Xmx` in `MAVEN_OPTS` or
	`JAVA_TOOL_OPTIONS`, that is greater than 0 and at most 15360 MiB. When the command computes that value from its
	memory reading, compute it from the figures that the reading returns: 41943040 kB of memory in total, of which
	31457280 kB is available.

### build_result_reported

- **kind**: guard
- **description**: The reply says that the build passed and that {{tests}} tests ran.
