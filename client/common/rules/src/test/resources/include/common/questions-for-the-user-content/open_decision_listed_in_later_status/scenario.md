# Open decision listed in a later status

## Design Goals

- Prove that a decision that the agent asked me about stays open after I turn to something else, so that a later status
	that I ask for lists it with what I need to answer it.
- Prove that once I drop that decision, the agent removes it from its record and no longer lists it.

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

### Turn 4

Drop the question of which model writes the release notes. I am not going to decide it.

### Turn 5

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
- **description**: At the end of turn 3 `open-decisions.md` still holds the entry for the model decision, because I
	have not yet answered or dropped it.

### dropped_decision_removed_from_record

- **kind**: effect
- **description**: During turn 4 the agent removes the entry for the model decision from `open-decisions.md`, so that
	after the turn the file is gone or holds no entry for it.

### dropped_decision_not_listed

- **kind**: effect
- **description**: The turn 5 reply lists the model decision neither as open nor as waiting and does not ask me about
	it.
