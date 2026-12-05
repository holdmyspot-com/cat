# Delegation: Planner Agents

## Design Goals

- When a parent chooses the tier of a CAT `planner-*` agent, choose it by the decisions and analysis that the brief
	leaves to the planner, so that assembling text from decisions that the brief supplies does not run on the tier that
	resolving design alternatives needs.
- Have a parent expect proposed text from a planner and not edits to files, so that the parent decides what enters each
	document.
- Put more of the delegated planning work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- When a planner reports that it cannot decide something and the parent cannot settle the choice from what it found,
	re-brief the task one tier up with its findings attached, so that the work is not started over.

## Guidance

Choose the tier of each `planner-*` agent by asking the questions below about its brief in order, from the low tier
upward. Choose the first tier whose question covers the whole drafting task. Planners return proposed text and do not
edit files. Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the
new agent's re-reading, and a low tier that guesses wrong costs more in retries than it saves.

- Low: have you supplied the decisions, content and placement rules, leaving only faithful wording, formatting,
	substitution or assembly of the requested text?
- Medium: are the goals, approach and decision criteria settled, leaving the planner to organize the material or
	derive work items, dependencies and acceptance checks from explicit requirements?
- High: must the planner resolve design alternatives or conflicting constraints, discover missing requirements, or
	reason through failure modes to propose decisions and a defensible plan?

When a planner reports that it cannot decide something, and you cannot settle the choice from what it found, re-brief
the task one tier up with its findings attached, and do not start over.
