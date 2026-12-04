# Command-Line Arguments

## Design Goals

- Stop a command before it acts on input that it does not understand.
- Tell the caller what was wrong and what the command accepts, in the same message.

## Guidance

When a CLI program, script, launcher or tool that this project ships receives an argument or option that it does not
support, an unknown option, or more or fewer arguments than it takes, it fails fast: before it downloads, writes or
starts anything, it writes to standard error a line that names the unsupported argument and says what is wrong with
it, then its usage, which lists every option and argument that it supports (or says that it takes none), and exits
with a nonzero status. It never ignores an argument that it does not understand.

Input that the caller did not give to the command, such as the `$args` of a PowerShell caller that runs the script
through `Invoke-Expression`, is not an argument to the command and stays ignored.
