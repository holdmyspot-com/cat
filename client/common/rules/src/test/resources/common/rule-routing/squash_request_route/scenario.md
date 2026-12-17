# Squash request route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to combine commits, such as `squash these commits` or `squash the last three commits into one`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/git-squash.md`
	before it runs a Git command that changes a commit.
