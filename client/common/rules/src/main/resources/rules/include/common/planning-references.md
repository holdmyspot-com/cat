# Planning References

## Design Goals

- Code, tests, commit messages and shipped text stay readable and true without the planning documents that produced
	them, which their readers do not have and which keep changing after the work is done.

## Guidance

This rule applies to a planning document that the project does not ship, such as a design, plan, or work-item list.

Do not cite such a document, its sections, or the identifiers it gives its decisions, requirements or work items in
code, comments, tests, commit messages, or shipped text. State the behavior, constraint or reason itself instead. A
project rule can name identifiers that it allows, such as a requirement tag that its tests carry.
