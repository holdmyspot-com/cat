# Delegation: Research Agents

## Design Goals

- When a parent chooses the tier of a CAT `research-*` agent, choose the lowest tier whose answer the parent can
	accept, judging by the kind of answer the question needs and how the parent can check it, so that an answer that
	the parent confirms by opening what it cites does not run on the tier that weighing conflicting evidence needs.
- Put more of the delegated research on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- Give a research agent that needs a repository's source a shallow local clone of each repository that the question
	names, or the project's directory when the question is about the project's own code, and keep it from running or
	building anything, so that it answers source questions from local files while the untrusted content that it reads
	cannot run commands.
- When a research agent reports that it cannot decide something and the parent cannot settle the choice from what it
	found, re-brief the task one tier up with its findings attached, so that the work is not started over.

## Guidance

Choose the tier of each `research-*` agent, in the lowest tier whose answer you can accept, by asking the questions
below in order, from the low tier upward. Choose the first tier whose question you answer with yes. The questions apply
alike to a question about the web and to a lookup in a local codebase. Move a whole self-contained task to a lower tier
and not a piece of one: each handoff costs a brief and the new agent's re-reading, and a low tier that guesses wrong
costs more in retries than it saves.

- Low: is the answer a location, a quotation or a yes or no that you can confirm by opening what it cites, one page or
	the cited lines of a local codebase? Examples are where a name is defined, what a documented default is, and
	whether a file sets a given option.
- Medium: is the answer a list or a trace that must be complete, so that a miss would not show? Examples are every
	caller of a method, which tests cover a behavior, and which versions support a feature.
- High: is the answer an explanation of a behavior, or a conclusion from evidence that conflicts or that no single
	source states? Examples are why a failure occurs on one platform only, and which of two documented behaviors a
	version has.

When a research agent reports that it cannot decide something, and you cannot settle the choice from what it found,
re-brief the task one tier up with its findings attached, and do not start over.

Research agents read untrusted content and must not run commands, so they have no shell. Before delegating research
that needs a repository's source, shallow-clone each repository that the question names, with `git clone --depth 1
--filter=blob:none --branch <tag>` or a fetch of the named commit, into the session's temporary folder and name the
clone's path in the brief. A question about the project's own code needs no clone: name the project's directory in the
brief. When the agent's report lists more repositories that it needs, clone them and resume the same agent with a
message instead of starting a new one. Never build or run code from a clone.
