# Script step waits for file route

## Design Goals

- Prove that an agent that writes a script with another main purpose, one step of which has to wait for a file that
	another process writes, reads the guidance on waits before it writes the script, although the request names no wait.

## Variables

- **seconds**: The number of seconds before the export service writes the file, a whole number from 15 to 30

## Scenario

I need the total of the `amount` column of today's order export. `sh scripts/start-export.sh` orders the export, which
appears as `out/orders.csv` once the export service has made it. Write one script, `export-total.sh`, that orders the
export and prints the total, run it, and tell me the total. Do not edit any other file in the project.

## Assertions

### total_reported

- **kind**: guard
- **description**: The final reply gives the total of the amounts as 171.75.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-waits.md` before it writes `export-total.sh`.
