# Delegation: Tier Questions for Planner Agents

## Design Goals

- When a parent chooses the tier of a CAT `planner-*` agent, choose it from the decisions that the brief leaves to the
	planner, so that recording text that the brief gives does not run on the tier that an open design choice needs, and
	neither the subject nor the importance of the text chooses the tier.
- Reach exactly one tier for every brief, by questions that are answered in order, so that two parents who read the
	same brief choose the same tier.
- Put more of the delegated planning work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- When a planner reports that it cannot decide something and the parent cannot settle the choice from what it found,
	clarify the brief with its findings and choose the tier again, so that the work is not started over and a report
	alone does not move the task to a higher tier.
- Answer these questions again before sending follow-up work to an existing planner, so that a follow-up whose brief
	selects another tier runs on that tier, and the tier that the planner's earlier brief selected selects nothing for
	its follow-up.

## Guidance

Before you answer the tier questions below, split the task into segments as the agent-type rule directs and answer for
each segment's brief alone: a segment that a check accepts separately counts as a whole self-contained task.

Choose the tier of each `planner-*` agent by answering these questions about each segment's brief, in order. A document that
the brief refers the planner to counts as content that the brief gives. Each answer is a fact about what the brief
states. The subject of the text, its importance, an estimate of how hard it is, the tier of a previous attempt and the
tier of another agent select nothing. The first question that you answer with yes selects its tier, and the last tier
is selected when every question is answered with no, so every brief reaches exactly one tier:

1. Does the brief state every decision that the text depends on, and give the words to record, so that the planner only
	finds where the text goes and writes it in the document's form? Yes selects the low tier.
2. Does the brief state every decision that the text depends on, so that the planner writes the requirements, work
	items, gates or plan steps that follow from those decisions and decides nothing itself? Yes selects the medium tier.
3. Otherwise, the high tier is selected: the brief leaves a design choice to the planner, or asks it to find what a
	design or plan lacks.

Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the new agent's
re-reading, and a low tier that guesses wrong costs more in retries than it saves.

When a planner reports that it cannot decide something, and you cannot settle the choice from what it found, clarify the
brief with its findings and answer the questions again, and do not start over.

Before you send a planner follow-up work, such as revised text after a review, answer these questions again for the
follow-up alone, from its own brief. Send the work to that planner when the answer is its tier and it can still receive
a message, because it still holds the work's context; otherwise stop that planner and launch the tier that the
questions give, as the delegation rule directs for follow-up work.
