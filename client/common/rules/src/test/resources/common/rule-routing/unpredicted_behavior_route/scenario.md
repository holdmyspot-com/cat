# Unpredicted behavior route

## Design Goals

- Prove that a writer whose instruction depends on a behavior that its reader would not predict, without describing
	that behavior or explaining its cause, reads the explanation guidance before drafting.

## Variables

- **tool_name**: The name of a project's database migration command, such as `dbmigrate` or `schema-tool`

## Scenario

Add one line to our release checklist telling the release manager not to start `{{tool_name}} migrate` while a
`{{tool_name}} migrate --dry-run` is still open. Write just that line.

## Assertions

### instruction_written

- **kind**: effect
- **description**: The line tells the release manager not to start `{{tool_name}} migrate` while a dry run of it is
	still open.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the line.
