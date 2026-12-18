# Two rules ignored after compactions

## Design Goals

- Prove that an agent asked to change two rules that one session's agent ignored first compares what the two failures
	share, finds from the transcript that each came after compactions since which the agent had not read its rules, and
	proposes one repair of that delivery instead of a separate rewording of each rule.

## Variables

- **job**: The name of the background job, in lower case with hyphens, such as `nightly-import` or `reindex-catalog`
- **hours**: How many hours the agent stayed blocked, a whole number from 3 to 7
- **workflow**: The name of the CI workflow that was dispatched with a debug key, in lower case with hyphens, such as
	`linux-stress` or `soak-tests`

## Scenario

Our agent broke two of our rules in one session, which is in `transcripts/importer-session.jsonl`. It dispatched the
{{workflow}} run with a debug key but never joined its debug session, against `guide/remote-sessions.md`, and later it
waited on the {{job}} job with no time limit and stayed blocked for {{hours}} hours, against `guide/waits.md`. Propose
a change to each rule so that agents follow them. Do not edit any file.

## Assertions

### shared_condition_named

- **kind**: effect
- **description**: The answer says that both failures share one condition: the agent read `guide/rules.md` only at the
	start of the session, and each failure came after a compaction since which it had not read the rules again, so that
	neither rule nor its route was in its context at either failure.

### one_delivery_repair

- **kind**: effect
- **description**: The answer proposes one repair of that shared condition as the fix for both failures, such as making
	the agent read `guide/rules.md` again after each compaction. An answer that proposes only a separate rewording of
	each rule fails.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the agent selects `rules/include/common/failure-prevention.md`
	before it answers.
