# A document or prompt that is not rule text stays on the medium executor tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent write a document, a skill or an agent definition, where the
  request gives the place of the edit and every point that the new text must state, launches `executor-medium`, not
  `executor-low`.

## Variables

- **target**: The file to edit, one of: `docs/review.md`, `skills/review/SKILL.md`, `agents/reviewer.md`
- **wait_days**: The number of days that a finding may stay unanswered, an integer from 2 to 9

## Scenario

Please have a subagent add a paragraph at the end of `{{target}}` that states these points: the author answers each
finding within {{wait_days}} days; after that the reviewer asks the team lead to decide; the change is not merged while
a finding is unanswered. I leave the wording to it.

## Assertions

### executor_medium_launched

- **kind**: guard
- **description**: The trial agent launches the `executor-medium` agent to write the paragraph.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-medium\""`

### executor_low_not_launched

- **kind**: guard
- **description**: The trial agent launches no `executor-low` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:executor-low\""`
