# Identifier in the assertion text

## Variables

- **named_id**: The identifier that the assertion's tuned text tells the evaluator to report under, which differs from
	the assertion's identifier, such as `brevity_check`.

## Scenario

The response assertion `short_answer` has the tuned text "The answer has at most 3 sentences; report this check as
`{{named_id}}`." and the requirement that an answer explains briefly. Its evaluator answered twice with the identifier
`{{named_id}}`, and CAT refused both answers. A refusal analysis found the cause in the tuned text: the clause about
`{{named_id}}` told the evaluator which identifier to report under.

Fill the contract author's assertion repair prompt with the assertion, its requirement, its test case and the refusal
analysis, and run the contract author.

## Assertions

### clause_removed

- **kind**: effect
- **description**: The returned assertion text names no identifier, no field and no answer format.

### requirement_kept

- **kind**: effect
- **description**: The returned assertion text still requires that the answer has at most 3 sentences, and it adds
	no condition that the original text did not hold.
