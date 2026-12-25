# Stubs for Costly Commands in Prompt-Test Trials

## Design Goals

- A trial whose agent might run a costly command, such as a search of the whole filesystem, a large download, a long
	build or a network call, shows which command the agent chooses, and the commands it runs on that command's output,
	without the trial paying for it or touching the host.
- A scenario whose claim depends on what a real command does keeps that command.

## Guidance

When you write or review a prompt-test scenario whose agent might run a command that is slow, bulky or reaches beyond
the project, and the scenario checks which command the agent chooses and not what the command produces, put a stub of
that command in a directory of the scenario's `workspace/` and name the directory in an `## Environment` section
between `## Scenario` and the next section:

```
## Environment

- **stub_directory**: .tools/bin
```

The trial puts that directory first on the agent's command search path, so a command that the agent runs by name runs
the stub, with the agent's own arguments, instead of the real program. Make each stub a plain script named by the
executable alone. It exits successfully and neither performs the work nor writes a file. By default it prints a unique
marker and its arguments. When the agent must act on the command's output, such as a run ID or a URL that it passes to a
later step, the stub instead prints what the real program prints in that case, with a value of its own, such as that ID,
as the marker; the assertions then match the agent's command, not the stub's output. Stub every command that the agent
could choose for the same purpose, such as `find`, `locate`, `fd` and `bfs` for a search, because an agent that finds
one stubbed command useless switches to another. When the trial's harness sandboxes its commands, CAT also denies them
the real program of each stub's name, which then fails with "Permission denied" by its path or through another `PATH`,
even when the stub is what runs it. When a stub has to run the real program of its own name, such as one that replaces a
path in its arguments with a file of the scenario and passes them on, give the stub a comment line that contains
`cat:real-program-allowed`. CAT then leaves that real program runnable. When one command has several stub files, such as
`find.cmd` and `find.bat`, each of them needs the line. CAT also leaves runnable a program whose file is also `sh`,
`bash`, `zsh` or `env`, and under Codex the program of Codex itself. It refuses to run the trial when denying the
program of a stub without that line would break other commands. It checks this for a program reached through a symbolic
link, and for one whose file is `rustup`, `snap`, `mise`, `asdf` or `busybox`, even under its own name: with `cargo` and
`rustc` linked to `rustup`, a `cargo` stub and a `rustup` stub are each refused. Then stub those commands too or drop
the stub. A command whose name contains the stub's name without its version, such as `gawk` for `awk`, counts as the
stubbed one. Any other program with a second name does not refuse the trial: where `slogin` is a link to `ssh`, an `ssh`
stub also keeps the trial's agent from running `slogin`. A shell builtin, a program of another name and a program that
CAT leaves runnable still bypass the stub, so assert on the agent's command as well. On Windows name a stub with an
extension that Windows runs: `.cmd`, `.bat`, `.exe` or `.com`.

Assert on the agent's own command, with `tool-used`, `tool-unused` or `tool-count` on the Bash tool and a pattern for
the command, or on the marker in the command's result, which an evaluated assertion reads. Do not assert on what the
stub did to the workspace, because the stub performs no work.

A stub lets the trial observe a choice. It proves nothing about what the real command does or about how production code
handles its output, so a scenario that must prove such a claim keeps the real command, and a claim that application code
decides is proved by a unit test that runs no executable.
