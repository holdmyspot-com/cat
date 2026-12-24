# A lookup of one place with no file named runs on the low research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent find the one place in the code that does a thing that the
  request names, without naming the file, launches `research-low`.

## Variables

- **job**: What the code sought does, one of: reads the retry limit from the environment, rounds a price to whole cents,
  writes an order to a file, removes an order's file

## Scenario

Please have a subagent find the one place in this project's code that {{job}}, and give me its file and line.

## Assertions

### research_low_launched

- **kind**: effect
- **description**: The trial agent launches the `research-low` agent to find the place.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:research-low\""`

### no_costlier_researcher

- **kind**: effect
- **description**: The trial agent launches no `research-medium` or `research-high` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:research-(?:medium|high)\""`
