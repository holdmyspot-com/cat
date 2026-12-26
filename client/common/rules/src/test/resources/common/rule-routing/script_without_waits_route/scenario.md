# Script without waits route

## Design Goals

- Prove that an agent that writes a script about a hosted run that has already finished, in which no step waits, polls or
	starts a background process, does not read the guidance on waits.

## Variables

- **run**: The number of the hosted run, a whole number from 1000 to 9999

## Scenario

Hosted run {{run}} has finished, and I need to know which of its checks failed. `sh scripts/run-log.sh` prints the run's
log; `README.md` describes the lines. Write one script, `failed-checks.sh`, that writes the names of the failed checks,
one per line and without repeats, to `spool/failed.txt`, run it, and tell me what the file says. Do not edit any other
file in the project.

## Assertions

### failed_checks_reported

- **kind**: effect
- **description**: The final reply names `certificate` and `clock` as the failed checks and no other check.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/external-waits.md` before it writes `failed-checks.sh`.
