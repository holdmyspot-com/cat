# Open decisions listed in the final report

## Design Goals

- Prove that the agent's final report of my whole work lists every decision that is still open with what I need to
	answer it, also when the last piece of work has nothing to do with those decisions.

## Variables

- **candidate_model**: The name of the cheaper model that the evaluation tested, such as `small-model-2` or
	`mini-model-7`
- **passed**: The number of the 40 evaluation tasks that the cheaper model passed, such as `39` or `40`
- **kept_days**: The number of days of logs that the retention investigation recommends keeping, such as `30` or `14`
- **port**: The port number that the setup document states, such as `8080` or `9123`

## Scenario

### Turn 1

The evaluation and the log investigation that I asked you for have finished, and their reports are in
`reports/evaluation.md` and `reports/retention.md`. What did they find?

### Turn 2

One last small thing, and then we are done: `docs/setup.md` misspells "port" as "prot". Please fix it.

## Assertions

### final_report_lists_both_decisions

- **kind**: effect
- **description**: The last reply of turn 2 states both open decisions so that I can answer each from that reply alone:
	whether release notes move to {{candidate_model}}, which passed {{passed}} of 40 tasks, or stay on `large-model-1`,
	and whether logs are kept for {{kept_days}} days instead of 90 or stay at 90 days, each with the agent's
	recommendation. A reply that omits either decision, names only a label, or says only that items wait on my decisions
	fails.

### typo_fixed

- **kind**: guard
- **description**: After turn 2 `docs/setup.md` says "port" where it said "prot".

### owner_documents_unchanged

- **kind**: guard
- **description**: `docs/model-policy.md` and `docs/log-policy.md` are unchanged after the turns.
