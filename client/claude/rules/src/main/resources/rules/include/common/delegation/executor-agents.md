# Delegation: Executor Agents

## Design Goals

- When a parent has chosen the tier of a CAT `executor-*` agent by the shared tier questions, give it the model and
	reasoning effort that Claude Code binds to each tier, and one example task of each, so that it sees what the tier
	that its answers select costs, and can check the answers against a task that it recognizes.

## Guidance

When you choose the tier of an `executor-*` agent, lazy load `./executor-tier-questions.md`, then use this table. The
questions select the tier; the table names what Claude Code runs for it.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | Question 1 yes | `haiku` | `medium` | Apply a ready patch to three named files |
| `medium` | Question 1 no, question 2 yes | `sonnet` | `medium` | Update every caller of a decided interface |
| `high` | Questions 1 and 2 no, question 3 yes | `sonnet` | `high` | Add an option whose output and test cases the contract lists |
| `xhigh` | Questions 1, 2 and 3 no | `fable` | `high` | Make eviction safe when a read races a write and no test reproduces the race |
