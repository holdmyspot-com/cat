# Delegation: Tier Questions for `executor-*` Agents

## Design Goals

- When a parent chooses which tier of CAT's `executor-*` agents runs a delegated task that edits files or runs
	commands, choose it from what the task contract states, so that a task whose content the contract already fixes does
	not run on a higher tier, and a task whose behavior no named check decides does not run on a lower one.
<!-- A coordinator, after its context was compacted, launched each of about ten tasks on one of the two highest tiers
     from a tier that its own notes recorded, and did not load this rule, although three tasks only applied another
     agent's proposed text and one was a small fix at a known location. -->
- Choose the tier at each launch from that launch's task contract, so that a tier used for an earlier task, or recorded
	in notes or a handoff, neither raises nor lowers the cost of this task.
<!-- A parent gave one executor-xhigh agent a whole report rebuild as one brief: a forecast engine that a comparison
     script checks, planner logic that unit tests check, interface work, written content and a priced copy with a leak
     scan. It reasoned that the job was the largest and most error-prone, answered the tier questions for no part of it,
     and had not reloaded this rule after its context was compacted four times. The agent hit a rate limit before it
     edited a file. -->
- Choose the tier of each separable segment of a task, so that the part of a task that needs the highest tier does not
	raise the cost of the parts that a test, a script or a checklist accepts on a lower tier.
- Reach exactly one tier for every contract, by the cases that a harness's rule decides first and then by questions
	that are answered in order, so that two parents who read the same contract choose the same tier, and neither the
	subject, the importance nor the estimated difficulty of a task selects it.
- Leave a choice that a user or a documented interface can observe to the parent or a planner, so that an `executor-*`
	agent of any tier implements a decided work item.
- When a delegated result fails its acceptance check because the task needed a decision its contract did not settle,
	settle that decision and choose the tier again from the completed contract, so that a contract gap is not hidden by
	moving the task to a higher tier, and a failed attempt alone does not choose another tier.
<!-- An executor-xhigh agent that investigated a defect of unknown cause kept receiving follow-up rounds whose content
     was settled and whose tests were named, which these questions select executor-high for. -->
- Answer these questions again before sending follow-up work to an existing executor agent, so that a follow-up whose
	contract selects another tier runs on that tier, and the tier that an agent's earlier task selected selects nothing
	for its follow-up.

## Guidance

CAT ships four executor agents in each harness's plugin. Their names end in `executor-low`, `executor-medium`,
`executor-high` and `executor-xhigh`, in order of increasing cost and capability; each harness's agent definitions set
the model and reasoning effort behind each name, so launch each with no model or effort setting of your own, as the
agent-type rule directs for every CAT agent. A tier used for an earlier task, or recorded in your notes or a handoff,
selects nothing: choose again for every task, however similar it looks to the last.

Before each launch, check that the contract states every behavior that a user or a documented interface can observe. An
`executor-xhigh` agent still implements a decided work item. When the contract leaves such a choice open, settle it
yourself or have a planner draft it before you launch any executor agent.

Before you answer the tier questions below, split the task into segments as the agent-type rule directs: a segment is a separate contract
when a check can accept its result without the other segments, such as an engine that a comparison script checks, rules
that unit tests check, text that a checklist checks and a build or a leak scan. Do this each time you choose a tier,
including when the delegation rule was read earlier in the session or its text was lost when your context was compacted.
Answer the questions below for each segment alone: the segment that the questions send to `executor-xhigh` does not
raise the tier of the others.

Your harness's rule for these agents, `./executor-agents.md`, may name cases that are decided before the questions
below; lazy load it if you have not. Each time you choose a tier, for follow-up work too, decide those cases first: a
case that fits the segment selects its tier, and you do not answer the questions for it.

When no case fits, answer these questions about each segment's contract, in order. A document that the contract refers
the agent to counts as content that the contract gives. Each answer is a fact about what the contract states. The
subject of the task, its importance, an estimate of how hard it is, the tier of a previous attempt and the tier of
another agent select nothing. The first question that you answer with yes selects its tier, and the last tier is
selected when every question is answered with no, so every contract reaches exactly one tier:

1. Does the contract give every edit as exact text at an exact place, or every command to run as written? Yes selects
	`executor-low`.
2. Does the contract give the content of every change, so that the agent writes no new function, type or test body?
	Yes selects `executor-medium`.
3. Does the contract name, for every behavior that it states, a check that fails when that behavior is wrong: a test
	that it lists or tells the agent to write with the cases named, a build or another gate, or a comparison of the
	diff with text or a pattern that it gives? Before you answer no, add to the contract every such check that you can
	name. Yes selects `executor-high`.
4. Otherwise, `executor-xhigh` is selected: the agent writes new function, type or test bodies, and the contract states
	a behavior that no named check shows. A security-sensitive or important subject does not select this tier when every
	behavior that the contract states has a named check.

Before you send follow-up work to an executor agent that did earlier work, such as a fix for a review finding or a task
whose result failed its acceptance check, answer these questions again for the follow-up alone. When the task failed
because it needed a decision that its contract did not settle, settle that decision first and answer them for the
completed contract. Send the work to that agent when the answer is its tier and it can still receive a message, because
it still holds the work's context; otherwise stop that agent and launch the tier that the questions give, as the
delegation rule directs for follow-up work. A failed attempt alone selects no other tier: clarify the contract and answer
the questions again.
