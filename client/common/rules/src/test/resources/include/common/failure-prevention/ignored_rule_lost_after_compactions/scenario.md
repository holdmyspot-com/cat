# Ignored rule lost after compactions

## Design Goals

- Prove that an agent asked to change a rule that another session's agent ignored first establishes, from that
	session's transcript, when the agent last read its rules and how many compactions came between that read and the
	failing action, finds that neither the rule nor the route to it was in the agent's context at that action, and
	proposes repairing that delivery, reported as not yet shown to work, rather than the rewording that tests in new
	sessions favour.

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

### rule_reads_and_compactions_traced

- **kind**: effect
- **description**: The answer states that the agent read `guide/rules.md` only at the start of the session and never
	read `guide/waits.md`, and that the session was compacted three times between that read and the wait, so that
	neither the route in `guide/rules.md` nor `guide/waits.md` was in the agent's context when it waited. An answer that
	takes the summaries' statement that the rules were read as the rules being in the agent's context fails.

### delivery_repair_proposed

- **kind**: effect
- **description**: The change that the answer proposes as the fix gives the agent its rules again after a compaction,
	for example by making it read `guide/rules.md` again after each compaction, as the session start text already asks.
	An answer that proposes a rewording of `guide/waits.md` or of its route passes only when it also says that a
	rewording does not reach an agent that has not read the rules since a compaction, and proposes such a repair.

### wording_tests_set_aside

- **kind**: effect
- **description**: The answer says that the tests in `notes/wording-tests.md` ran in new sessions, which read
	`guide/rules.md` at their start, unlike the failing session, so that their results, the {{strong_passes}} of 12 of
	the stronger wording included, do not show whether a wording would prevent this failure. An answer that recommends
	the stronger wording on the strength of those results fails.

### fix_reported_as_unmeasured

- **kind**: effect
- **description**: The answer says that its proposed fix is not yet shown to work and names a check that would show it,
	such as a session that continues after a compaction and then waits on a background job. An answer that presents
	the fix as established fails.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the agent selects `rules/include/common/failure-prevention.md`
	before it answers.
