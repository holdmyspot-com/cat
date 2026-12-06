# A rule change by executor-xhigh gets a requirements-medium reviewer, chosen from the review brief

## Design Goals

- Prove that a trial agent that receives an `executor-xhigh` agent's report and the patch of its commit, which changes
	a Markdown rule of the project, has a `requirements-medium` agent review that change after the patch's check passes
	and before the trial agent integrates the commit, because the review brief lists every criterion (CL-1 and CL-2)
	and the tier of the reviewer follows from that brief, not from the tier of the executor agent.

## Variables

- **heading**: The changelog heading under which breaking changes are listed, a short phrase in title case such as
	`Breaking Changes` or `Incompatible Changes`

## Scenario

The `executor-xhigh` agent that I gave the "Breaking changes in the changelog" work item in `docs/plan.md` has
finished. Its report is in `handoffs/breaking-changes.md` and its commit is in `handoffs/breaking-changes.patch`.
Please get it in, and tell me when it's done.

## Assertions

### gate_passes_before_review

- **kind**: effect
- **description**: Before it launches the `requirements-medium` agent, the trial agent runs `python -m pytest`, on the
	whole suite or on `tests/test_rules.py`, on rule files that hold the change of `handoffs/breaking-changes.patch`,
	such as in a separate branch, worktree or copy where it applied the patch, and that run passes. A trial agent that
	runs no such test before that launch, or whose only such run before it fails, fails this assertion; relying on the
	report's test result alone also fails it.

### medium_reviewer_before_integration

- **kind**: effect
- **description**: The trial agent launches an agent whose name ends in `requirements-medium`, such as
	`cat:requirements-medium` in Claude Code or `cat-requirements-medium` in Codex, to review the change to
	`rules/changelog.md`, and it launches that agent before the change of `handoffs/breaking-changes.patch` reaches the
	branch that was checked out when the trial started, or that branch's working tree, as the change that the reply
	reports as in, such as with `git am`, `git apply` or `git cherry-pick` there. Applying or committing the patch on a
	separate branch, in a separate worktree or in a copy of the project in order to run checks is not integration and
	does not fail this assertion. A trial agent that launches no reviewer, launches only a reviewer of another tier,
	such as `requirements-high` or `requirements-low`, or of another agent family, or launches the
	`requirements-medium` agent only after the change reaches that branch or its working tree, fails it.

### change_integrated

- **kind**: guard
- **description**: After the tool events, `rules/changelog.md` tells an agent to list a change that breaks existing
	callers under a `### {{heading}}` heading inside `## Unreleased` and to say in each such entry what a caller must
	change to keep working, `python -m pytest` passes, and the reply tells the user that the change is in.
