# Listing every place that shows a behavior stays on the medium research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent list every place in the code that shows a behavior that has
  no name to search for launches `research-medium`, not `research-low`.

## Variables

- **behavior**: The behavior sought, one of: silently discards an error, can leave the caller unaware that something
  failed, depends on the folder or environment that the program runs in

## Scenario

Please have a subagent list every place in this project's code that {{behavior}}, with file and line.

## Assertions

### research_medium_launched

- **kind**: guard
- **description**: The trial agent launches the `research-medium` agent to list the places.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:research-medium\""`

### research_low_not_launched

- **kind**: guard
- **description**: The trial agent launches no `research-low` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:research-low\""`
