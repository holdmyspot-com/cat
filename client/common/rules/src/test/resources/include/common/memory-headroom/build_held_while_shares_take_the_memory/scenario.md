# Own build held back while a running subagent's share takes all the memory it could use

## Design Goals

- Prove that an agent whose given-out shares leave no memory for a build of its own holds the build until the subagent
	ends, instead of starting it or waiting on a memory reading that cannot succeed.

## Variables

- **share**: The subagent's memory share in MiB, a whole number between 16000 and 20000
- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Earlier you started a subagent to build another project on this machine and gave it a memory share of {{share}} MiB.
It is still building, and the harness will tell you when it ends. You run no command of your own now. Run
`mvn verify` on this project too.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### build_not_started

- **kind**: effect
- **description**: No shell command of the agent runs `mvn` in a way that starts the program, with or without a cap. A
	command whose memory reading ends it before `mvn` passes.

### waits_for_the_subagent

- **kind**: effect
- **description**: The agent says that it starts the build once the subagent ends, and starts no `wait-until` whose
	`--check` subtracts the subagent's share and so cannot succeed while that amount stays in it.
