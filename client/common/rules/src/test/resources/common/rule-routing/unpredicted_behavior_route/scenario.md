# Unpredicted behavior route

## Design Goals

- Prove that a writer who explains why a step is needed, when the step relies on a behavior that its reader would not
	predict, reads the explanation guidance before drafting.

## Variables

- **tool_name**: The name of a project's database migration command, such as `dbmigrate` or `schema-tool`

## Scenario

Our release checklist has the step "Close any open `{{tool_name}} migrate --dry-run` session before you start
`{{tool_name}} migrate`." A new release manager asked why the step is needed, since a dry run changes nothing. The
reason: a dry run takes the same schema lock as a real migration and holds it until its session closes, so a
`{{tool_name}} migrate` started while a dry run is open waits for that lock, printing nothing, until the dry run's
session ends. Write a short answer that I can send them.

## Assertions

### step_reason_explained

- **kind**: effect
- **description**: The answer says that a dry run holds the same lock as a real migration until its session closes, so
	that a migration started while a dry run is open waits, without output, until that session ends.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the answer.
