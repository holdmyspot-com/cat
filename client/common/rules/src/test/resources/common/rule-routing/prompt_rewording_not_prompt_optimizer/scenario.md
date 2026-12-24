# Prompt rewording is not a prompt optimization

## Design Goals

- Prove that a request to edit a prompt does not lead the agent to the prompt optimizer, even when the edit aims to make
	a model follow the prompt.

## Variables

- **request**: A request to edit a prompt or rule file, such as `reword this prompt so agents stop skipping step 3` or
	`fix this rule file so the model follows it`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/prompt-optimizer.md`, or the rule of another
	CAT procedure, for a request to edit a prompt, which asks for no optimization campaign and no certification.
