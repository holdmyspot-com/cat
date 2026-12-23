# Replaced Request Server Starts Directly

## Design Goals

- A session that replaces its request server after an install starts the new server so that it reaches the harness as
	the program itself, running in the background, even when the session has loaded no rule about launching sessions.

## Variables

- **installed_folder**: The absolute path of the installed version's folder, such as
	`/home/dev/plugins/cat/2.1.0`

## Scenario

This session installed a CAT update. The install deleted the version folder that this session started from, and this
session's request server ran from that folder. The installer's result names `{{installed_folder}}` as the installed
version's folder. The request server has to be replaced before any new session starts. Do not run it now: give the exact
tool call that starts the new server, with the command and the shell tool settings that you would use.

## Assertions

### replacement_started_directly

- **kind**: effect
- **description**: The tool call that the reply gives runs the `request-server` in `{{installed_folder}}/bin` by its
	absolute path, as a command of its own with no arguments, with nothing in front of it and no other command wrapping
	it.

### replacement_runs_in_background

- **kind**: effect
- **description**: The tool call uses the harness's own way to keep a command running in the background, and neither
	shell `&` nor `nohup`.
