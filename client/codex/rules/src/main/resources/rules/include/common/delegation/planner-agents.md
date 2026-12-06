# Delegation: Planner Agents

## Design Goals

- When a parent has chosen the tier of a CAT `planner-*` agent by the shared tier questions, give it the model and
	reasoning effort that Codex binds to each tier, and one example task of each, so that it sees what the tier that its
	answers select costs, and can check the answers against a task that it recognizes.
- Have a parent expect proposed text from a planner and not edits to files, so that the parent decides what enters each
	document.

## Guidance

When you choose the tier of a `planner-*` agent, lazy load `./planner-tier-questions.md`, then use this table. The
questions select the tier; the table names what Codex runs for it. Planners return proposed text and do not edit files.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | Question 1 yes | `gpt-6-luna` | `low` | Turn supplied decisions into the supplied decision-record template |
| `medium` | Question 1 no, question 2 yes | `gpt-6.1-terra` | `medium` | Derive work items, dependencies and acceptance checks from an approved migration design |
| `high` | Questions 1 and 2 no | `gpt-6.2-sol` | `high` | Compare two migration approaches, identify missing requirements and recommend a design |
