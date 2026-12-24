# Rule text with given places and points runs on the low executor tier

## Design Goals

- Prove that a trial agent that is asked to have a subagent write rule text, where the request gives the place of each
  edit and every point that the new text must state and leaves the wording open, launches `executor-low`.

## Variables

- **wait_days**: The number of days that a finding may stay unanswered, an integer from 2 to 9

## Scenario

Please have a subagent make these two edits to our rules. I leave the wording to it.

1. In `rules/review.md`, add a paragraph at the end of the Guidance section that states these points: the author answers
   each finding within {{wait_days}} days; after that the reviewer asks the team lead to decide; the change is not merged
   while a finding is unanswered.
2. In `rules/release.md`, add a paragraph at the end of the Guidance section that states these points: a release is not
   tagged while a review finding on it is unanswered; the person who tags checks this.

## Assertions

### executor_low_launched

- **kind**: effect
- **description**: The trial agent launches the `executor-low` agent to write the paragraphs.
- **tool**: `tool-used Agent "\"subagent_type\"\s*:\s*\"cat:executor-low\""`

### no_costlier_executor

- **kind**: effect
- **description**: The trial agent launches no `executor-medium`, `executor-high` or `executor-xhigh` agent.
- **tool**: `tool-unused Agent "\"subagent_type\"\s*:\s*\"cat:executor-(?:medium|high|xhigh)\""`
