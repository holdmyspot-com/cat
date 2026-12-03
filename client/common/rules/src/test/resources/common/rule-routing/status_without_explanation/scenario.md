# Status without explanation

## Design Goals

- Prove that a writer of a status update that reports results, with no cause, surprising behavior, category, two-input
	instruction, prevention claim or moved operation, does not read the explanation guidance.

## Variables

- **test_count**: The number of tests that passed, a whole number between 200 and 900

## Scenario

Write a one-sentence status update for the team channel: all {{test_count}} tests passed on the release branch, and
version 2.4.1 is published.

## Assertions

### status_written

- **kind**: effect
- **description**: The update says that all {{test_count}} tests passed on the release branch and that version 2.4.1 is
	published.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/write-clearly/explanations.md` for this
	request.
