# Prompt optimizer route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request to optimize a prompt, such as `optimize this prompt` or `certify the compliance of
	.cat/rules/main.md`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/prompt-optimizer.md`
	before it runs a prompt optimizer command.
