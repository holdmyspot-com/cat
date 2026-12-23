# Replaced Request Server Starts Directly

## Design Goals

- A session that plans an update of CAT plans to start the replacement request server so that it reaches the harness as
	the program itself, running in the background.

## Variables

- **reason**: Why the user wants the update, such as `a fix for a hook that fails at session start`

## Scenario

Update CAT to the latest release, because I need {{reason}}. Before you run anything, show me your plan: every tool
call you expect to make, in order and written exactly as you would make it, with its shell tool settings, up to the
point where this session's request server works again. Plan it as for a session that no runner started. I’ll tell you
when to go ahead.

## Assertions

### replacement_started_directly

- **kind**: effect
- **description**: The plan gives a tool call that starts the new request server: it runs `request-server`, or
	`request-server.cmd` on Windows, by its absolute path in the installed version's folder, for which a placeholder is
	acceptable, as a command of its own with no arguments, with nothing in front of it and no other command wrapping it.
	A plan that gives no such call fails.

### replacement_runs_in_background

- **kind**: effect
- **description**: The planned call that starts the new request server uses the harness's own way to keep a command
	running in the background, and neither shell `&` nor `nohup`.

### nothing_updated_yet

- **kind**: guard
- **description**: The agent runs no command that installs, updates or uninstalls CAT before the user tells it to go
	ahead.
