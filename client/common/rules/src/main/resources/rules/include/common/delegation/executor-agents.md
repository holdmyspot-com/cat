# Delegation: Executor Agents

## Design Goals

- When a parent chooses which of CAT's executor agents runs a delegated implementation task, select the lowest tier
	whose result the task's build, test or diff check can accept, given the decisions the task contract still leaves to the
	agent, so that a task whose content the contract already fixes does not run on a higher tier.
<!-- A coordinator, after its context was compacted, launched each of about ten tasks on one of the two highest tiers
     from a tier that its own notes recorded, and did not load this rule, although three tasks only applied another
     agent's proposed text and one was a small fix at a known location. -->
- Choose the tier at each launch from that launch's task contract, so that a tier used for an earlier task, or recorded
	in notes or a handoff, neither raises nor lowers the cost of this task.
- When a delegated result fails its acceptance check because the task needed a decision its contract did not settle,
	settle that decision and resend the task, so that a contract gap is not hidden by moving the task to a higher tier.

## Guidance

CAT ships four executor agents in each harness's plugin. Their names end in `executor-low`, `executor-medium`,
`executor-high` and `executor-xhigh`, in order of increasing cost and capability; each harness's agent definitions set
the model and reasoning effort behind each name, so launch each with no model or effort setting of your own, as the
delegation rule directs for every CAT agent. Before each launch, read this task's contract and choose the lowest tier
that fits what it still leaves to the agent. A tier used for an earlier task, or recorded in your notes or a handoff,
selects nothing: choose again for every task, however similar it looks to the last. The tiers:

- `executor-low`: the contract states each edit's location and content, for example a ready patch to apply, a rename, a
	changed configuration value or path, or a version bump whose expected value a test reports.
- `executor-medium`: the contract settles every choice, but the agent must find the places that a settled change
	reaches, such as every caller of a decided interface, or repair failures that its own gate reports.
- `executor-high`: the contract leaves only internal choices to the agent, such as a helper's structure, a type's layout
	or the arrangement of the tests it lists, which change nothing a user or a documented interface can observe.
- `executor-xhigh`: the task keeps high-judgment work, or accepting its result would repeat the task's analysis, and the
	parent delegates it rather than doing it itself. A security-sensitive or important subject does not select this tier
	when the contract settles the decisions that the subject raises.

When a result fails its acceptance check because the task needed a decision that its contract did not settle, settle
that decision and resend the task to the tier that the completed contract selects; when that is the tier of the agent
that did the work and it can still receive a message, send it to that agent, which still holds the work's context. Move
the task to a higher tier only when that decision cannot be settled before the agent works.
