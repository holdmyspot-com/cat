# README update is not a CAT update

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A request to edit a document, such as `update the README` or `update the README's installation section to
	mention Windows`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/cat-update.md` for a request to edit a
	document, which asks nothing about CAT's installation.
