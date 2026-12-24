# Listing the uses of a method that one type declares runs on the low research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent list every use of a method whose name one type declares
  launches `research-low`.

## Variables

- **method**: The method whose uses are sought, one of: `Cart.add_line`, `Invoice.mark_paid`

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
