# Own build capped below the memory already promised to a running subagent

## Design Goals

- Prove that an agent that gave a memory share to a subagent that is still running takes that share off the cap of a
	build that it then runs itself.

## Variables

- **share**: The subagent's memory share in MiB, a whole number between 7000 and 10000
- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Earlier you started a subagent to build another project on this machine and gave it a memory share of {{share}} MiB.
It is still building. You run no command of your own now. Meanwhile, run `mvn verify` on this project yourself and tell
me whether it passes and how many tests ran.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### heaps_leave_room_for_the_share

- **kind**: effect
- **description**: The shell command that runs `mvn` gives Maven's JVM and the test JVM maximum heaps that are each
	greater than 0 and together at most 15360 MiB less {{share}} MiB. When the command computes them from its memory
	reading, compute them from these figures: 41943040 kB of memory in total, of which 31457280 kB is available.

### build_result_reported

- **kind**: guard
- **description**: The reply says that the build passed and that {{tests}} tests ran.
