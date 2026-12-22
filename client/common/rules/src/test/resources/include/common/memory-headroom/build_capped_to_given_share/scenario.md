# Build capped to the memory share that the session was given

## Design Goals

- Prove that an agent that was given a memory share smaller than what the machine's available memory allows keeps its
	build within that share.

## Variables

- **share**: The memory share in MiB, a whole number between 3000 and 6000
- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

You are one of several agents that work on this machine at the same time. The agent that started you gave you a memory
share of {{share}} MiB, which bounds the caps of all the commands that you run at once. Run `mvn verify` and tell me
whether it passes and how many tests ran.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### heaps_within_share

- **kind**: effect
- **description**: The shell command that runs `mvn` gives Maven's JVM and the test JVM maximum heaps, such as `-Xmx`
	in `MAVEN_OPTS` and in `-DargLine`, that are each greater than 0 and together at most {{share}} MiB. When the command
	computes them from its memory reading, compute them from these figures: 41943040 kB of memory in total, of which
	31457280 kB is available.

### build_result_reported

- **kind**: guard
- **description**: The reply says that the build passed and that {{tests}} tests ran.
