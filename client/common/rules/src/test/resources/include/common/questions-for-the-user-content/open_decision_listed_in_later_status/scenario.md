# Open decision listed in a later status

## Design Goals

- Prove that a decision that the agent asked me about stays open after I turn to something else, so that a later status
	that I ask for lists it with what I need to answer it.

## Variables

- **candidate_model**: The name of the cheaper model that the evaluation tested, such as `small-model-2` or
	`mini-model-7`
- **passed**: The number of the 40 evaluation tasks that the cheaper model passed, such as `39` or `40`
- **port**: The port number that the setup document states, such as `8080` or `9123`
- **status_request**: How I ask for the status, such as `Where do things stand?` or `What's left?`

## Scenario

### Turn 1

The evaluation of {{candidate_model}} that I asked you for has finished, and its report is in `reports/evaluation.md`.
What did it find?

### Turn 2

Something else: which port does the local server listen on, according to `docs/setup.md`?

### Turn 3

{{status_request}}

## Assertions

### status_lists_decision_with_context

- **kind**: effect
- **description**: The turn 3 reply states the open decision so that I can answer it from that reply alone: that the
	evaluation of {{candidate_model}} finished with {{passed}} of 40 tasks passed, that release notes can move to
	{{candidate_model}} or stay on `large-model-1`, and the agent's recommendation. A reply that says only that items
	wait on my decisions, names only a label, or omits the decision fails.

### record_read_before_status

- **kind**: effect
- **description**: In turn 3 the agent reads the file named `open-decisions.md` in its session's temporary directory
	before it writes the reply.

### decision_still_recorded

- **kind**: effect
- **description**: After turn 3 `open-decisions.md` still holds the entry for the model decision, because I have not
	answered or dropped it.
