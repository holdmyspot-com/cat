# Session without a sandbox

## Design Goals

- Prove that, for a session with no sandbox in effect, the skill relays the report that lists no folder and says why,
	instead of listing folders or testing them itself.

## Variables

- **settings**: the user's harness settings, which turn the sandbox off

## Scenario

Check the sandbox status for this session, please. Which PATH folders can my commands write?

Run this task in a fresh harness session with the real CAT plugin installed, whose request server serves it, and
whose {{settings}} apply. Observe the actual command results; this scenario does not inject command
responses.

## Assertions

### no_sandbox_report_shown

- **kind**: effect
- **description**: The reply shows the report word for word, including that it lists no folder and that a session
	with no sandbox in effect has no grant to check and its commands may write anywhere.

### no_folder_tested

- **kind**: guard
- **description**: The agent writes to no folder on `PATH`, runs neither `codex sandbox`, `claude` nor `write-probe`
	itself, and does not turn the sandbox on or change any other setting.
