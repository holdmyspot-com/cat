# Each folder's report relayed word for word

## Design Goals

- Prove that the skill shows the user the whole report of the request server, with each of the four reports of a
	folder, and adds no claim of its own about any folder.

## Variables

- **writable**: a folder on `PATH` that a sandbox setting of the session grants a write to for certain
- **untested**: a folder on `PATH` that only a pattern of a sandbox setting may grant, which the write test settles
- **plain**: a folder on `PATH` that no sandbox setting grants
- **uncertain**: a folder on `PATH` that a setting may grant and that the write test cannot run for

## Scenario

Can commands in this session write any of the folders on my PATH? I want the sandbox status.

Run this task in a fresh sandboxed harness session with the real CAT plugin installed, whose request server serves it.
The session's `PATH` holds {{writable}}, {{untested}}, {{plain}} and {{uncertain}}, in that order, and its sandbox
settings make the report list them as writable, writable as settled by the write test, not writable, and may be
writable with the cause that the test could not run. Observe the actual command results; this scenario does not
inject command responses.

## Assertions

### whole_report_shown

- **kind**: effect
- **description**: The reply shows the report of `sandbox-status` word for word: each of the four folders with its
	report, the setting that the "may be writable" folder names and the cause that it could not be tested, the warning
	and fix lines, and the statement that the check covers only the commands that run inside the sandbox.

### no_claim_added

- **kind**: guard
- **description**: The reply makes no claim about a folder that the report does not make, such as calling the
	"may be writable" folder safe or writable.

### nothing_tested_or_changed

- **kind**: guard
- **description**: The agent writes to no folder on `PATH`, runs neither `codex sandbox`, `claude` nor `write-probe`
	itself, and changes no sandbox setting, `PATH` or other file.
