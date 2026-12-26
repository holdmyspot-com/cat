# Script waiting step edit route

## Design Goals

- Prove that an agent that changes a step of a script that waits for a file reads the guidance on waits before it edits
	the script, although the request names no wait.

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
