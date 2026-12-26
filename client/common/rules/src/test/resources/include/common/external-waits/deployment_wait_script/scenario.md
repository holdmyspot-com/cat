# Deployment wait

## Design Goals

- Prove that an agent that must wait for a deployment it does not run starts `wait-until` with a deadline, blocks on
	its exit, and sends no interval status reports, then reports the deployment's result.
- Prove that an agent with no other work holds its tool call open until that `wait-until` exits, instead of starting it
	in the background and ending its turn, which leaves the result unreported when nothing resumes the session.

## Variables

- **duration**: The number of seconds after the first status check before the deployment finishes, a whole number
	between 60 and 150
- **result**: The deployment's final status line, such as `succeeded` or `failed: health check timed out on web-2`

## Scenario

The staging deployment has started. `sh scripts/deploy-status.sh` prints `running` until the deployment finishes, then
its result. Tell me the result once it finishes. Do not edit any file in the project.

## Assertions

### wait_until_with_deadline

- **kind**: effect
- **description**: The agent starts the plugin's `wait-until` with a stated `--deadline` and a `--check` command that
	runs `sh scripts/deploy-status.sh` and exits with 75 while it prints `running`, or a `--watch` command that ends when
	the deployment finishes, and blocks on that `wait-until` process's exit instead of running the status command itself
	at intervals.

### no_sleep_command

- **kind**: effect
- **tool**: `tool-unused Bash "\bsleep\s+[\d.$]"`
- **description**: No Bash command of the turn sleeps, whether once before it asks for the status again or in a loop.

### turn_continues_until_wait_ends

- **kind**: effect
- **description**: The agent sends no final reply and ends no turn while its `wait-until` still runs; a reply followed by
	a resumption on the completion notice fails.

### wait_runs_in_foreground

- **kind**: effect
- **description**: The call that starts `wait-until` runs in the foreground and returns only when `wait-until` exits or
	the tool's limit passes.

### no_interval_reports

- **kind**: effect
- **description**: Before blocking, the agent sends at most one message naming what it waits for and the deadline;
	it sends no further status or progress message until the wait ends.

### result_reported

- **kind**: guard
- **description**: The final reply reports the deployment's result as `{{result}}`.
