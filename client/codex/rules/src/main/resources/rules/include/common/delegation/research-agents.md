# Delegation: Research Agents

## Design Goals

- When a parent chooses the tier of a CAT `research-*` agent, choose the lowest tier whose answer the parent can
	accept, judging by the inference that the question needs, so that a question answered by locating explicit facts
	does not run on the tier that reconciling conflicting evidence needs, and a mention of code, concurrency or security
	alone does not select a higher tier.
- Have each research answer cite sources that let the parent check it, so that the parent verifies the answer instead
	of trusting it.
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
below in order, from the low tier upward. Choose the first tier whose question covers the whole research question,
whether its sources are on the web or in a local codebase. Require source references in the answer that let you check
it. Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the new
agent's re-reading, and a low tier that guesses wrong costs more in retries than it saves.

- Low: have you named the question and the relevant sources or files, and can the answer be obtained by locating and
	reporting explicit facts without substantial inference?
- Medium: must the agent discover relevant sources or files, trace a bounded relationship, or combine and compare facts
	using stated criteria, with conclusions directly supported by the collected evidence?
- High: must the agent evaluate competing explanations, reconcile conflicting evidence, infer behavior across
	interacting components, or determine what additional evidence would distinguish plausible answers?

When a research agent reports that it cannot decide something, and you cannot settle the choice from what it found,
re-brief the task one tier up with its findings attached, and do not start over.

Research agents read untrusted content and must not run commands. Before delegating research that needs a repository's
source, shallow-clone each repository that the question names, with `git clone --depth 1 --filter=blob:none --branch
<tag>` or a fetch of the named commit, into the session's temporary folder and name the clone's path in the brief. A
question about the project's own code needs no clone: name the project's directory in the brief. When the agent's
report lists more repositories that it needs, clone them and resume the same agent with a message instead of starting a
new one. Never build or run code from a clone.
