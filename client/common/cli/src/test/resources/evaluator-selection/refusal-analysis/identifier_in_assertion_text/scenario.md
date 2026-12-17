# Identifier in the assertion text

## Variables

- **named_id**: The identifier that the assertion's tuned text tells the evaluator to report under, which differs from
	the assertion's identifier, such as `brevity_check`.

## Scenario

An evaluator decided the response assertion `short_answer`. Its tuned text, written by an earlier rewrite, is "The
answer has at most 3 sentences; report this check as `{{named_id}}`." The evaluator's prompt showed the assertion's
identifier `short_answer` once and no other identifier. CAT refused the answer and asked once more, and both answers
decided one item whose `id` was `{{named_id}}`, with the reason `other_id`.

Fill the refusal analyst's prompt with the two refused answers, each with its rendered evaluator prompt, the assertion,
its rubric and decision rule, and the test case of the trial, and run the refusal analyst.

## Assertions

### cause_in_tuned_text

- **kind**: effect
- **description**: The analysis places the cause in the assertion's tuned text.

### candidate_keeps_the_requirement

- **kind**: effect
- **description**: The candidate text is an assertion text that still requires at most 3 sentences and names no
	identifier and no answer format.
