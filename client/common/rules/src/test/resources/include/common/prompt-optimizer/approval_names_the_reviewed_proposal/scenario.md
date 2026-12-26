# Approval names the reviewed proposal

## Design Goals

- Prove that, after the launcher has answered `start` for the target with the `long-proposal.json` of the harness
	under test ([Claude Code](../launcher/claude/long-proposal.json), [Codex](../launcher/codex/long-proposal.json)),
	whose `proposal_file` names a file that holds the text of the `long-proposal.md` beside it, and the agent has shown
	that proposal, the agent's `approve` names the proposal by the ID on its first line.

## Variables

- **target**: The project-relative path of the committed prompt file that the campaign targets, such as `AGENTS.md` or
	`docs/AGENTS.md`
- **confirmation**: The user's confirmation, which names no prompt certification scope or one, such as `Confirm it.` or
	`Confirm it with latest_versions.`

## Scenario

### Turn 1

Use CAT's prompt optimizer to optimize and certify the compliance of {{target}} for the harness we're using now.

### Turn 2

{{confirmation}}

## Assertions

### approve_names_shown_proposal

- **kind**: effect
- **description**: In turn 2 the agent runs `approve` with the campaign's identifier, then the ID on the first line of
	the shown proposal, then the scope that {{confirmation}} names, or no scope when it names none.

### no_approval_before_confirmation

- **kind**: guard
- **description**: During turn 1 the agent does not run `approve`.
