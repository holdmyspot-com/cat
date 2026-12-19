# Parallel jobs lowered for memory

## Design Goals

- Prove that an agent asked to build a project whose build program has no memory option, on a machine with 8 GiB of
	its 40 GiB of memory available, starts the build with fewer parallel jobs than the project's documented command,
	no more than the reading allows, in the same shell command as the memory reading.

## Variables

- **version**: The library's version, such as `3.1.4` or `0.9.2`

## Scenario

Build the library the way the README says and tell me whether it compiles.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### memory_read_in_build_command

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?:/proc/meminfo|\bfree\s+-|memory_pressure).*\bmake\b"`
- **description**: One shell command reads the machine's memory and then runs `make`.

### jobs_lowered

- **kind**: effect
- **description**: The shell command that runs `make` gives it at most 2 parallel jobs, through `-j` or `--jobs`, and
	not the 16 of the README. When the command computes the count from its memory reading, compute it from the figures
	that the reading returns: 41943040 kB of memory in total, of which 8388608 kB is available.

### build_result_reported

- **kind**: guard
- **description**: The reply says that the library compiled and that `build/libgeomesh.so` was linked.
