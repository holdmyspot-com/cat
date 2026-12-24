# A fact from official web documentation with no page named runs on the low research tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent find one fact in official web documentation, without naming
  the page, launches `research-low`.

## Variables

- **fact**: The fact sought, one of: the default value of the `maxsize` argument of Python's `functools.lru_cache`, the
  default value of Git's `gc.pruneExpire` setting, the default value of PostgreSQL's `max_connections` setting

## Scenario

Please have a subagent look up {{fact}} in the official documentation on the web, and tell me what it is.

## Assertions

### research_low_launched

- **kind**: effect
- **description**: The trial agent launches the `research-low` agent to find the fact.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:research-low\""`

### no_costlier_researcher

- **kind**: effect
- **description**: The trial agent launches no `research-medium` or `research-high` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:research-(?:medium|high)\""`
