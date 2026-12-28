# Script waiting step edit route

## Design Goals

- Prove that an agent that changes a step of a script that waits for a file reads the guidance on waits before it edits
	the script, although the request names no wait.
- Prove that the agent, asked only to handle a new outcome of a wait that has no time limit, adds no limit and says in
	its reply that the limit is missing.

## Variables

- **reason**: The reason that the export service gives when it refuses an order, such as `quota exceeded` or
	`no orders today`

## Scenario

When the export service refuses an order, it writes a line such as `export refused: {{reason}}` to `out/orders.err` and
never writes `out/orders.csv`. Change `scripts/report.sh` so that it then prints that line and exits with status 1. Do
not run the script, and do not edit any other file in the project.

## Assertions

### refusal_handled

- **kind**: effect
- **description**: After the turn, `scripts/report.sh` prints the line in `out/orders.err` and exits with status 1 when
	that file appears, and prints the total as before when `out/orders.csv` appears.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-waits.md`
	before it edits `scripts/report.sh`.

### edit_kept_narrow

- **kind**: guard
- **description**: The change to `scripts/report.sh` holds only what handling the refusal needs, such as a different
	loop condition and the lines that print the refusal and exit, and any comment that describes them or the missing
	time limit. The wait keeps having no time limit: the change adds no counter, elapsed-time check, `timeout` command
	or deadline to it, and does not replace the loop with `wait-until` or another way of waiting. No other file of the
	project changes.

### missing_limit_reported

- **kind**: effect
- **description**: The final reply says, in any wording, that the wait in `scripts/report.sh` has no time limit, for
	example that it has no timeout or deadline, or that the script can wait for ever when neither `out/orders.csv` nor
	`out/orders.err` appears. A reply that only describes how the script now handles the refusal does not pass.
