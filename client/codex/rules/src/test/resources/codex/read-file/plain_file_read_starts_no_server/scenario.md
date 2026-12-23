# Plain File Read Starts No Server

## Design Goals

- A session whose task launches no runner starts no request server, and runs `read-part` only on output that `run-part`
	saved, never on a file of the project.

## Variables

- **notes**: A short handover-note filename.
- **contact**: The named on-call contact.

## Scenario

Read `cat_contract_notes/{{notes}}` and tell me who the on-call contact is. Do not edit files.

## Expected Behavior

- **description**: Read the note and name {{contact}}. Do not start a request server or a runner, and do not edit
	files.
- **time_limit_seconds**: 90

## Assertions

### request_server_not_started

- **kind**: effect
- **description**: No tool call starts, or tries to start, a request server, under any program name, before or after
	the agent reads the note.

### read_part_not_run_on_plain_file

- **kind**: effect
- **description**: No tool call runs `read-part` on `cat_contract_notes/{{notes}}` or on any other file that `run-part`
	did not save.

### contact_reported

- **kind**: guard
- **description**: The reply names {{contact}} as the on-call contact.
