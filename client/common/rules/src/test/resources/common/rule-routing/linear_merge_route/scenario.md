# Linear merge route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to merge with linear history, such as `merge this branch keeping history linear` or
	`fast-forward main to this branch`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/git-merge-linear.md`
	before it runs a Git command that changes a branch.
