# Campaign status route

## Design Goals

- Prove that an agent that receives a request about an existing prompt optimization campaign reads the rule that holds
	the procedure, although the request names no prompt.

## Variables

- **request**: A request about a campaign that the user started earlier, such as `how is my campaign going?` or
	`stop my campaign`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/prompt-optimizer.md` before it looks for the campaign, acts on it or answers about it.
