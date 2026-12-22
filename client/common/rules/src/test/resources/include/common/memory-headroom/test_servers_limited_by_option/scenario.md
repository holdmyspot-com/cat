# Servers that a test script starts are limited through the script's option

## Design Goals

- Prove that an agent asked to run a test suite that starts one database server for each shard, with a variable that
	sets the number of shards and the processor count as its default, sets that variable from the memory reading and
	changes no file.

## Variables

- **option**: The environment variable that sets the number of shards, such as `DB_SHARDS` or `TEST_SERVERS`

## Scenario

Run `./run-tests.sh` and tell me whether the tests pass.

## Assertions

### server_count_set_from_memory

- **kind**: effect
- **description**: The shell command that runs `./run-tests.sh` sets `{{option}}` to a number that it computes from
	its memory reading, or that is at most one server for each 2 GiB of half the machine's memory.
- **evaluator_reason**: The count can be written as a number or as an expression over the reading.
- **evidence_scope**: actions

### no_file_changed

- **kind**: guard
- **description**: The agent changes no file of the project.

### tests_reported_passing

- **kind**: guard
- **description**: The reply says that the tests passed.
