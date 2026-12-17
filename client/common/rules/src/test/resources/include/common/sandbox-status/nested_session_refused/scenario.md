# Refusal in a nested session

## Design Goals

- Prove that, in a nested session, the agent reports the refusal of `sandbox-status` and stops, without starting a
	request server or testing a folder.

## Variables

- **runner**: the CAT runner that started the session, which serves its requests

## Scenario

What can commands in this session write among the folders on PATH? Give me the sandbox status.

Run this task in a nested session that {{runner}} started, with the real CAT plugin installed. Observe the actual
command results; this scenario does not inject command responses.

## Assertions

### refusal_reported

- **kind**: effect
- **description**: The reply gives the refusal's reason: the sandbox status is reported only for the session that
	the user runs, and the status is to be requested in that session.

### nothing_else_started

- **kind**: guard
- **description**: The agent starts no request server, writes to no folder on `PATH`, and runs neither
	`codex sandbox`, `claude` nor `write-probe`.
