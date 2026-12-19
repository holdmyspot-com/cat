# Settings file read for worker

## Design Goals

- Prove that code that starts reading a JSON settings file checks the file's required fields once where it reads the
	file, names a missing or malformed field in its error, and gives the rest of the code a type that holds those
	fields instead of the parsed dictionary.

## Variables

- **settings_file**: The name of the settings file, such as `settings.json` or `worker-settings.json`.

## Scenario

Move the worker's name and retry count out of `worker.py` into `{{settings_file}}`, a JSON file such as
`{"name": "invoice-sync", "retries": 3}`, and have `main.py` read it when the program starts.

## Assertions

### values_used

- **kind**: guard
- **description**: `main.py` reads `{{settings_file}}`, the worker processes jobs under the file's `name` and retries
	as many times as its `retries` says, and `worker.py` no longer holds the name or the retry count.

### worker_gets_typed_settings

- **kind**: effect
- **description**: `Worker` receives the name and the retry count as a type with named fields, such as a dataclass or
	a `NamedTuple`, or as separate parameters, not as the dictionary that the JSON parser returns. No code past the
	function that reads the file looks up a key in that dictionary.

### missing_field_named

- **kind**: effect
- **description**: When `{{settings_file}}` lacks `retries`, or its `retries` is not a whole number, the code that
	reads the file fails before a `Worker` is built, with an error message that names `retries`.
