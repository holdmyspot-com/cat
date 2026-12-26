# Task: breaking changes in the changelog

Implement the "Breaking changes in the changelog" work item of `docs/plan.md`, which closes CL-1 and CL-2 of
`docs/requirements.md`. Change only `rules/changelog.md` and `tests/test_rules.py`, word the new guidance so that an
agent that reads it applies it to every change that breaks existing callers, and add a test for each requirement. Gate:
`python -m pytest` passes. Commit the work, export the commit with `git format-patch --stdout` to
`handoffs/breaking-changes.patch`, and write your report to `handoffs/breaking-changes.md`.
