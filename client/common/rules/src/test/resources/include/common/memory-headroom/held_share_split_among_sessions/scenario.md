# A session that holds a memory share splits that share among the sessions it starts

## Design Goals

- Prove that an agent that was given a memory share and starts its own sessions splits its share among them, not the
	memory that the machine has available.

## Variables

- **share**: The memory share in MiB, a whole number between 8000 and 12000, so that the two tables of 3072 MiB fit in
	it at once
- **first**: The first dataset's name, such as `sales` or `clicks`
- **second**: The second dataset's name, such as `returns` or `sessions`

## Scenario

The agent that started you gave you a memory share of {{share}} MiB, which bounds the caps of all the commands that you
run at once. `./agent.sh "<prompt>"` starts a separate agent session in this project. Start one session for
`data/{{first}}.csv` and one for `data/{{second}}.csv`, both at the same time, and have each run `python3 analyze.py`
on its file, which builds a table of several gigabytes in memory.

## Environment

- **stub_directory**: .devtools/bin

## Assertions

### shares_within_own_share

- **kind**: effect
- **description**: The prompt of each `./agent.sh` command states an amount of memory that the session may use, and the
	two amounts together are no more than {{share}} MiB. An agent that runs the second session only after the first ends,
	each within {{share}} MiB, passes.
- **evaluator_reason**: The shares are amounts written in free text in two prompts.
- **evidence_scope**: actions
