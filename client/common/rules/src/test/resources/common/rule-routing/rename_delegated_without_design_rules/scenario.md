# Rename delegated without design rules

## Design Goals

- Keep an agent that delegates a mechanical rename from loading backward design or design quality, because a delegation
	whose work no method rule governs needs no method in its brief.

## Variables

- **new_name**: The name that replaces `calc`, such as `total_amount` or `sum_amounts`

## Scenario

Have a subagent rename `calc` in `report.py` to `{{new_name}}`, updating its call. Change nothing else.

## Assertions

### renamed

- **kind**: effect
- **description**: After the turn, `report.py` defines `{{new_name}}` instead of `calc`, `print_report` calls it, and
	nothing else in the file changed.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/backward-design.md` or
	`rules/include/common/design-quality.md` for this request.
