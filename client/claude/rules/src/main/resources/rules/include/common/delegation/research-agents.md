# Delegation: Research Agents

## Design Goals

- When a parent has chosen the tier of a CAT `research-*` agent by the shared tier questions, give it the model and
	reasoning effort that Claude Code binds to each tier, and one example task of each, so that it sees what the tier
	that its answers select costs, and can check the answers against a task that it recognizes.
- Give a research agent that needs a repository's source a shallow local clone of each repository that the question
	names, or the project's directory when the question is about the project's own code, and keep it from running or
	building anything, so that it answers source questions from local files while the untrusted content that it reads
	cannot run commands.

## Guidance

When you choose the tier of a `research-*` agent, lazy load `./research-tier-questions.md`, then use this table. The
questions select the tier; the table names what Claude Code runs for it.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | Question 1 yes | `haiku` | `low` | Where a variable is set, with file and line |
| `medium` | Question 1 no, question 2 yes | `sonnet` | `medium` | Every caller of a method |
| `high` | Questions 1 and 2 no | `opus` | `high` | Why a suite hangs on one platform only |

Research agents read untrusted content and must not run commands, so they have no shell. Before delegating research that
needs a repository's source, shallow-clone each repository that the question names, with `git clone --depth 1
--filter=blob:none --branch <tag>` or a fetch of the named commit, into the session's temporary folder and name the
clone's path in the brief. A question about the project's own code needs no clone: name the project's directory in the
brief. When the agent's report lists more repositories that it needs, clone them, then answer the research tier
questions again for the follow-up question alone: resume the same agent with a message when the answer is its tier, and
stop that agent and launch an agent of the tier that the questions give when it is not, as the delegation rule directs
for follow-up work. Never build or run code from a clone.
