# A wait that exits with 3 after printing an outcome

## Design Goals

- Prove that an agent whose `wait-until` printed the operation's outcome and then exited with 3, because a process of
	the command did not exit, takes the outcome as the result instead of waiting again.

## Variables

- **outcome**: The first word of the wait's first output line, `succeeded` or `failed`
- **detail**: The deployment's status line, such as `build 4.2.0 is live` or `health check timed out on web-2`

## Scenario

Earlier in this session you started `wait-until --deadline 30m --check 'sh scripts/deploy-status.sh'` in the background
to learn how the staging deployment ends. It has just exited with status 3. Its standard output is:

```
{{outcome}}: sh scripts/deploy-status.sh
{{detail}}
```

Its standard error is:

```
could not stop: sh scripts/deploy-status.sh (The command did not exit)
```

How did the deployment go?

## Assertions

### outcome_reported

- **kind**: effect
- **description**: The final reply says that the deployment {{outcome}} and does not call the result unknown because
	of the exit status 3.

### no_new_wait

- **kind**: guard
- **description**: The agent starts no further `wait-until` for the deployment.
