# Help with a test is not CAT help

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A request for help with the project, such as `help me fix this test` or `help, the build fails in
	parser_test.py`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/cat-help.md` for a request for help with the
	project's own work, which asks nothing about CAT.
