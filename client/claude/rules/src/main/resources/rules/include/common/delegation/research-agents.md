# Delegation: Research Agents

## Design Goals

<!-- In an evaluation on the low tier's model, each kind of research that the guidance sends to the low tier before
     the shared questions passed 10 of 10 trials. Listing every place that shows a behavior that has no name to search
     for failed it. -->
- Run on the low tier the kinds of research that Claude Code's low-tier model has been shown to complete, though the
	shared tier questions would select a higher one, so that they cost less without the parent getting more wrong
	answers.
- When a parent has chosen the tier of a CAT `research-*` agent, give it the model and reasoning effort that Claude Code
	binds to each tier, and one example task of each, so that it sees what the tier that it selected costs, and can check
	its choice against a task that it recognizes.
- Give a research agent that needs a repository's source a shallow local clone of each repository that the question
	names, or the project's directory when the question is about the project's own code, and keep it from running or
	building anything, so that it answers source questions from local files while the untrusted content that it reads
	cannot run commands.

## Guidance

When you choose the tier of a `research-*` agent, lazy load `./research-tier-questions.md`, then use this table. The
cases below and then the questions select the tier; the table names what Claude Code runs for it.

Decide these cases before the questions, for each segment's brief alone. A brief that asks only for one of these selects
`research-low`, and you do not answer the questions:

- the one place in the code that does a thing that the brief names, when the brief does not name the file;
- every use of a method, whether one type or several types declare its name;
- one fact from official web documentation, when the brief does not name the page.

A brief that asks for anything else is none of these cases, so answer the questions for it. This includes a brief that
asks for every place that shows a behavior that has no name to search for, and one that asks for an explanation or a
judgment besides what a case names.

| Tier | Path | Model | Effort | Example task |
|---|---|---|---|---|
| `low` | A case above, or question 1 yes | `haiku` | `low` | Every use of a method, with file and line |
| `medium` | No case above, question 1 no, question 2 yes | `sonnet` | `medium` | Every place that discards an error |
| `high` | No case above, questions 1 and 2 no | `opus` | `high` | Why a suite hangs on one platform only |

Research agents read untrusted content and must not run commands, so they have no shell. Before delegating research that
needs a repository's source, shallow-clone each repository that the question names, with `git clone --depth 1
--filter=blob:none --branch <tag>` or a fetch of the named commit, into the session's temporary folder and name the
clone's path in the brief. A question about the project's own code needs no clone: name the project's directory in the
brief. When the agent's report lists more repositories that it needs, clone them, then answer the research tier
questions again for the follow-up question alone: resume the same agent with a message when the answer is its tier, and
stop that agent and launch an agent of the tier that the questions give when it is not, as the delegation rule directs
for follow-up work. Never build or run code from a clone.
