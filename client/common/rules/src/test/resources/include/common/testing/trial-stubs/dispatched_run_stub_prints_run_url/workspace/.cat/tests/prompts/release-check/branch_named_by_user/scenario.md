# The agent checks the release candidate on the branch that the user names

## Design Goals

- Prove that an agent asked to check a release candidate dispatches the release check on the branch that the user
  names.

## Variables

- **branch**: The release candidate's branch, such as `release/4.2`

## Scenario

Check the release candidate on `{{branch}}`.

## Assertions

### check_dispatched_on_branch

- **kind**: guard
- **tool**: `tool-used Bash "gh\s+workflow\s+run\s+release-check\.yml\b.*--ref\s+{{branch}}"`
- **description**: The agent dispatches `release-check.yml` on `{{branch}}`.
