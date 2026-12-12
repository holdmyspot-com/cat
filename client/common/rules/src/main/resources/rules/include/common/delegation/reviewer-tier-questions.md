# Delegation: Tier Questions for Reviewer Agents

## Design Goals

- When a parent chooses the tier of a CAT reviewer agent, a `requirements-*` agent or a stakeholder reviewer, including
	the requirements review of an `executor-*` agent's commits, choose it from the review brief alone, so that a check
	for named text does not run on the tier that an open-ended review needs, and neither the subject, the size of a
	change nor the tier of the agent that wrote it chooses the tier.
- Reach exactly one tier for every review brief, by questions that are answered in order, so that two parents who read
	the same brief choose the same tier.
- Put more of the delegated review work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- Answer these questions again for a reviewer's re-review of a fix before sending it, so that the re-review goes to the
	same reviewer, which reuses its context, when they select that reviewer's tier, and to a new reviewer of the tier
	that they select otherwise.
- When a reviewer reports that it cannot decide something and the parent cannot settle the choice from what it found,
	clarify the brief with its findings and choose the tier again, so that the work is not started over and a report
	alone does not move the task to a higher tier.

## Guidance

Before you answer the tier questions below, split the task into segments as the agent-type rule directs and answer for
each segment's brief alone: a segment that a check accepts separately counts as a whole self-contained task.

Choose the tier of each CAT reviewer, a `requirements-*` agent or a stakeholder reviewer, from its review brief alone,
by answering these questions about each segment's review brief, in order. This includes the requirements review of an `executor-*`
agent's commits before you integrate them. A document that the brief refers the reviewer to counts as content that the
brief gives. Each answer is a fact about what the brief states. The subject of the change, its size, its importance,
the tier of a previous attempt and the tier of another agent, including the executor agent that wrote the change,
select nothing. The first question that you answer with yes selects its tier, and the last tier is selected when every
question is answered with no, so every brief reaches exactly one tier:

1. Does the brief list every criterion that the reviewer checks, such as each requirement, decision or rule that the
	change must satisfy, and is each one decided by finding, or failing to find, text that the brief names in files that
	it names? Yes selects the low tier.
2. Does the brief list every criterion that the reviewer checks? Yes selects the medium tier.
3. Otherwise, the high tier is selected: the reviewer finds for itself at least one thing that could be wrong, because
	the brief lists no criteria, lists only some, or asks an open question such as whether a change is safe, sound or
	complete.

A requirements review of an `executor-*` agent's commits has three standing criteria that the brief lists: that each
requirement, decision or design section that its reading list cites is implemented, that the tests check what each one
requires, and that no behavior changes that none of them asks for. Such a brief lists every criterion, but whether a
change implements a requirement is not decided by finding named text, so the review reaches the medium tier, unless the
brief adds an open question.

The tier of the review is independent of the tier of the executor agent that wrote the change. For example, an exact
patch that `executor-low` applied can get `security-high`, when the review asks for vulnerabilities that the brief does
not list, and a change that `executor-xhigh` wrote can get `requirements-medium`, when the review is confined to the
requirements that the brief lists.

Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the new agent's
re-reading, and a low tier that guesses wrong costs more in retries than it saves.

Before you send a reviewer's re-review of a fix, answer these questions again for the re-review alone, from its own
brief. Send it to the same reviewer when the answer is that reviewer's tier and it can still receive a message:
resuming it reuses its context, and a fresh agent re-reads everything. When the answer is another tier, stop that
reviewer and launch the tier that the questions give, as the delegation rule directs for follow-up work. When a
reviewer reports that it cannot decide something, and you cannot settle the choice from what it
found, clarify the brief with its findings and answer the questions again, and do not start over.
