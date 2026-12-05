# Delegation: Planner Agents

## Design Goals

- When a parent chooses the tier of a CAT `planner-*` agent, choose it by the decisions that the brief leaves to the
	planner, so that recording text that the brief gives does not run on the tier that an open design choice needs.
- Put more of the delegated planning work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- When a planner reports that it cannot decide something and the parent cannot settle the choice from what it found,
	re-brief the task one tier up with its findings attached, so that the work is not started over.

## Guidance

Choose the tier of each `planner-*` agent by asking the questions below about its brief in order, from the low tier
upward. Choose the first tier whose question the brief answers with yes. Move a whole self-contained task to a lower
tier and not a piece of one: each handoff costs a brief and the new agent's re-reading, and a low tier that guesses
wrong costs more in retries than it saves.

- Low: does the brief give the words to record, such as a ruling or a decision as the user stated it, so that the
	planner only finds where the text goes and writes it in the document's form?
- Medium: does the brief state every decision that the text depends on, so that the planner writes the requirements,
	work items, gates or plan steps that follow from those decisions and decides nothing itself?
- High: does the brief leave a design choice to the planner, or ask it to find what a design or plan lacks? Examples
	are setting out the alternatives of an open approach and recommending one, and ordering work whose dependencies
	the brief does not give.

When a planner reports that it cannot decide something, and you cannot settle the choice from what it found, re-brief
the task one tier up with its findings attached, and do not start over.
