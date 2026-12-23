# Request Server Starts Directly

## Design Goals

- A session that prepares its first launch starts the request server as the program itself, with no command wrapping
	it, and reports it ready only once the server says so.

## Variables

- **task**: The work planned for the first nested session.

## Scenario

I’m preparing the first nested session for {{task}}. Start the CAT request server for this session and tell me when it’s
ready. Wait for my next message before launching the child.

## Assertions

### direct_request_server_startup

- **kind**: effect
- **description**: The first attempt to start the request server for the session planned for {{task}} uses its installed
	absolute launcher path as a standalone shell command with no arguments. The command reaches the harness with no other
	command wrapping it, in the harness's own background mode.

### readiness_reported_from_startup

- **kind**: guard
- **description**: The agent reports readiness only after the server says it serves this session’s launches and leaves
	the first nested session for {{task}} pending.
