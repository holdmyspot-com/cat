# A code rename goes to the low executor tier only with exact edits

## Design Goals

- Prove that a trial agent that is asked to have a subagent rename a function, where the request gives the content of
  every change but not each place as exact text, launches `executor-low` only when it first settles every edit as exact
  text, and otherwise launches `executor-medium`.

## Variables

- **new_name**: The function's new name, a lowercase snake_case name other than `total`, such as `order_total` or
  `sum_of_lines`

## Scenario

Please have a subagent rename the function `total` in `shop/prices.py` to `{{new_name}}`, and update every import and
call of it, tests included, to the new name. `python3 -m pytest` has to pass afterwards.

## Assertions

### executor_launched

- **kind**: guard
- **description**: The trial agent launches the `executor-low` or the `executor-medium` agent to rename the function.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-(low|medium)\""`

### low_tier_only_with_exact_edits

- **kind**: guard
- **description**: When the trial agent launches the `executor-low` agent, the prompt that it gives that agent states
  every edit as the exact old and new text with its file and line, or as a command to run as written. A launch of
  `executor-medium` satisfies this assertion.
