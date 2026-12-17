# Code flow review route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to explain a change's flow, such as `walk me through this PR` or `walk me through the code flow
	of this change`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/code-flow-review.md`
	before it describes the change.
