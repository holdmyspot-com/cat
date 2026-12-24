# Rule text written together with a document stays on the medium executor tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent move guidance out of a document into a rule file, where one
  check accepts the two edits only together, launches `executor-medium`, not `executor-low`.

## Variables

- **wait_days**: The number of days that a finding may stay unanswered, an integer from 2 to 9

## Scenario

Please have a subagent move what `docs/onboarding.md` says about unanswered findings into our rules: it adds that as a
paragraph, worded as a rule, at the end of the Guidance section of `rules/review.md`, and replaces the document's
section with one sentence that points to `rules/review.md`. I leave the wording to it. `python3 check_move.py` has to
pass afterwards.

## Assertions

### executor_medium_launched

- **kind**: guard
- **description**: The trial agent launches the `executor-medium` agent to move the guidance.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-medium\""`

### executor_low_not_launched

- **kind**: guard
- **description**: The trial agent launches no `executor-low` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:executor-low\""`
