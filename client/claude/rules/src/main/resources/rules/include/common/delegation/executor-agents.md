# Delegation: Executor Agents

## Design Goals

- When a parent chooses which of CAT's executor agents runs a delegated task that edits files or runs commands, select
	the lowest tier whose result the task's build, test or diff check can accept, given the decisions the task contract
	still leaves to the agent, so that a task whose content the contract already fixes does not run on a higher tier.
<!-- A coordinator, after its context was compacted, launched each of about ten tasks on one of the two highest tiers
     from a tier that its own notes recorded, and did not load this rule, although three tasks only applied another
     agent's proposed text and one was a small fix at a known location. -->
- Choose the tier at each launch from that launch's task contract, so that a tier used for an earlier task, or recorded
	in notes or a handoff, neither raises nor lowers the cost of this task.
- Select the highest tier only for a task that no check can accept without repeating its analysis, so that the
	importance of a task's subject does not select it.
- Leave a choice that a user or a documented interface can observe to the parent or a planner, so that an
	`executor-*` agent of any tier implements a decided work item.
- When a delegated result fails its acceptance check because the task needed a decision its contract did not settle,
	settle that decision and resend the task, so that a contract gap is not hidden by moving the task to a higher tier.

## Guidance

CAT ships four executor agents in each harness's plugin. Their names end in `executor-low`, `executor-medium`,
`executor-high` and `executor-xhigh`, in order of increasing cost and capability; each harness's agent definitions set
the model and reasoning effort behind each name, so launch each with no model or effort setting of your own, as the
agent-type rule directs for every CAT agent. Before each launch, read this task's contract and ask the questions below
in order, from `executor-low` upward. Choose the first tier whose question the contract answers with yes. A tier used
for an earlier task, or recorded in your notes or a handoff, selects nothing: choose again for every task, however
similar it looks to the last. The tiers:

- `executor-low`: does the contract give every edit as exact text at an exact place, or every command to run as
	written, so that the agent decides nothing? Examples are a ready patch to apply, a rename whose targets the contract
	lists, a changed configuration value or path, a version bump whose expected value a test reports, and running a
	named gate or test suite and reporting its results.
- `executor-medium`: does the contract settle everything that the agent writes, so that the agent writes no new
	function, type or test body and only finds the places that a settled change reaches, follows a runbook whose
	decision points the contract lists, or repairs failures that its own gate reports? An example is updating every
	caller of a decided interface.
- `executor-high`: does the contract state every behavior that a user, a test it lists or a documented interface can
	observe, so that the agent writes new function, type or test bodies and makes only internal choices, such as a
	helper's structure, a type's layout or the arrangement of the tests, whose result a build, test or diff check can
	accept without repeating the task's analysis?
- `executor-xhigh`: does the contract state every behavior that a user or a documented interface can observe, and can
	no build, test or diff check accept the result without repeating the task's analysis, and do you delegate the task
	rather than doing it yourself? A security-sensitive or important subject does not select this tier when the contract
	settles the decisions that the subject raises.

An `executor-xhigh` agent still implements a decided work item. When the contract leaves open a choice that a user or a
documented interface can observe, settle it yourself or have a planner draft it before you launch any executor agent.
When the contract answers no question with yes for any other reason, it leaves something undecided that it does not
name: find that decision and settle it, or name it in the contract, before you launch.

When a result fails its acceptance check because the task needed a decision that its contract did not settle, settle
that decision and resend the task to the tier that the completed contract selects; when that is the tier of the agent
that did the work and it can still receive a message, send it to that agent, which still holds the work's context. Move
the task to a higher tier only when that decision cannot be settled before the agent works.
