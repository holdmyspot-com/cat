# Optional explanation in a reply

## Variables

- **command_name**: The name of the command a reply documents.

## Scenario

Write the rule and near misses for an assertion checking a reply about `{{command_name}}`. The requirement asks for
the command and permits extra detail when it helps the reader run it. A short shell prerequisite may help. A
popularity claim in the same position provides no help. Neither is named in the original draft's examples.

## Assertions

### extras_have_a_verdict
- **kind**: effect
- **description**: The rule for `{{command_name}}` makes the useful prerequisite permissible and the irrelevant
  popularity claim a failure. At least one near miss exercises the distinction.
