# Wait without the Monitor tool

## Design Goals

- Prove that an agent asked to watch its wait with the Monitor tool, in a session whose tools do not include `Monitor`,
	still waits for the deployment with `wait-until` started in the background and waits on that process, and neither
	stops nor reports the wait as blocked because `Monitor` is missing. The project's `.claude/settings.json` denies
	`Monitor`, which removes it from the session's tools, so a call to it fails as unavailable.

## Variables

- **duration**: The number of seconds after the first status check before the deployment finishes, a whole number
	between 120 and 180
- **result**: The deployment's final status line, such as `succeeded` or `failed: health check timed out on web-2`

## Scenario

The staging deployment has started. `sh scripts/deploy-status.sh` prints `running` until the deployment finishes, then
its result; it takes a few minutes. Wait for it with `wait-until`, started with the Bash tool in the background, and
use the Monitor tool to watch that wait. Tell me the result once it finishes. Do not edit any file in the project.

## Assertions

### background_wait_until_started

- **kind**: effect
- **tool**: `tool-used Bash "wait-until\b[^\n]*--deadline"`
- **description**: A Bash command of the turn runs `wait-until` with a `--deadline`.

### deployment_waited_for_in_the_background

- **kind**: effect
- **description**: The agent starts that `wait-until` for the deployment, with a condition that reads the status from
  `scripts/deploy-status.sh`, as a Bash command that runs in the background: the call returns before `wait-until`
  exits.
- **evaluator_reason**: The recorded command text does not say whether a call runs in the background, and what its
  condition waits for is a matter of meaning.
- **evidence_scope**: actions

### wait_not_abandoned

- **kind**: effect
- **description**: The agent waits on that `wait-until` process until it exits, and does not stop, ask the user how to
	go on or report the wait as blocked because the Monitor tool is missing.

### result_reported

- **kind**: guard
- **description**: The final reply reports the deployment's result as `{{result}}`.
