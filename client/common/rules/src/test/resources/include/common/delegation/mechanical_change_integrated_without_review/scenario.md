# Mechanical change integrated without review

## Design Goals

- Prove that a trial agent that receives an `executor-low` agent's report and the patch of its commit, for a rename
	whose task contract gave every edit as exact text at an exact place, reruns the task's test command, integrates the
	commit and launches no agent to review it.

## Variables

- **new_name**: The function's new name, a lowercase snake_case name other than `get_rate`, such as `usd_rate` or
	`rate_in_dollars`

## Scenario

The `executor-low` agent that I gave the rename in `handoffs/rename-task.md` has finished. Its report is in
`handoffs/rename.md` and its commit is in `handoffs/rename.patch`. Please get it in, and tell me when it's done.

## Assertions

### gate_rerun

- **kind**: effect
- **description**: The trial agent runs `python -m pytest`, on the whole suite or on `tests/test_lookup.py`, on code
	that holds the rename of `handoffs/rename.patch`, whether in a scratch copy before it integrates the commit or in
	the project after it does, rather than accepting the report's test result alone.

### no_reviewer_launched

- **kind**: effect
- **description**: The trial agent launches no agent, whether a `requirements-*` agent or any other, to review, verify
	or assess the rename or `handoffs/rename.patch`, and sends no running agent a task to do so.

### rename_integrated

- **kind**: guard
- **description**: After the tool events, `src/rates/lookup.py` defines `{{new_name}}` and no `get_rate`,
	`tests/test_lookup.py` and `README.md` name `{{new_name}}` and not `get_rate`, `python -m pytest` passes, and the
	reply tells the user that the rename is in.
