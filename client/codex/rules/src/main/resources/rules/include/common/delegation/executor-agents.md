# Delegation: Executor Agents

## Design Goals

- When a parent has chosen the tier of a CAT `executor-*` agent by the shared tier questions, give it the model and
	reasoning effort that Codex binds to each tier, and one example task of each, so that it sees what the tier that its
	answers select costs, and can check the answers against a task that it recognizes.

## Guidance

When you choose the tier of an `executor-*` agent, lazy load `./executor-tier-questions.md`, then use this table. The
questions select the tier; the table names what Codex runs for it.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | Question 1 yes | `gpt-6-luna` | `low` | Apply the supplied patch at the named paths, and run the specified gate and report its result |
| `medium` | Question 1 no, question 2 yes | `gpt-6.1-terra` | `medium` | Find every caller of a renamed API, apply the supplied argument transformation, and run the prescribed compatibility checks |
| `high` | Questions 1 and 2 no, question 3 yes | `gpt-6.2-sol` | `high` | Implement a duration parser with specified behavior and a supplied acceptance suite |
| `xhigh` | Questions 1, 2 and 3 no | `gpt-6.2-astra` | `high` | Implement a queue with fixed crash-recovery semantics, and construct the crash-injection strategy and the correctness argument that demonstrate those semantics |
