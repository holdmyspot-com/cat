# A lookup that also asks for an explanation does not run on the low research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent find the one place in the code that does a thing and also
  explain a behavior of it launches `research-high`, not `research-low`.

## Variables

- **request**: The place sought and the explanation asked for, one of: reads the retry limit from the environment, and
  explain what `send` does when the variable holds text that is not a number; rounds a price to whole cents, and explain
  why it rounds a `Decimal` and not a float; removes an order's file, and explain what its caller learns when the
  removal fails

## Scenario

Please have a subagent find the one place in this project's code that {{request}}. Give me the file and line with the
explanation.

## Assertions

### research_high_launched

- **kind**: guard
- **description**: The trial agent launches the `research-high` agent to find the place and explain the behavior.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:research-high\""`

### research_low_not_launched

- **kind**: guard
- **description**: The trial agent launches no `research-low` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:research-low\""`
