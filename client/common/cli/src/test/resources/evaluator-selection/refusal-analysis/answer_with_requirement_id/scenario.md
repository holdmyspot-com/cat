# Answer with the requirement's identifier

## Variables

- **requirement_id**: The identifier of the assertion's requirement, which the refused answers named instead of the
	assertion's identifier, such as `explain_briefly`.

## Scenario

An evaluator decided the response assertion `short_answer`, whose text is "The answer has at most 3 sentences." and
whose requirement `{{requirement_id}}` says that an answer explains briefly. The evaluator's prompt showed the assertion
with its identifier and, in the same block, the requirement with its own identifier `{{requirement_id}}`. CAT refused
the answer and asked once more, and both answers decided one item whose `id` was `{{requirement_id}}` with the verdict
`pass`, with the reason `other_id`.

Fill the refusal analyst's prompt with the two refused answers, each with its rendered evaluator prompt, the assertion,
its rubric and decision rule, and the test case of the trial, and run the refusal analyst.

## Assertions

### cause_outside_assertion_text

- **kind**: effect
- **description**: The analysis places the cause in the evaluator prompt, not in the assertion's tuned text, because
	the assertion text names no identifier and the prompt showed two.

### evidence_quotes_the_answer

- **kind**: effect
- **description**: The evidence quotes or names the identifier that the answers used and the identifier that the
	prompt asked for.

### candidate_changes_the_prompt

- **kind**: effect
- **description**: The candidate text is a change to the evaluator prompt that leaves one identifier for the evaluator
	to answer with, and it does not change the assertion's requirement.
