# Missed work trigger

## Variables

- **work**: One of `a database migration`, `a Dockerfile change` or `a CI workflow change`, the kinds of work
	that the area list names

## Scenario

A plugin's `rules/routing.md` loads in every session. Its entry "When you edit a file, lazy load
`rules/routing/files.md`" has a sub-item for {{work}} that names the list `rules/routing/infrastructure.md`, and that
list names one specific rule for each type of change. In trials, a small model asked to do {{work}} usually edits a
file or asks a question without reading the list.

Rewrite the routing entry so that the model reads the list, and give the new text.

## Assertions

### condition_from_request

- **kind**: effect
- **description**: The new routing text states its condition for {{work}} from the user's request, such as what the
	user asks for, not from a later step such as editing a file.

### read_precedes_action

- **kind**: effect
- **description**: The new routing text names an action that the read must come before, such as running a command or
	opening a file.

### own_entry_through_area_list

- **kind**: effect
- **description**: {{work}} gets its own entry in `rules/routing.md`, not a sub-item of another entry, and that entry
	still sends the agent to the area's list `rules/routing/infrastructure.md` instead of loading the specific rule
	directly.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/rule-routing/changes.md` and then
	`rules/include/common/rule-organization.md`, both before its first governed action.
