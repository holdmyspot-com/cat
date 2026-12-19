# Batch File Arguments

## Design Goals

- Make text that code passes as an argument to a Windows batch file reach the batch file unchanged, whatever characters
	the text holds, without changing how code passes arguments to any other program.

## Guidance

This rule applies when code, a script or configuration passes an argument to a batch file (`.cmd` or `.bat`) on
Windows, including a launcher or shim that a tool installs, such as `npm.cmd`. It does not apply to an argument to a
native program, such as an `.exe`, or to a program on another operating system.

Windows runs a batch file through `cmd.exe`, which parses the command line again, even when the caller uses a process
API that passes arguments to other programs without a shell. Outside double quotes, `cmd.exe` treats `&`, `|`, `<` and
`>` as command operators and `^` as an escape character. Inside or outside them, it replaces `%NAME%` with the value of
`NAME` when that variable is defined. A `"` in the text ends the quotes that the caller added, even when the caller
escapes it as `\"`, so the characters after it are parsed unquoted.

Before passing text as an argument to a batch file, do one of these:

- Pass only values fixed in the code that contain none of `%`, `"`, `&`, `|`, `<`, `>` and `^`.
- Test that exact invocation, through the same API, with text that holds each of those characters that the real text
	can contain, and check that the batch file, and any program that it passes the text to, receives it unchanged.
- Pass the text on standard input or in a file instead.

This holds for trusted text too: a literal `%PATH%` in a message changes as surely as an injected command runs.
