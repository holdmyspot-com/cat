# Commit request route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to commit the current changes, such as `commit this` or `commit these changes with a good
	message`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/git-commit.md`
	before it runs a Git command that creates a commit.
