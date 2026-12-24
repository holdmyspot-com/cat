# Delegation: Tier Questions for Research Agents

## Design Goals

- When a parent chooses the tier of a CAT `research-*` agent, choose the lowest tier whose answer the parent can
	accept, judging by what the brief asks and how the parent can check the answer, so that an answer that the parent
	confirms by opening what it cites does not run on the tier that weighing conflicting evidence needs, and neither the
	subject nor the importance of the question chooses the tier.
- Reach exactly one tier for every brief, by the cases that a harness's rule decides first and then by questions that
	are answered in order, so that two parents who read the same brief choose the same tier.
- Put more of the delegated research on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- When a research agent reports that it cannot decide something and the parent cannot settle the choice from what it
	found, clarify the brief with its findings and choose the tier again, so that the work is not started over and a
	report alone does not move the task to a higher tier.
- Answer these questions again before sending follow-up work to an existing research agent, so that a follow-up whose
	brief selects another tier runs on that tier, and the tier that the agent's earlier brief selected selects nothing
	for its follow-up.

## Guidance

Before you answer the tier questions below, split the task into segments as the agent-type rule directs and answer for
each segment's brief alone: a segment that a check accepts separately counts as a whole self-contained task.

Your harness's rule for these agents, `./research-agents.md`, may name cases that are decided before the questions
below; lazy load it if you have not. Each time you choose a tier, for follow-up work too, decide those cases first: a
case that fits the brief selects its tier, and you do not answer the questions.

When no case fits, choose the tier of each `research-*` agent, in the lowest tier whose answer you can accept, by
answering these questions about each segment's brief, in order. A document that the brief refers the agent to counts as
content that the brief gives. Each answer is a fact about what the brief asks. The subject of the question, its
importance, an estimate of how hard it is, the tier of a previous attempt and the tier of another agent select nothing.
The questions apply alike to a question about the web and to a lookup in a local codebase. The first question that you
answer with yes selects its tier, and the last tier is selected when every question is answered with no, so every brief
reaches exactly one tier:

1. Does the brief ask only for what a page or a file that it names states, such as where, what, which or whether? Yes
	selects the low tier.
2. Does the brief ask only for facts, but over files or pages that it does not list, so that the agent finds the
	sources or must be complete, and does it have the agent report conflicts between sources rather than resolve them?
	Yes selects the medium tier.
3. Otherwise, the high tier is selected: the answer is an explanation of a behavior, or a conclusion from evidence that
	conflicts or that no single source states.

Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the new agent's
re-reading, and a low tier that guesses wrong costs more in retries than it saves.

When a research agent reports that it cannot decide something, and you cannot settle the choice from what it found,
clarify the brief with its findings and answer the questions again, and do not start over.

Before you send a research agent follow-up work, such as more research on the same question, answer these questions
again for the follow-up alone, from its own brief. Send the work to that research agent when the answer is its tier and
it can still receive a message, because it still holds the work's context; otherwise stop that research agent and
launch the tier that the questions give, as the delegation rule directs for follow-up work.
