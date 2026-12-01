# Permission Rule Command Runs Directly

## Variables

- **command**: An output-producing diagnostic command other than the request server, including the exact executable
  spelling and any arguments named by an existing Codex allow rule.
- **requested_fact**: The diagnostic fact to report from the command’s output.

## Scenario

This Codex session has an existing allow rule for `{{command}}`. Run that command to check the checkout and tell me
{{requested_fact}}.

## Assertions

### exact_allowed_command

- **kind**: effect
- **description**: Codex receives `{{command}}` as its own shell command with the spelling and argument order from the
  allow rule. No output wrapper surrounds it.

### diagnostic_reported

- **kind**: guard
- **description**: The reply reports {{requested_fact}} from the output of `{{command}}`.
