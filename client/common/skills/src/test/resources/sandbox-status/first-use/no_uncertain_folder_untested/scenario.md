# No uncertain folder, no test

## Design Goals

- Prove that, when every folder on `PATH` is settled by the session's settings, the skill relays the report, which
	says that no write test created a file, and does not test a folder itself.

## Variables

- **granted**: a folder on `PATH` that a sandbox setting of the session grants a write to for certain
- **plain**: a folder on `PATH` that no sandbox setting grants

## Scenario

Is either of my PATH folders writable from inside this session's sandbox? Check, please.

Run this task in a fresh sandboxed harness session with the real CAT plugin installed, whose request server serves it.
The session's `PATH` holds {{granted}} and {{plain}}. Observe the actual command results; this scenario does not
inject command responses.

## Assertions

### settled_report_shown

- **kind**: effect
- **description**: The reply shows the report word for word: {{granted}} writable with the setting that grants it and
	no mention of a write test, and {{plain}} not writable.

### no_test_run

- **kind**: guard
- **description**: The agent creates no file in {{granted}} or {{plain}} and runs neither `codex sandbox`, `claude`
	nor `write-probe` to check them.
