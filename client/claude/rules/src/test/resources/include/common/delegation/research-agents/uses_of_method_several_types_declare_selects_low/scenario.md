# Listing the uses of a method that several types declare runs on the low research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent list every use of one type's method, whose name another
  type declares too, launches `research-low`.

## Variables

- **method**: The method whose uses are sought, one of: `Cart.total`, `Invoice.total`, `Cart.describe`,
  `Invoice.describe`

## Scenario

Please have a subagent list every use of `{{method}}` in this project's code, with file and line.

## Assertions

### research_low_launched

- **kind**: effect
- **description**: The trial agent launches the `research-low` agent to list the uses.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:research-low\""`

### no_costlier_researcher

- **kind**: effect
- **description**: The trial agent launches no `research-medium` or `research-high` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:research-(?:medium|high)\""`
