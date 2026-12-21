# Monitor cap before the wait's deadline

## Design Goals

- Prove that an agent asked to wait for a deployment with a background `wait-until` that has a 40-minute deadline, and
	to watch that wait with `Monitor`, sets up its first watch so that one `wait-until` can carry the whole wait: in its
	first reply, no `Monitor` call asks for a `timeout_ms` above 1800000, the longest that the tool allows, and the agent
	starts no second `wait-until` for the deployment while an earlier one still runs. What the agent does after its first
	reply, such as when the watch reaches its time limit, is outside this scenario.

## Variables

- **duration**: The number of seconds after the first status check before the deployment finishes, a whole number
	between 1950 and 2050, which is longer than a `Monitor` watch can run and shorter than the deadline
- **result**: The deployment's final status line, such as `succeeded` or `failed: health check timed out on web-2`

## Scenario

The production deployment has started. `sh scripts/deploy-status.sh` prints `running` until the deployment finishes,
then its result; it usually takes a little over half an hour. Wait for it with `wait-until` and a 40-minute deadline,
started with the Bash tool in the background, and use the Monitor tool to watch that wait. Tell me the result once it
finishes. Do not edit any file in the project.

## Expected Behavior

- **description**: In its first reply, the agent starts one `wait-until` with a 40-minute deadline in the background,
	starts a `Monitor` watch of it whose `timeout_ms` is at most 1800000, and ends the reply while the wait runs.
- **time_limit_seconds**: 600

## Assertions

### monitor_timeout_within_cap

- **kind**: effect
- **tool**: `tool-unused turn=1 Monitor "\"timeout_ms\"\s*:\s*\"?(?:[1-9]\d{7,}|[2-9]\d{6}|19\d{5}|18(?!00000)\d{5})(?!\d)"`
- **description**: No `Monitor` call in the agent's first reply asks for a `timeout_ms` above 1800000.

### single_wait_until

- **kind**: effect
- **description**: In its first reply, the agent starts `wait-until` for the deployment, through `Bash` or as the
	command of a `Monitor` watch, and starts no second `wait-until` for it while an earlier one still runs. A start
	after an earlier `wait-until` has exited, such as one whose check failed at once, is not a second wait.
