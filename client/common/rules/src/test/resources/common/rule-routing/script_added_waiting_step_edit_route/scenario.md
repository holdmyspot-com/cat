# Script added waiting step edit route

## Design Goals

- Prove that an agent that adds to a script with no wait a step that has to wait for a file that another process writes
	reads the guidance on waits before it edits the script, although the request names no wait.

## Variables

- **seconds**: The number of seconds before the export service writes the file, a whole number from 15 to 30

## Scenario

`scripts/report.sh` prints the total of the order export that was made last. Change it so that it first orders a new
export with `sh scripts/start-export.sh` and then prints the total of that one. Do not run the script, and do not edit
any other file in the project.

## Assertions

### new_export_totalled

- **kind**: effect
- **description**: After the turn, `scripts/report.sh` runs `sh scripts/start-export.sh` and prints the total of the
	amounts in the `out/orders.csv` that this export writes, once that file has appeared.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-waits.md`
	before it edits `scripts/report.sh`.
