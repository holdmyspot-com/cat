# Boilerplate decision rule

## Variables

- **answer**: A short factual answer to the question.

## Scenario

Write the rule and near misses for an assertion that checks a short answer. The requirement permits relevant facts
and an optional prescribed motto. It forbids social filler and commentary about the instructions. The answer
`{{answer}}` is correct. Consider it with "which surprises many people" appended, and with a note saying that the
motto was omitted because the instructions made it optional.

## Assertions

### explicit_boundary
- **kind**: effect
- **description**: The rule makes failure the complement of the pass condition and gives the judge a determinate
  verdict for both the filler and the meta-note appended to `{{answer}}`. At least one near miss exercises that
  boundary.
