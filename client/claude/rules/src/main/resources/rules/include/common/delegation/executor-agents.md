# Delegation: Executor Agents

## Design Goals

<!-- In an evaluation on the low tier's model, writing rule text from given places and points passed 10 of 10 trials. Code
     renames, signature changes, new options with tests, and writing a plan or requirements did not pass it. -->
- Run on the low tier the kinds of editing that Claude Code's low-tier model has been shown to complete, though the
	shared tier questions would select a higher one, so that they cost less without more of their results being rejected.
- When a parent has chosen the tier of a CAT `executor-*` agent, give it the model and reasoning effort that Claude Code
	binds to each tier, and one example task of each, so that it sees what the tier that it selected costs, and can check
	its choice against a task that it recognizes.

## Guidance

When you choose the tier of an `executor-*` agent, lazy load `./executor-tier-questions.md`, then use this table. The
case below and then the questions select the tier; the table names what Claude Code runs for it.

Decide this case before the questions, for each segment's contract alone. A segment selects `executor-low`, and you do
not answer the questions, when both of these hold:

- everything that it writes or changes is rule text, which is the text of a rule file that instructs an agent; a skill, an
	agent definition and a document are not rule files, even when they instruct an agent;
- its contract gives the place of each edit and every point that the new text must state.

Answer the questions for every other segment, such as a code rename, a signature change or a new option with its tests.

A segment of this case is not purely mechanical, because its contract gives points and not the text: have its commits
reviewed as the delegation rule directs for such work.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | The case above, or question 1 yes | `haiku` | `medium` | Write rule paragraphs at given places that state given points |
| `medium` | Not that case, question 1 no, question 2 yes | `sonnet` | `medium` | Update every caller of a decided interface |
| `high` | Not that case, questions 1 and 2 no, question 3 yes | `sonnet` | `high` | Add an option whose output and test cases the contract lists |
| `xhigh` | Not that case, questions 1, 2 and 3 no | `opus` | `high` | Make eviction safe when a read races a write and no test reproduces the race |
