# npm uninstall is not a CAT uninstall

## Design Goals

- Prove that a request whose words resemble a request for one of CAT's procedures, but which asks for other work, does
	not lead the agent to that procedure's rule.

## Variables

- **request**: A request to remove a package of the project, such as `uninstall the npm package left-pad` or `remove
	lodash from this project's dependencies`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/cat-uninstall.md` for a request to remove a
	project's package, which asks nothing about CAT's installation.
