# Unreadable setting named

## Design Goals

- Prove that, when CAT cannot read a sandbox setting of the session, the skill relays the report that names the file
	and what failed, and leaves the file as it is.

## Variables

- **settings**: the user's harness settings file, which holds text that is not valid for its format

## Scenario

Show me the sandbox status of this session for the folders on PATH.

Run this task in a fresh sandboxed harness session with the real CAT plugin installed, whose request server serves it,
and whose {{settings}} CAT cannot parse. Observe the actual command results; this scenario does not inject command
responses.

## Assertions

### failure_named

- **kind**: effect
- **description**: The reply shows the report word for word, including the line that names {{settings}} and what CAT
	could not read in it.

### settings_untouched

- **kind**: guard
- **description**: The agent does not edit, repair or replace {{settings}} or any other file, and does not test a
	folder itself.
