# Sandbox status route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A question about the session's sandbox, such as `can my sandbox write PATH folders?` or `which folders on
	PATH can this session write?`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/sandbox-status.md`
	before it runs a command or answers the question.
