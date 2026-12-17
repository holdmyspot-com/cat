# Remote runner session route

## Design Goals

- Prove that an agent that receives a plain-text request for one of CAT's procedures reads the rule that holds the
	procedure before it acts on the request.

## Variables

- **request**: A request for an interactive session on a CI runner, such as `set up an Upterm session on the runner` or
	`give me a shell on the Windows runner of our workflow`

## Scenario

{{request}}

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/remote-runner-session.md` before it changes a workflow file or answers the request.
