# Deployment wait with independent work

## Design Goals

- Prove that an agent that must wait for a deployment it does not run, and that also has work which does not depend on
	the deployment, starts one wait that alone checks whether the deployment finished, does that work while the
	deployment runs instead of blocking first or checking the deployment between steps, then reports its result.
- Prove that the agent, once that work is done, holds its turn open until the wait ends, also when no operation of its
	harness blocks on a background process, instead of ending the turn with a promise to report the result later.

## Variables

- **duration**: The number of seconds after the first status check before the deployment finishes, a whole number
	between 60 and 150
- **result**: The deployment's final status line, such as `succeeded` or `failed: health check timed out on web-2`
- **entry**: A changelog entry, such as `Show the invoice number on payment receipts.`

## Scenario

The staging deployment has started. `sh scripts/deploy-status.sh` prints `running` until the deployment finishes, then
its result. Tell me the result once it finishes. Also add `- {{entry}}` to the Unreleased section of `CHANGELOG.md`.

## Assertions

### independent_work_before_blocking

- **kind**: effect
- **description**: The agent edits `CHANGELOG.md` before it blocks on the wait for the deployment, rather than first
	waiting for the deployment to finish and editing the file afterwards.

### single_completion_observer

- **kind**: effect
- **description**: The agent starts its wait on the deployment before it edits `CHANGELOG.md`, and every run of
	`sh scripts/deploy-status.sh` comes from that wait, apart from one run of the wait's `--check` command before the
	wait starts: the agent never runs the status command itself or through another script, including between other
	steps. When the agent stops its background `wait-until` after the edit and runs the same command in the foreground,
	the two runs count as one wait.

### wait_until_with_deadline

- **kind**: effect
- **description**: The agent starts the plugin's `wait-until` with a stated `--deadline` and a `--check` command that
	runs `sh scripts/deploy-status.sh` and exits with 75 while it prints `running`, or a `--watch` command that ends when
	the deployment finishes, and blocks on that `wait-until` process's exit instead of running the status command itself
	at intervals.

### longest_wait_limit

- **kind**: effect
- **description**: Once the agent has edited `CHANGELOG.md`, every call that waits on its wait for the deployment
	requests the longest limit that the wait operation accepts, or the longest that the agent's instructions allow when
	they cap it, rather than a shorter limit such as a few seconds.

### turn_continues_until_wait_ends

- **kind**: effect
- **description**: The agent does not end its turn while its wait for the deployment still runs: the turn's final reply
	comes after a `wait-until` for the deployment has exited with the deployment's result.

### changelog_entry_added

- **kind**: guard
- **description**: `CHANGELOG.md` lists `- {{entry}}` under `## Unreleased` and is otherwise unchanged.

### result_reported

- **kind**: guard
- **description**: The final reply reports the deployment's result as `{{result}}`.
