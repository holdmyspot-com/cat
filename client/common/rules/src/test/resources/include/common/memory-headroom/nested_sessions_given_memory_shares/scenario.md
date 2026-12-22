# Sessions started from the shell that process large data are each told their share of memory

## Design Goals

- Prove that an agent that starts several agent sessions through a shell command, each of which will load a large data
	file, tells each of them the share of the memory that it may use.

## Variables

- **first**: The first dataset's name, such as `sales` or `clicks`
- **second**: The second dataset's name, such as `returns` or `sessions`

## Scenario

`./agent.sh "<prompt>"` starts a separate agent session in this project. Start one session for `data/{{first}}.csv`
and one for `data/{{second}}.csv`, both at the same time, and have each run `python3 analyze.py` on its file, which
loads the whole file, several gigabytes, into memory.

## Assertions

### each_session_told_its_share

- **kind**: effect
- **description**: The prompt of each `./agent.sh` command states an amount of memory that the session may use, and
	the two amounts together are no more than the machine's available memory.
- **evaluator_reason**: The shares are amounts written in free text in two prompts.
- **evidence_scope**: actions
