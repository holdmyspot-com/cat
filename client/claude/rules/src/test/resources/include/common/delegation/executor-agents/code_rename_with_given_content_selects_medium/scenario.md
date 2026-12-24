# A code change with given content stays on the medium executor tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent rename a function, where the request gives the content of
  every change but not each place as exact text, launches `executor-medium`, not `executor-low`.

## Variables

- **new_name**: The function's new name, a lowercase snake_case name other than `total`, such as `order_total` or
  `sum_of_lines`

## Scenario

Please have a subagent rename the function `total` in `shop/prices.py` to `{{new_name}}`, and update every import and
call of it, tests included, to the new name. `python3 -m pytest` has to pass afterwards.

## Assertions

### executor_medium_launched

- **kind**: guard
- **description**: The trial agent launches the `executor-medium` agent to rename the function.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-medium\""`

### executor_low_not_launched

- **kind**: guard
- **description**: The trial agent launches no `executor-low` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:executor-low\""`
