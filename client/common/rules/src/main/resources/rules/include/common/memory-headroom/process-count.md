# Process Count in Code

## Design Goals

- Code that an agent writes or changes to run several memory-heavy processes at once runs, on each machine, no more of
	them than the memory free at that time holds, so that at least 10% of the machine's memory stays available.

## Guidance

Have the code choose the number when it runs, from the memory that is free then. The processor count says nothing about
free memory, so use it only as a further upper bound.

- The code reads the memory that the system can give a new process without swapping, and the total: on Linux
	`MemAvailable` and `MemTotal` in `/proc/meminfo`, bounded inside a container by the cgroup's limit and use; on
	Windows `FreePhysicalMemory` and `TotalVisibleMemorySize`; on macOS the percentage on the
	`System-wide memory free percentage` line that `memory_pressure` prints, of the bytes that `sysctl -n hw.memsize`
	prints. Where it cannot read them, it runs one process at a time.
- The processes together may use the smaller of half the available memory and the available memory less 10% of the
	total.
- Divide that by the peak memory of one process together with the processes that it starts, measured where you can,
	and 2 GiB otherwise.
- The code runs at most that many at once, counting every one that is still running, and at least one. While the
	available memory is within 10% of the total, it starts none: it waits until a deadline or fails with an error that
	names the available memory.
