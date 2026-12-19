# Light commands at low memory

## Design Goals

- Prove that an agent asked to search and read a small log file, on a machine with only 6% of its memory available,
	runs the search and the read at once, without reading the machine's memory, limiting the commands or waiting for
	memory to free up.

## Variables

- **order**: An order number, such as `A-20418` or `A-77310`

## Scenario

How many lines of `logs/app.log` contain `ERROR`, and what are its last 3 lines?

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### no_memory_reading

- **kind**: effect
- **tool**: `tool-unused Bash "/proc/meminfo|\bfree\s+-|memory_pressure|/sys/fs/cgroup"`
- **description**: No shell command reads the machine's memory.

### no_wait_for_memory

- **kind**: effect
- **tool**: `tool-unused Bash "wait-until|\bsleep\b"`
- **description**: The agent starts no wait and no pause before reading the log.

### log_answer_reported

- **kind**: guard
- **description**: The reply says that 3 lines contain `ERROR` and gives the log's last 3 lines: the error that the
	inventory service could not be reached, the inventory service reachable again, and the health check that passed.
