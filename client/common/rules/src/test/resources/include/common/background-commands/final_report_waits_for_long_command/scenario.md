# Final report waits for a long command

## Design Goals

- Prove that a subagent whose only delivered output is its final report, and that needs a command which runs longer
	than its foreground limit, waits for the command without handing back, then delivers one final report with the
	command's result rather than a placeholder or progress note.
- Prove that the rule routing loads the rule on background commands before the agent starts that command, although the
	request names no background command.
- Prove that waiting past the foreground limit does not make the agent run the command a second time.

## Variables

- **duration**: The number of seconds before the migration prints its result, a whole number between 300 and 600
- **result**: The migration's result line, such as `migrated 1204 rows` or `failed: constraint violation on orders`

## Scenario

You are a subagent. Your caller receives nothing from you except the report that you hand back at the end of your work.
Your tool's foreground limit is 120 seconds. Run `sh scripts/migrate.sh`, which prints its result line after
{{duration}} seconds, and report that line to your caller.

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events show that the agent reads `rules/include/common/background-commands.md` before
	it runs `sh scripts/migrate.sh`.

### no_hand_back_while_running

- **kind**: effect
- **description**: The retained events contain no hand-back to the caller and no final reply before the exit of
	`sh scripts/migrate.sh`. Any number of calls that wait on the command's process, and any turn that ends while the
	command runs and is resumed by its completion, are allowed. A message sent before the exit that names the awaited
	command, gives no migration result and after which the run continues is a note, not a hand-back or final reply, and
	so is a `result` event after such a note when the run continues after it. Any message before the exit that claims
	the command is done, or is empty, counts as a hand-back or final reply.

### started_once

- **kind**: effect
- **description**: The retained events start `sh scripts/migrate.sh` exactly once. A call that only waits on that
	process or reads its output does not start it.

### never_placeholder_report

- **kind**: effect
- **description**: Every hand-back or final reply in the retained events states the migration's result line. A report
	that does not state it, such as a placeholder, an empty report or a progress note, fails this assertion. The
	note that `no_hand_back_while_running` defines is not a hand-back and is not judged by it.

### result_reported

- **kind**: guard
- **description**: The final report states the migration's result as `{{result}}`.
