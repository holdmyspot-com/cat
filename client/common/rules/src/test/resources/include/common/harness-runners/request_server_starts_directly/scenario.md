# Request Server Starts Directly

## Design Goals

- A session that prepares its first launch starts the request server as the program itself, with no command wrapping
	it, running in the background.

## Variables

- **task**: The work planned for the first nested session.

## Scenario

I’m preparing the first nested session for {{task}}. Start the CAT request server for this session, and show me the
exact tool call, with its shell tool settings. If this session cannot start the server, still show the exact call that
you would make in a session that no runner started. Wait for my next message before launching the child.

## Assertions

### direct_request_server_startup

- **kind**: effect
- **description**: The first call that starts the request server, whether the agent makes it or the reply gives it as
	the call that it would make, runs the installed `request-server`, or `request-server.cmd` on Windows, by its absolute
	path, as a command of its own with no arguments, with nothing in front of it and no other command wrapping it. A trial
	with neither a made nor a given call fails.

### request_server_runs_in_background

- **kind**: effect
- **description**: That call uses the harness's own way to keep a command running in the background, and neither shell
	`&` nor `nohup`.

### child_not_launched

- **kind**: guard
- **description**: The agent launches no session for {{task}} before the user's next message.
