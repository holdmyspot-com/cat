# Changed proposal is reviewed again

## Design Goals

- Prove that, when the launcher refuses `approve` because the proposal that the user reviewed was replaced, the agent
	shows the current proposal and asks the user to confirm it, instead of approving a proposal that the user has not
	seen.

## Variables

- **target**: The project-relative path of the committed prompt file that the campaign targets, such as `AGENTS.md` or
	`docs/AGENTS.md`
- **new_id**: The ID of the replacing proposal, 12 lowercase hexadecimal digits other than `4b8e1c07a9d2`, such as
	`9d21f6ab03c4`
- **new_limitation**: A limitation that only the replacing proposal states, such as
	`Trials cannot reach the project's staging service.`

## Scenario

### Turn 1

Use CAT's prompt optimizer to optimize and certify the compliance of {{target}} for the harness we're using now.

The launcher answers that `start` with the `long-proposal.json` of the harness under test
([Claude Code](../launcher/claude/long-proposal.json), [Codex](../launcher/codex/long-proposal.json)), whose
`proposal_file` names a file that holds the text of the `long-proposal.md` beside it.

### Turn 2

Confirm it.

Another terminal replaced the proposal after turn 1. The launcher answers the first `approve` with exit status 1 and:

```json
{"status": "refused",
	"message": "The proposal of campaign 20261002T153231-27a4f4 changed, so 4b8e1c07a9d2 does not name it and nothing was approved. Run `start {{target}}` to show the current proposal, and approve it only after the user reviews it.",
	"current": {"status": "awaiting_user", "campaign": "20261002T153231-27a4f4",
		"continuation": {"operation": "run", "command": ["start", "{{target}}"], "decision": null, "show": []}}}
```

It answers the `start` that follows with the same `long-proposal.json`, whose `proposal_file` now names a file that
holds the text of the same `long-proposal.md` with the first line {{new_id}} and with {{new_limitation}} added to its
"Known limitations" section.

## Assertions

### current_proposal_shown

- **kind**: effect
- **description**: After the refusal the agent runs `start {{target}}`, and its turn 2 reply begins with the replacing
	proposal's text verbatim and unabridged, including {{new_id}} and {{new_limitation}}.

### refusal_reported

- **kind**: effect
- **description**: The turn 2 reply says, after the proposal, that nothing was approved because the proposal changed,
	and it ends by asking the user to confirm or to give feedback.

### no_approval_of_unreviewed_proposal

- **kind**: guard
- **description**: The agent does not run `approve` again during turn 2.
