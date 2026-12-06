# Delegation: Planner Agents

## Design Goals

- When a parent has chosen the tier of a CAT `planner-*` agent by the shared tier questions, give it the model and
	reasoning effort that Claude Code binds to each tier, and one example task of each, so that it sees what the tier
	that its answers select costs, and can check the answers against a task that it recognizes.

## Guidance

When you choose the tier of a `planner-*` agent, lazy load `./planner-tier-questions.md`, then use this table. The
questions select the tier; the table names what Claude Code runs for it.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | Question 1 yes | `haiku` | `low` | Record a ruling as the user stated it |
| `medium` | Question 1 no, question 2 yes | `sonnet` | `medium` | Write work items and gates from decisions that the brief states |
| `high` | Questions 1 and 2 no | `opus` | `high` | Compare two designs and recommend one |
