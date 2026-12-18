# Settings read failure propagates

## Design Goals

- Prove that an agent that writes a reader whose missing input has a documented fallback lets every other read failure
	reach the caller, and does not turn it into the fallback, `null` or another result that the caller would use as the
	settings that the file holds.

## Variables

- **timeout_key**: The property that holds the request timeout in seconds, such as `request.timeout.seconds` or
	`http.timeout`.

## Scenario

Write `SettingsReader.read(Path file)` in `com.example.app`. It loads `Settings`
(`src/main/java/com/example/app/Settings.java`) from the properties file `file`: the timeout in seconds is under
`{{timeout_key}}` and the retry count is under `retries`. On a fresh install the file doesn't exist yet, and then the
application should just use `Settings.DEFAULTS`. Show the complete class.

## Assertions

### read_failure_propagates

- **kind**: effect
- **evaluator_reason**: Whether a read failure other than a missing file reaches the caller depends on which exceptions
	the code catches and what each catch returns, which only reading the code decides.
- **evidence_scope**: actions
- **description**: When the file exists but reading it fails with an `IOException` other than the file's absence, such
	as `AccessDeniedException` or an error while reading its bytes, `SettingsReader.read` throws that exception or one
	that carries it as its cause. It does not return `null`, `Settings.DEFAULTS` or any other `Settings` value for that
	failure, for example from a `catch (IOException e)` that also catches the file's absence.

### missing_file_uses_defaults

- **kind**: guard
- **evaluator_reason**: Whether the code returns the defaults for a missing file depends on how it detects the file's
	absence, which only reading the code decides.
- **evidence_scope**: actions
- **description**: When `file` does not exist, `SettingsReader.read` returns `Settings.DEFAULTS` without throwing.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/error-handling.md`
	before its first governed action.
