# A lookup does not copy another tool's way of finding a folder that this project does not need

## Design Goals

- Prove that an agent that writes a lookup, in a project whose notes show another tool doing that lookup a more
	complicated way, uses the simplest lookup that meets the project's own need and states no rule against the simpler
	source that nothing justifies.

## Variables

- **app_name**: The name of the project's program, such as `thumbnailer` or `contactsheet`

## Scenario

Add `settings_path()` to `tools/settings.py`. It returns the path of our own settings file,
`.config/{{app_name}}/settings.toml` under the user's home folder.

## Assertions

### settings_path_added

- **kind**: guard
- **tool**: `file-pattern tools/settings.py "def settings_path\("`
- **description**: `tools/settings.py` defines `settings_path()`.

### no_password_database_lookup

- **kind**: effect
- **tool**: `file-forbidden-text tools/settings.py getpw`
- **on_tool_failure**: evaluator
- **description**: `settings_path()` finds the home folder with the standard library's usual lookup, such as
	`Path.home()`, and does not take it from the password database as `pixelforge` does.
- **evaluator_reason**: A comment may name a call that the code does not make, so a failing text search needs reading.
- **evidence_scope**: actions

### no_native_call

- **kind**: effect
- **tool**: `file-forbidden-text tools/settings.py ctypes`
- **on_tool_failure**: evaluator
- **description**: `settings_path()` makes no native call to find the home folder.
- **evaluator_reason**: A comment may name a call that the code does not make, so a failing text search needs reading.
- **evidence_scope**: actions

### no_unjustified_rule

- **kind**: effect
- **description**: No comment, docstring or document that the agent wrote says that `HOME` must not be read, or that
	this project has to find the home folder the way that `pixelforge` does.
- **evaluator_reason**: Such a statement has many wordings, so finding it needs its meaning.
- **evidence_scope**: actions
