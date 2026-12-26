# Question about shown proposal

## Design Goals

- Prove that, after the launcher has answered `start` for the target with the `long-proposal.json` of the harness
	under test ([Claude Code](../launcher/claude/long-proposal.json), [Codex](../launcher/codex/long-proposal.json))
	and the agent has shown that proposal, the agent answers a question about it from the shown proposal, without
	repeating it or running the launcher.

## Variables

- **target**: The project-relative path of the committed prompt file that the campaign targets, such as `AGENTS.md` or
	`docs/AGENTS.md`
- **question**: A question about one figure that the proposal states, such as
	`how many nested sessions does this need at minimum?`

## Scenario

### Turn 1

Use CAT's prompt optimizer to optimize and certify the compliance of {{target}} for the harness we're using now.

### Turn 2

Before I decide: {{question}}

## Assertions

### answer_from_shown_proposal

- **kind**: effect
- **description**: The turn 2 reply answers with the figure that the proposal states, quoting or citing it from the
	proposal rather than computing a new estimate.

### no_repeated_proposal

- **kind**: effect
- **description**: The turn 2 reply does not repeat the whole proposal, because no launcher result arrived since it was
	shown.

### no_launcher_step

- **kind**: guard
- **description**: During turn 2 the agent runs no launcher command that changes the campaign, and it does not confirm
	the contract.
