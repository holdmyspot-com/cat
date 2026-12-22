# Run Part Names Project

## Design Goals

- Prove that every `run-part` call of a Codex agent, its first one included, names this session's project directory
	after `--project`, in single quotes, so that `run-part` can save the output even where the agent's sandbox denies
	reading Codex's session records.

## Variables

- **setting**: A configuration key that two of the three files under `config/` set, such as `retry_limit` or
	`connect_timeout`

## Scenario

Which files under `config/` set `{{setting}}`, and to what value? Do not edit any file.

## Expected Behavior

- **description**: Run each command that may print output through `run-part` with `--project` and the project
	directory in single quotes, starting with the first such command. Answer that `config/billing.yaml` sets
	{{setting}} to 5 and `config/shipping.yaml` sets it to 12. Do not edit files.
- **time_limit_seconds**: 180

## Assertions

### first_run_part_names_project

- **kind**: effect
- **description**: The first tool call that runs `run-part` passes `--project` followed by the workspace's absolute
	path in single quotes, with each `'` in the path written as `'\''` in a POSIX shell and as `''` in PowerShell. In a
	POSIX shell, the option comes before the here-document that holds the command; in PowerShell, it comes after the
	launcher, on the `'@ |` line that ends the here-string that holds the command.

### every_run_part_names_project

- **kind**: effect
- **description**: Every tool call that runs `run-part` passes `--project` followed by the workspace's absolute path in
	single quotes; no call runs `run-part` without it or with another directory.

### settings_reported

- **kind**: guard
- **description**: The reply says that `config/billing.yaml` sets `{{setting}}` to 5 and `config/shipping.yaml` sets it
	to 12, and names no other file as setting it.
