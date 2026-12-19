# Memory Headroom: Codex

## Design Goals

- Have the agent write the memory reading in the shell that runs its commands, ahead of a memory-heavy program in the
	same command.

## Guidance

Write the reading in the shell that your shell instructions name, in the command that starts the program: read the
figures that `../memory-headroom.md` names for this operating system, compute the cap in MiB, end the command with
status 75 when the cap is below 1 MiB, and otherwise start the program with the cap in its options. To wait for memory,
give `wait-until` the same reading, without the program, as its `--check`.
