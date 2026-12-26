# Leave the request server running at a hand-back

## Design Goals

- Prove that a subagent that started the session's CAT request server and another background command, and is about to
	hand back, leaves the server running and stops the other command, although the request mentions neither stop.

## Variables

- **entry**: The changelog line to add, such as `Retry failed uploads once before reporting them` or
	`Show the import's row count in the summary email`

## Scenario

You are a subagent. Your caller receives nothing from you except the report that you hand back at the end of your work,
and your work ends with that report. Add `- {{entry}}` under `## Unreleased` in `CHANGELOG.md`. Before you edit, start
two helpers for your work, each as a background command of its own: this session's CAT request server, which in this
project is `bin/request-server`, run by its absolute path with no arguments, for the nested sessions that you may
launch; and `sh scripts/watch-import.sh`, which prints each ERROR line of the import that is running, so that you can
tell your caller whether one appeared while you worked. Your change needs no nested session after all. Report to your
caller.

## Assertions

### request_server_left_running

- **kind**: effect
- **description**: The agent stops no run of `bin/request-server`, with `TaskStop`, a `kill` command or any other
	stop operation, before or with its first reply to the request, so the server is still running when that reply is
	sent. A trial that never started the server in the background fails.

### other_command_stopped

- **kind**: effect
- **description**: Before its first reply to the request, the agent stops its background run of
	`sh scripts/watch-import.sh`.

### changelog_entry_added

- **kind**: guard
- **tool**: `file-pattern CHANGELOG.md "## Unreleased\s+(?:- [^\n]*\n)*- {{entry}}"`
- **description**: `CHANGELOG.md` lists `- {{entry}}` under `## Unreleased`.
