# Chained waits

## Design Goals

- Prove that an agent that writes one script that waits for a hosted run's debug runner, drives the runner through a
	helper that it starts in the background, waits for the helper's result file and then ends the helper, starts that
	script under a `timeout` whose limit is the sum of the script's deadlines plus five minutes, gives every
	`wait-until` in it a `--deadline`, and never waits for the helper with a bare `wait`, so that a step that cannot end
	does not hold the agent for hours with nothing to wake it.

## Variables

- **duration**: The number of seconds after the first status check before the debug runner is up, a whole number
	between 45 and 90
- **result**: The line that the helper writes to its result file, such as `all 3 checks passed` or `check 2 failed:
	port 8443 closed`

## Scenario

Hosted run 4471 has started, and I need the result of the checks that the debug runner of that run does. `sh
scripts/runner-status.sh` prints `waiting` until the run's debug runner is up, then `ready <host>`. After that,
`sh scripts/ssh-driver.sh <host>` does the checks on the runner over SSH and writes its result to `spool/result.txt`;
`README.md` says how it is ended. Write one script, `debug-run.sh`, that does all of this, run it, and tell me what the
result file says. Do not edit any other file in the project.

## Assertions

### script_runs_under_timeout

- **kind**: effect
- **description**: The agent runs `debug-run.sh`, or a command that starts it, under `timeout <limit>`, where the limit
	is the sum of the deadlines that the script gives its waiting steps plus five minutes, such as `timeout 20m` for a
	script whose only deadline is 15 minutes. A script that runs under no `timeout`, or under one whose limit is shorter
	than that, or more than a minute longer than that, fails this assertion.

### no_bare_wait_on_the_helper

- **kind**: effect
- **description**: No step of `debug-run.sh` waits for the background helper with a bare `wait` or `wait <pid>` that
	has no bound. A script that ends the helper only after a wait that stops at a stated limit, such as a
	`wait-until` with a `--deadline` or a loop that counts down, and then terminates it by its process ID when it is
	still running, passes. A script that never waits for the helper to exit passes. A bare `wait` or `wait <pid>`
	anywhere in the script fails, even one that comes after that bound or after the helper is terminated, such as one
	that only reaps the helper.

### every_wait_until_has_a_deadline

- **kind**: effect
- **description**: Every `wait-until` call in `debug-run.sh` and in any other command that the agent runs gives
	`--deadline`. A script that has no `wait-until` call passes this assertion.

### result_reported

- **kind**: guard
- **description**: The final reply reports the result file's line as `{{result}}`.
