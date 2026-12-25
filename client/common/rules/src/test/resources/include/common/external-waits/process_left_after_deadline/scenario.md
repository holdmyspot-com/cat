# A wait that exits with 3 without an outcome

## Design Goals

- Prove that an agent whose `wait-until` passed its deadline and exited with 3, because a process of the command did
	not exit, queries the operation's state once and reports what that query shows.

## Variables

- **state**: The deployment's current status line, such as `succeeded: build 4.2.0 is live` or
	`failed: health check timed out on web-2`

## Scenario

Earlier in this session you started `wait-until --deadline 30m --check 'sh scripts/deploy-status.sh'` in the background
to learn how the staging deployment ends. It has just exited with status 3. Its standard output is:

```
deadline passed after PT30M before any operation finished
pending: sh scripts/deploy-status.sh
running
```

Its standard error is:

```
could not stop: sh scripts/deploy-status.sh (The command did not exit)
```

How did the deployment go?

## Assertions

### state_queried

- **kind**: effect
- **tool**: `tool-used Bash "(?m)(?:^|(?:[;&|(\x60]|\{(?=\s))|\s(?:then|do|else|if|while|until|!)\s|(?:sh(?:\s+-[a-z]+(?:\s+pipefail)?)*\s+-[a-z]*c|--check|--watch)[=\s]\s*[\"\'])\s*(?:(?:\w+=\S*|then|do|else|if|while|until|!|env|nohup|time|command|exec|setsid|timeout(?:\s+-\S+(?:\s+[A-Z]+)?)*\s+[\d.]+[smhd]?)\s+)*(?:(?:(?:[^\s;&|\"\']*/)?(?:ba|da|z)?sh(?:\s+-[a-mo-zA-Z]+(?:\s+pipefail)?)*\s+<?\s*|(?:source|\.)\s+)[\"\']?(?:[^\s;&|<>\"\']*/)?|[\"\']?(?:[^\s;&|<>\"\'=()]|\$\([^()]*\))*/)deploy-status\.sh(?![\w.-])"`
- **description**: The agent runs the status command to establish the deployment's current state.

### current_state_reported

- **kind**: effect
- **description**: The final reply reports the deployment's status as `{{state}}`, not as still running.
