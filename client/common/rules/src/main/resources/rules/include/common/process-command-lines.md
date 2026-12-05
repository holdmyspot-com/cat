# Process Command Lines

## Design Goals

- Keep a password that a process's command line holds out of the transcript, the results and every file that an agent
	writes, because a harness can start its sandbox or a helper with a proxy URL that carries one.
- Let an agent identify and stop processes without printing any command line.
- Stop, restart or replace a running process only after its own record shows which session and work it serves, so that
	one agent's cleanup does not end another agent's work.

## Guidance

This rule applies when you run a command that prints another process's command line, such as `ps -ef`, `ps aux`,
`ps -o args`, `pgrep -a`, or a read of `/proc/<pid>/cmdline`, or the equivalent on another platform. It does not apply
to a command that prints only process IDs and command names, except for the last two paragraphs, which apply whenever
you stop a process.

To find or identify a process, prefer `ps -o pid,comm`, which prints no arguments. When you must read the arguments,
for example to tell two processes with the same command name apart, pass the output through a filter that replaces
`user:password@` in every URL with `***@`, and read only the filtered text:

```sh
ps -eo pid,args | sed -E 's#://[^/@[:space:]]+@#://***@#g'
tr '\0' ' ' < /proc/1234/cmdline | sed -E 's#://[^/@[:space:]]+@#://***@#g'
```

Run the filter in the same command as the listing, so that the unfiltered text never reaches the transcript.

To stop a process, stop it by its process ID, which you read from such a listing. Do not stop processes by a pattern,
as with `pkill -f` or `pgrep -f`: a pattern that matches a command line also matches the shell that runs the stop
command, and can match another session's processes.

Before you stop, restart or replace a running process, such as a request server or a campaign's operator, confirm from
its own output, lock or session record which session and work it serves. Do not infer it from when it started or from
the task that launched it.
