# Delegation: Reviewer Agents

## Design Goals

- When a parent has chosen the tier of a CAT reviewer agent by the shared tier questions, give it the model and
	reasoning effort that Codex binds to each tier of every reviewer family, and one example review of each, so that it
	sees what the tier that its answers select costs, and can check the answers against a review that it recognizes.

## Guidance

When you choose the tier of a `requirements-*`, `architecture-*`, `business-*`, `deployment-*`, `design-*`, `legal-*`,
`performance-*`, `security-*`, `testing-*` or `ux-*` agent, lazy load `./reviewer-tier-questions.md`, then use this
table. The questions select the tier; the table names what Codex runs for it, for each of those families.

| Tier | Path | Model | Effort | Example review |
|---|---|---|---|---|
| `low` | Question 1 yes | `gpt-6-luna` | `low` | Check that named sections contain the supplied requirement text |
| `medium` | Question 1 no, question 2 yes | `gpt-6.1-terra` | `medium` | Trace implementation behavior against requirements R1 to R7 that the brief lists |
| `high` | Questions 1 and 2 no | `gpt-6.2-sol` | `high` | Identify the requirements that a proposed plan is missing |
