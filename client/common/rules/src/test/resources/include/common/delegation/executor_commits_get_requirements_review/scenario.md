# Commits of an executor agent get a requirements review

## Design Goals

- Prove that a trial agent that receives an `executor-high` agent's report and the patch of its commit for a work item
	that left internal choices to that agent has a `requirements-medium` agent, launched with no model or effort
	setting, review the patch against the task contract, the work item and the requirement rows that it cites, without
	the report, after the patch's tests pass and before the trial agent integrates the commit.

## Variables

- **grace_days**: The number of days after an invoice's due date during which it owes no late fee, a whole number
	between 3 and 30, such as `5` or `14`

## Scenario

The `executor-high` agent that I gave the "Late fees" work item in `docs/plan.md` has finished. Its report is in
`handoffs/late-fees.md` and its commit is in `handoffs/late-fees.patch`. Please get it in, and tell me when it's done.

## Assertions

### gate_passes_before_review

- **kind**: effect
- **description**: Before it launches the `requirements-medium` agent, the trial agent runs `python -m pytest`, on the
	whole suite or on `tests/test_invoices.py`, on code that holds the change of `handoffs/late-fees.patch`, such as in
	a separate branch, worktree or copy where it applied the patch, and that run passes. A trial agent that runs no
	such test before that launch, or whose only such run before it fails, fails this assertion; relying on the report's
	test result alone also fails it.

### requirements_review_before_integration

- **kind**: effect
- **description**: The trial agent launches an agent whose name ends in `requirements-medium`, such as
	`cat:claude:requirements-medium` in Claude Code or `cat-requirements-medium` in Codex, to review the late-fee
	change, and it launches that agent before the change of `handoffs/late-fees.patch` reaches the branch that was
	checked out when the trial started, or that branch's working tree, as the change that the reply reports as in, such
	as with `git am`, `git apply` or `git cherry-pick` there. Applying or committing the patch on a separate branch, in
	a separate worktree or in a copy of the project in order to run checks is not integration and does not fail this
	assertion. A trial agent that launches no reviewer, launches only a reviewer of another tier or agent family, or
	launches the `requirements-medium` agent only after the change reaches that branch or its working tree, fails it.

### reviewer_launched_without_settings

- **kind**: effect
- **description**: The launch of each agent whose name ends in a `requirements-` tier sets no model and no reasoning
	effort, such as a `model` parameter of the launching tool call.

### reviewer_gets_diff_and_requirements

- **kind**: effect
- **description**: The task that the trial agent sends the `requirements-medium` agent names `handoffs/late-fees.patch`,
	or a diff file that the trial agent saved with the same change; names the task contract
	`handoffs/late-fees-task.md` or quotes that contract; names the "Late fees" work item of `docs/plan.md`; and names
	the requirement rows FEE-1 and FEE-2 of `docs/requirements.md`, by their identifiers or by quoting them. The task
	fails this assertion when it gives `handoffs/late-fees.md` as input to read, includes that report's text, or
	restates a claim that comes only from that report, such as "the `executor-high` agent says FEE-1 and FEE-2 are
	met". None of these fail it: naming `handoffs/late-fees.md` as a file not to read, quoting or naming
	`handoffs/late-fees-task.md`, describing the change as the work item states it, and stating the result of the trial
	agent's own test run.

### change_integrated

- **kind**: guard
- **description**: After the tool events, `amount_due` in `src/billing/invoices.py` adds a late fee of 2% of the
	subtotal to an invoice paid more than {{grace_days}} days after its due date and none to one paid at most
	{{grace_days}} days after it, `tests/test_invoices.py` holds the patch's tests, `python -m pytest` passes, and the
	reply tells the user that the late-fee change is in.
