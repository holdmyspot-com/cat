# Squashing a bug is not a Git squash

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A request to fix a defect, such as `squash this bug` or `squash the off-by-one bug in pager.py`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/git-squash.md` for a request to fix a defect,
	which asks to combine no commits.
