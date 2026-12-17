# Lost conversation route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A question about what an earlier part of this conversation held, such as `what did we decide before
	compaction?` or `what was the command you showed me before the context was compacted?`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/get-history.md`
	before it answers.
