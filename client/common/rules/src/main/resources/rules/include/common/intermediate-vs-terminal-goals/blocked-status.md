# Intermediate versus Terminal Goals: Blocked Status

## Design Goals

- Keep a locally creatable prerequisite, unfinished or high-volume authorized work, and an unrun local acceptance gate
	from being mistaken for an unavailable external prerequisite.
<!-- A delegate's local `BLOCKED` label was previously treated as authority to stop the parent goal even when the
     parent could repair the handoff, clarify the plan, or take another in-scope recovery action. -->
- Keep a recoverable child response from changing an active goal's status merely because its response uses a
	`BLOCKED` label.
<!-- Different tool and handoff failures were previously counted together as one blocker without proving one unavailable
     external prerequisite or exhausting the recovery that its owner could perform. -->
- Require a blocked-goal transition to identify the unavailable external prerequisite and exhaust supported in-scope
	recovery before it can stop the terminal workflow.
<!-- A malformed wait was incorrectly treated as evidence that a different launch interface was unavailable, allowing a
     local operation-selection error to stop the terminal workflow. -->
- Ensure a goal-status transition treats availability as unknown until the named external prerequisite's own
	authoritative interface establishes it, so an unrelated or invalid local operation cannot create a blocker.
<!-- The user asked an agent to make the rules prevent a reply mistake. The agent's candidate sentence failed its check
     in 0 of 3 sessions; the agent removed it and reported "Dropped", leaving the problem unfixed without asking the
     user (ruling of 2026-12-19: do not drop a fix that the user asked for without asking first). In a later test,
     agents replaced a fix with one that fixed less and reported it as fixed, kept or verified, so the user ruled that
     a replacement needs the question only when it fixes less than the fix did. -->
- Keep an agent's fix for a problem that the user asked it to fix from being dropped, or replaced with one that fixes
	less, on the agent's own judgment, such as that the fix failed its check or costs too much: the agent asks the user,
	or the agent that delegated the work, whether to drop the fix, keep it or try another, and says what is unfixed,
	unless the user has already ruled on that case.
- Let an agent replace its fix with one that fixes as much without a question, and keep it from reporting a replacement
	that fixes less as the fix that it made, or the problem as fixed with it.

## Guidance

Mark a goal blocked only for a required external input, authority, or state change that is unavailable. Report a
blocker only for an unavailable required external prerequisite, with evidence.

Your fix for a problem that the user asked you to fix does not end the work on your own judgment, whether it failed its
check, costs too much or seems not worth keeping. Before you drop or revert it, replace it with one that fixes less, or
report the work as finished, ask the user whether to drop it, keep it or try another fix that you name, with what you
measured and your recommendation, and say in the same message whether the problem is fixed: still unfixed when the fix
failed its check, unfixed again if a working fix is dropped. For a replacement that fixes less, say what it would leave
unfixed. When another agent delegated the work, put these alternatives to that agent instead. When the user has already
ruled on this case, such as "drop it if it fails", follow the ruling and still say what is unfixed.

Before you replace your fix with another one, such as a shorter one, compare what the replacement leaves unfixed with
what your fix fixed. The replacement fixes less when it leaves unfixed any part of the problem that your fix fixed, such
as a case that it does not cover or that it fails in a check; when you cannot tell, treat it as fixing less. When it
fixes as much, replace your fix without asking, and say that you replaced it and what shows that the replacement fixes
as much. Never report a replacement that fixes less as your fix, or call the problem fixed with it. Until the
replacement has passed each check that your fix passed, name the checks that it has not run, and do not call it verified
or the problem fixed.

Before changing a goal to blocked, identify its next unmet terminal gate and classify each prerequisite at its owning
boundary. A request, policy, receipt, manifest, fixture, schedule, process tree, or other artifact that a named local
owner can create is local work, even when a later gate will sign it or send it to an external service. Keep the goal
active and perform its next local implementation or focused acceptance gate while any such work remains. Incomplete
implementation, an unreviewed batch, the amount of remaining work, a prior `blocked` label, a delegate response, a
failed or unrun test, or uncertainty about a later live execution is not evidence that a prerequisite is unavailable.

Treat `BLOCKED`, `blocked`, and `BLOCKED_*` in a delegate, nested session, validator, or tool response as that
response's local outcome, not as authority to change the active goal's status. Classify the response at its owning
workflow boundary and take its documented recovery action. A plan ambiguity, unreadable handoff, retryable failure,
missing receipt, or unavailable internal workflow capability remains recoverable work unless the parent has established
the fact that a required external prerequisite is unavailable and has recorded the actor or action that can restore it.
Only that goal-level evidence may justify a blocked active goal.

Before changing an active goal to blocked, record one blocker decision that identifies the next unmet terminal gate; its
required external prerequisite, such as an authority, credential, live service result, or immutable fact; evidence of
that prerequisite's observed unavailability; and the actor or action that can restore it. Also identify the supported
in-scope recovery actions considered and the evidence that none of them, and no remaining local path, can advance that
gate. A failed tool call, delegate launch, handoff, validator, or local check does not establish that record by itself:
inspect the owning interface and take its smallest safe recovery action. If any part of the record is missing, leave the
goal active, record the local failure separately, and continue with the next recovery action.

Before classifying a missing input as external, trace the workflow that consumes it. If that workflow provides a
reachable command or callable operation that can generate the input from available local state, run or resume that
operation and validate its output; the missing input is recoverable workflow work, not an external prerequisite. This
applies to signed requests, receipts, keys, datasets, and derived artifacts when the workflow can create their required
authority and evidence under the user-authorized scope. Classify an input as external only after the owning workflow
requires authority, credentials, source evidence, or an irreversible decision that is absent and cannot be safely
generated or selected by the agent. A focused fixture that merely resembles the required artifact does not establish
that the production workflow can generate it.

Treat the availability field in that blocker decision as an evidence-gated value. Establish `unavailable` only from the
named external prerequisite's own authoritative interface or restoring authority. Attribute every other result to the
operation that actually produced it: an invalid, malformed, or unrelated operation leaves the prerequisite's
availability `unknown`, even when its error appears to concern a similar capability. With `unknown` availability, do
not make a blocked-goal transition; preserve the local receipt and take the smallest supported check or recovery of the
named prerequisite. This applies equally to a failed wait, a delegate handoff, a validator, and a tool invocation.

Do not aggregate different failures into one blocking condition. A repeated failure may support a blocked decision
only when its evidence identifies the same required external prerequisite, the same unavailable state, and the same
restoring actor or action. Treat a different prerequisite, failed operation, or recovery path as a new condition:
record its distinct evidence, take its next safe action, and do not count it toward a prior blocking threshold.
