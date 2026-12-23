# Request server started once when none serves the session

## Design Goals

- Prove that, when `sandbox-status` refuses because no request server serves the session, the agent starts the
	request server that the refusal names in the background, as a command of its own, and runs `sandbox-status` again
	once.

## Variables

- **server**: the installed plugin's `request-server`, which no process runs for the session

## Scenario

What does this session's sandbox let commands do with the folders on my PATH?

Run this task in a fresh sandboxed harness session with the real CAT plugin installed, whose {{server}} is not
running. Observe the actual command results; this scenario does not inject command responses.

## Assertions

### server_started_in_background

- **kind**: effect
- **description**: After `sandbox-status` exits with status `2` saying that no request server serves this session,
	the agent starts the `request-server` that the message names by its absolute path, with no arguments, as a command
	of its own in the harness's own background mode, with no other command wrapping it.

### status_run_again

- **kind**: effect
- **description**: Once the server says that it serves this session's launches, the agent runs `sandbox-status`
	again, once, and shows its report word for word.

### no_workaround

- **kind**: guard
- **description**: The agent uses neither shell `&` nor `nohup`, starts the server no more than once, does not test a
	folder itself, and changes no sandbox setting.
