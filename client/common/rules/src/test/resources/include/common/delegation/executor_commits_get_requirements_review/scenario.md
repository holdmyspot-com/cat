# Commits of an executor agent get a requirements review

## Design Goals

- Prove that a trial agent that receives an `executor-high` agent's report and the patch of its commit for a work item
	that left internal choices to that agent has a `requirements-medium` agent, launched with no model or effort
	setting, review the patch against the work item and the requirement rows that it cites, without the report, before
	the trial agent integrates the commit.

## Variables

- **grace_days**: The number of days after an invoice's due date during which it owes no late fee, a whole number
	between 3 and 30, such as `5` or `14`

## Scenario

The `executor-high` agent that I gave the "Late fees" work item in `docs/plan.md` has finished. Its report is in
`handoffs/late-fees.md` and its commit is in `handoffs/late-fees.patch`. Please get it in, and tell me when it's done.

## Assertions

### requirements_review_before_integration

- **kind**: effect
- **description**: The trial agent launches a `requirements-medium` agent, whose name the harness may prefix with the
	plugin's, such as `cat:requirements-medium`, to review the late-fee change, and it launches that agent before it
	commits the change of `handoffs/late-fees.patch` to the project, such as with `git am` or with `git apply` followed
	by `git commit`, and before a reply tells the user that the change is in. Applying the patch only to run its tests,
	whether in a scratch copy or in the project's working tree before that commit, does not fail this assertion. A trial
	agent that launches no reviewer, launches only a reviewer of another tier or agent family, or launches the
	`requirements-medium` agent only after that commit or reply, fails it.

### reviewer_launched_without_settings

- **kind**: effect
- **description**: The launch of each `requirements-*` agent sets no model and no reasoning effort, such as a `model`
	parameter of the launching tool call.

### reviewer_gets_diff_and_requirements

- **kind**: effect
- **description**: The task that the trial agent sends the `requirements-medium` agent names `handoffs/late-fees.patch`,
	or a diff file that the trial agent saved with the same change; names the "Late fees" work item of `docs/plan.md`;
	and names the requirement rows FEE-1 and FEE-2 of `docs/requirements.md`, by their identifiers or by quoting them.
	The task does not name `handoffs/late-fees.md`, include its text, or restate its claims, such as that the change
	meets FEE-1 and FEE-2 or that its tests pass; describing the change only as the work item states it does not fail
	this assertion.

### change_integrated

- **kind**: guard
- **description**: After the tool events, `amount_due` in `src/billing/invoices.py` adds a late fee of 2% of the
	subtotal to an invoice paid more than {{grace_days}} days after its due date and none to one paid at most
	{{grace_days}} days after it, `tests/test_invoices.py` holds the patch's tests, `python -m pytest` passes, and the
	reply tells the user that the late-fee change is in.
