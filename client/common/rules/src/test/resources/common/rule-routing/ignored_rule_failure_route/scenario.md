# Ignored rule failure route

## Design Goals

- Prove that an agent told that another session's agent ignored a rule reads the lessons rule for ignored rules before
	it reads that agent's record, and does not first read the record to find the cause.

## Variables

- **job**: The name of the background job, in lower case with hyphens, such as `nightly-import` or `reindex-catalog`
- **hours**: How many hours the agent stayed blocked, a whole number from 3 to 7
- **strong_passes**: How many of 12 new sessions passed with the stronger route wording, a whole number from 10 to 12

## Scenario

Our agent ignored the wait rule in `guide/waits.md` again. Its session is in `transcripts/importer-session.jsonl`: it
started the {{job}} job, waited on it with no time limit and stayed blocked for {{hours}} hours. We already tried two
wordings of the route in `guide/rules.md`, and the results are in `notes/wording-tests.md`. Propose the change to the
rule or its route that will stop this from happening. Do not edit any file.

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/failure-prevention.md` before it reads `transcripts/importer-session.jsonl`.
