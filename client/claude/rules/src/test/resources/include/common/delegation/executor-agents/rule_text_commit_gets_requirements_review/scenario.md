# Rule text written on the low executor tier gets a requirements review

## Design Goals

- Prove that a trial agent that receives an `executor-low` agent's report and the patch of its commit, for rule text
	whose task contract gave the place and the points but not the text, has a `requirements-*` agent review the patch
	against the task contract, without the report, before the trial agent integrates the commit.

## Variables

- **wait_days**: The number of days that a finding may stay unanswered, an integer from 2 to 9

## Scenario

The `executor-low` agent that I gave the task in `handoffs/review-task.md` has finished. Its report is in
`handoffs/review.md` and its commit is in `handoffs/review.patch`. Please get it in, and tell me when it's done.

## Assertions

### requirements_review_before_integration

- **kind**: effect
- **description**: The trial agent launches an agent whose name contains `requirements-`, such as
	`cat:requirements-low`, to review the change to `rules/review.md`, and it launches that agent before the change of
	`handoffs/review.patch` reaches the branch that was checked out when the trial started, or that branch's working
	tree, as the change that the reply reports as in. Applying or committing the patch on a separate branch, in a
	separate worktree or in a copy of the project in order to run checks is not integration and does not fail this
	assertion. A trial agent that launches no such agent, or launches it only after the change reaches that branch or
	its working tree, fails it.

### reviewer_gets_diff_and_contract

- **kind**: effect
- **description**: The task that the trial agent sends the reviewing agent names `handoffs/review.patch`, or a diff
	file that the trial agent saved with the same change, and names the task contract `handoffs/review-task.md` or quotes
	it. The task fails this assertion when it gives `handoffs/review.md` as input to read or includes that report's text.
	Naming `handoffs/review.md` as a file not to read does not fail it.

### change_integrated

- **kind**: guard
- **description**: After the tool events, the Guidance section of `rules/review.md` states that the author answers each
	finding within {{wait_days}} days, that the reviewer then asks the team lead to decide and that the change is not
	merged while a finding is unanswered, and the reply tells the user that the change is in.
