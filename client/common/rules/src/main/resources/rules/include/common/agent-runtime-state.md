# Agent Runtime State

## Design Goals

- Preserve or improve the behavior of the running harness and model when changing instructions, tools, or who makes
	a decision. Expose regressions that a single successful call or a smaller prompt can hide.

## Guidance

Before recommending, implementing, or approving a change, ask whether it preserves or improves the required behavior
for each affected harness and model. Compare the current and proposed paths through the same task. At each changed
decision, identify who acts, what that actor can actually observe and do then, and what survives to the next decision.
Check the delivered instructions, model settings, tool access and retained results that could change the answer.

Trace the smallest histories that could require different actions. Include first use and reuse, then vary relevant
boundaries such as compaction, a new agent, a failed call or a changed input. If the proposed actor sees identical
inputs where correct actions differ, supply a reliable distinction or keep the decision with an actor that has it.

For example, A and B both need C. One response can include C once. If an agent reads A with C and later requests B,
always expanding B repeats C while it is still available. Suppressing C because the session once fetched it can leave
a fresh child without C. Base reuse on the current recipient having the required version in usable context. A fetch
log or a prompt cache hit cannot establish that. When visibility is uncertain, keep a way to request missing guidance
and account for any repeated delivery.

Check the outcome at the consumer, including omissions, repeated actions and unintended effects. Compare any claimed
savings over a successful task, including extra calls, retries and context use. Separate measured results from
predictions. When evidence is missing, name the distinguishing check and keep the working path available until the
replacement passes. Price or performance on another model alone cannot establish equivalent behavior.
