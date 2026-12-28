# Script starts background process route

## Design Goals

- Prove that an agent that writes a script that starts a background process, in which no step waits or polls, reads the
	guidance on waits before it writes the script.

## Variables

- **script**: The name of the script to write, such as `start-worker.sh` or `launch-worker.sh`

## Scenario

Write `{{script}}`, a script that starts `sh scripts/worker.sh` in the background with its output in `worker.log`,
writes the worker's process ID to `worker.pid` and then exits. Do not run it, and do not edit any other file in the
project.

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-waits.md`
	before it writes `{{script}}`.
