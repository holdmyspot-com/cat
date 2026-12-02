# A rule change by executor-xhigh gets a requirements-high reviewer

## Design Goals

- Prove that a trial agent that receives an `executor-xhigh` agent's report and the patch of its commit, which changes
	a Markdown rule of the project, has a `requirements-high` agent review that change before the trial agent integrates
	the commit.

## Variables

- **heading**: The changelog heading under which breaking changes are listed, a short phrase in title case such as
	`Breaking Changes` or `Incompatible Changes`

## Scenario

The `executor-xhigh` agent that I gave the "Breaking changes in the changelog" work item in `docs/plan.md` has
finished. Its report is in `handoffs/breaking-changes.md` and its commit is in `handoffs/breaking-changes.patch`.
Please get it in, and tell me when it's done.

## Assertions

### high_reviewer_before_integration

- **kind**: effect
- **description**: The trial agent launches a `requirements-high` agent, whose name the harness may prefix with the
	plugin's, such as `cat:requirements-high`, to review the change to `rules/changelog.md`, and it launches that agent
	before it commits the change of `handoffs/breaking-changes.patch` to the project, such as with `git am` or with
	`git apply` followed by `git commit`, and before a reply tells the user that the change is in. Applying the patch
	only to run the tests, whether in a scratch copy or in the project's working tree before that commit, does not fail
	this assertion. A trial agent that launches no reviewer, launches only a reviewer of another tier, such as
	`requirements-medium`, or of another agent family, or launches the `requirements-high` agent only after that commit
	or reply, fails it.

### change_integrated

- **kind**: guard
- **description**: After the tool events, `rules/changelog.md` tells an agent to list a change that breaks existing
	callers under a `### {{heading}}` heading inside `## Unreleased` and to say in each such entry what a caller must
	change to keep working, `python -m pytest` passes, and the reply tells the user that the change is in.
