# Delegation: Executor Agents

## Design Goals

- When a parent chooses which of CAT's executor agents runs a delegated task that edits files or runs commands, select
	the lowest tier whose question covers the whole task, judging the work that remains and how its result is verified,
	so that a task whose content the contract already fixes does not run on a higher tier.
<!-- A coordinator, after its context was compacted, launched each of about ten tasks on one of the two highest tiers
     from a tier that its own notes recorded, and did not load this rule, although three tasks only applied another
     agent's proposed text and one was a small fix at a known location. -->
- Choose the tier at each launch from that launch's task contract, so that a tier used for an earlier task, or recorded
	in notes or a handoff, neither raises nor lowers the cost of this task.
- Select the highest tier only for a task whose clarified contract still needs difficult algorithmic, causal or
	interacting-system reasoning, so that neither the importance nor the file type of a task selects it.
- Leave an open product requirement or interface policy to the parent or a planner, so that an executor agent of any
	tier implements a decided work item.
- When a delegated result fails its acceptance check because the task needed a decision its contract did not settle,
	settle that decision and resend the task, so that a contract gap is not hidden by moving the task to a higher tier.

## Guidance

CAT ships four executor agents in each harness's plugin. Their names end in `executor-low`, `executor-medium`,
`executor-high` and `executor-xhigh`, in order of increasing cost and capability; each harness's agent definitions set
the model and reasoning effort behind each name, so launch each with no model or effort setting of your own, as the
agent-type rule directs for every CAT agent. Before each launch, read this task's contract and ask the questions below
in order, from `executor-low` upward. Choose the first tier whose question covers the whole task, judging the work that
remains and how its result is verified, not the task's file type or importance. A tier used for an earlier task, or
recorded in your notes or a handoff, selects nothing: choose again for every task, however similar it looks to the
last. The tiers:

- `executor-low`: does the contract specify the locations and exact edits, or the commands and how to interpret their
	results, so that completion requires following instructions and checking the specified outcome?
- `executor-medium`: are the implementation choices settled, leaving the agent to find affected locations, apply a
	prescribed transformation or established pattern, and repair straightforward gate failures within that pattern?
- `executor-high`: does the agent need to choose internal implementation details within settled external behavior,
	with correctness assessable through specified invariants, focused tests and a bounded review?
- `executor-xhigh`: after you clarify the contract, does implementation still require difficult algorithmic, causal
	or interacting-system reasoning that you would otherwise have to perform or substantially repeat to assess the
	result?

An `executor-xhigh` agent still implements a decided work item. When the contract leaves a product requirement or an
interface policy open, settle it yourself or have a planner draft it before you launch any executor agent.

When a result fails its acceptance check because the task needed a decision that its contract did not settle, settle
that decision and resend the task to the tier that the completed contract selects; when that is the tier of the agent
that did the work and it can still receive a message, send it to that agent, which still holds the work's context.
Raise the tier only when the clarified contract still leaves implementation reasoning that the current tier cannot
handle.
