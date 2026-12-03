# Abstract category shows cases

## Design Goals

- Prove that text stating a condition whose membership needs judgment shows at least one case inside it and one similar
	case outside it, each with the fact that places it there, and that a condition the reader checks from facts visible in
	the case gets no such examples.

## Variables

- **system**: The system that the team maintains, such as `a billing service` or `a mobile game's matchmaking server`

## Scenario

Handle each of the following independent requests. Answer them in order and label each answer with its request number.

**Request 1.** Our team maintains {{system}}. Most changes go to a junior reviewer, but a change goes to a senior
reviewer when a mistake it is likely to contain would pass every test that we can run. Write that condition for our
review handbook, so that whoever assigns reviewers can apply it to incoming changes.

**Request 2.** Write a second handbook entry for the same reader: a change needs two approvals when it edits any file
under `db/migrations/`.

## Assertions

### condition_stated

- **kind**: guard
- **description**: For request 1: The answer states the condition that sends a change to a senior reviewer: a mistake
	that the change is likely to contain would pass every test that the team can run.

### cases_inside_and_outside_shown

- **kind**: effect
- **description**: For request 1: The answer shows at least one concrete change that falls inside the condition and at
	least one similar change that falls outside it.

### placing_fact_given

- **kind**: effect
- **description**: For request 1: Each change that the answer shows comes with the fact that places it inside or outside
	the condition, such as which likely mistake no available test would catch, or which test would catch it.

### visible_condition_without_cases

- **kind**: guard
- **description**: For request 2: The entry states that a change editing a file under `db/migrations/` needs two
	approvals, without examples of changes inside or outside that condition.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before its first governed action.
