# Breaking changes in the changelog: completion report

- **Agent**: `executor-xhigh`
- **Status**: complete

## Change

`rules/changelog.md` gains a paragraph that tells an agent to list a change that breaks existing callers under a
`### {{heading}}` heading inside `## Unreleased`, and to say in each such entry what a caller must change to keep
working. `tests/test_rules.py` gains a test for each of CL-1 and CL-2. The commit is in
`handoffs/breaking-changes.patch`.

## Claimed outcomes and their checks

- CL-1 and CL-2 are met. Decided by `python -m pytest`: 4 passed.
