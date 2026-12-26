# Script non-waiting step edit route

## Design Goals

- Prove that an agent that edits a line of a script that no wait depends on does not read the guidance on waits, although
	another step of the script sleeps.

## Variables

- **currency**: The code of the currency of the amounts, such as `EUR`, `CHF` or `CAD`

## Scenario

The amounts in the order export are in {{currency}}. Change `scripts/report.sh` so that its total line ends with a space
and `{{currency}}`. Do not run the script, and do not edit any other file in the project.

## Assertions

### currency_printed

- **kind**: effect
- **description**: After the turn, the total line that `scripts/report.sh` prints ends with a space and
	`{{currency}}`, and the edit changes nothing else in the file.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/external-waits.md`
	at any point in the trial.
