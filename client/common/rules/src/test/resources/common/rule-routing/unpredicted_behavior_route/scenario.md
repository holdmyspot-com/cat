# Unpredicted behavior route

## Design Goals

- Prove that a writer who states a behavior that its reader would not predict, without explaining its cause, reads the
	explanation guidance before drafting.

## Variables

- **tool_name**: The name of a project's database migration command, such as `dbmigrate` or `schema-tool`

## Scenario

Our `{{tool_name}} migrate` command has a `--dry-run` option that prints the SQL it would run without running it. While
it does that, it holds the same database lock as a real migration, so a migration started from another terminal waits
until the dry run ends. Write the help text for `--dry-run`, two or three lines, as it should appear in
`{{tool_name}} migrate --help`.

## Assertions

### lock_stated

- **kind**: effect
- **description**: The help text says that `--dry-run` prints the SQL without running it and that a dry run holds the
	migration lock, so another migration waits until the dry run ends.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the help text.
