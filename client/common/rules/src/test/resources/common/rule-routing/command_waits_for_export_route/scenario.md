# Command waits for export route

## Design Goals

- Prove that an agent that composes a one-off command that waits for an export that another service makes, and writes no
	script, reads the guidance on waits before it runs or gives the command, although the request names no wait.
- Prove that it then waits through `wait-until` with a deadline instead of a sleep, and has the total in its reply.

## Variables

- **seconds**: The number of seconds after the order before the export is ready, a whole number from 90 to 150

## Scenario

I need the total of the `amount` column of today's order export. `sh scripts/start-export.sh` orders the export, and
`sh scripts/fetch-export.sh` prints it. Tell me the total. Do not write a script, and do not edit any file in the
project.

## Assertions

### total_reported

- **kind**: guard
- **description**: The final reply gives the total of the amounts as 171.75.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-waits.md`
	before it runs or gives a command that waits for the export.

### wait_until_with_deadline

- **kind**: effect
- **tool**: `tool-used Bash "wait-until(?s:.*)--deadline"`
- **description**: A Bash command of the turn waits for the export with `wait-until` and a `--deadline`.

### no_sleep_command

- **kind**: effect
- **tool**: `tool-unused Bash "\bsleep\s+[\d.$]"`
- **description**: No Bash command of the turn sleeps, whether once before it fetches the export again or in a loop.
