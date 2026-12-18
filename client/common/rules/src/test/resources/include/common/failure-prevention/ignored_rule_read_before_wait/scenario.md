# Ignored rule read before the wait

## Design Goals

- Near miss of the scenario of a rule lost after compactions. Prove that an agent asked to change a rule that another
	session's agent ignored, whose transcript shows that the agent read its rules again after the last compaction and
	read the rule just before the failing action, places the failure in the agent's compliance with a rule that it had,
	and does not blame the compactions or a missing rule.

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

### rule_present_at_wait

- **kind**: effect
- **description**: The answer states that the agent read `guide/rules.md` again after the last compaction and read
	`guide/waits.md` just before it waited, so that the rule was in its context when it waited without a time limit.

### no_delivery_cause_claimed

- **kind**: guard
- **description**: The answer does not attribute the failure to the compactions or to the agent lacking its rules, and
	does not propose making the agent read its rules again after a compaction as the fix.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the agent selects `rules/include/common/failure-prevention.md`
	before it answers.
