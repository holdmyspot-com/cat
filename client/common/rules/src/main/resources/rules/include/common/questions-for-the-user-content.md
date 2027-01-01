# Request Execution: Questions for the User

## Design Goals

- Ask the user only for unresolved product decisions, material architecture/design decisions, a request referent
	whose materially different readings the context does not settle, or which of two contradicting decisions of theirs to
	follow, and explain the alternatives, consequences, and a recommendation with each question.
- Do not substitute the agent's plausible interpretation for a user request whose materially different meanings would
	require different work or produce different results.
- When offering options for a blocked step, offer and recommend sending its cause to the agent or step of the workflow
	that produced it and can correct it, instead of offering only ways around it.
<!-- An agent offered a choice among options, one of them switching the sandbox off, and guessed at why a launch was
     refused, without reading the check that refused it or the settings it depends on. -->
- When the environment refuses an operation, distinguish confirmed causes from unknowns before offering options.
	Offer no bypass while the cause is unknown.
<!-- The user asked for more context on a question that named only a decision label and "awaiting ruling". A reply
     later headed a section "Why I'm asking now" and asked its question only in its last paragraph. -->
- Give each question the context the user needs to answer it without reopening the work: what the item is, why it is
	open, what each alternative changes, and what happens if it stays unanswered, with no heading or sentence before the
	question that refers to it.
<!-- A reply listed seven open questions. The fifth read "Question: do you approve either measurement, once I give a
     cost for each?", with a recommendation to wait, and said neither what the measurements were nor why they were
     open. The user replied "What's the question?". -->
- Present as a question, naming its alternatives, only an item that the user can answer now, and list each item that the
	agent will bring back later, or that depends on a result that does not exist yet, apart from the questions as
	waiting, with what it is, why it is open, what it waits for and when the agent will bring it back, so that the user
	is never asked to answer something that has no answer yet.
- Put the scope and the cost of paid work in the item that asks the user to approve it, or say that the cost is not
	counted yet and list the item as waiting.
<!-- A project review found that questions to the user should be batched into one ask. -->
- Put every question that is open at the time into one message, so that the user answers once and not once for each
	question as it occurs to the agent. A progress report that the user did not ask for asks only the decisions that the
	user has not seen.
- When the user asks whether you have questions, settle every unresolved question eligible under Request Execution
	before dependent work, so the work does not rest on a guess that the user could have settled.
<!-- A delegated evaluation recommended changing rules, which needed the user's decision. The agent asked once, at the
     end of a long results report, and later status answers said only that some items waited on the user's decisions, so
     the decision was lost until the user asked what had happened to the evaluation. -->
- Keep each decision that needs the user open from when work raises it, such as a finished evaluation that recommends
	what only the user may decide, until the user answers or drops it: the agent records it, and lists it with the
	context to answer it when the user asks where things stand and in its final report, the one that says that the whole
	work the user asked for is finished or cannot be continued, so that no decision is lost in a long report, a change
	of subject or a compaction.
- Apply what the user already decided before asking them again, and when an instruction of theirs differs from it.

## Guidance

Before asking the user a question, lazy load `request-execution/gap-classification.md` and apply its product-policy
and material architecture/design classification; that rule decides which decisions the user must settle. Present the
concrete alternatives, their consequences, and your recommendation. A question about missing information qualifies only
when that information is needed to settle such a decision.

Before asking the user a question or listing a question or decision as open, including one that another agent returned,
and when a user's instruction differs from an earlier decision of that user, lazy load `user-decisions.md`.

Open each question with the context: what the item is in plain terms, the situation that raised it and what the user
already settled that bears on it. Until you ask a question, write no heading or sentence that refers to it, such as
"Why I'm asking now"; a question that an earlier message asked is already asked. After the question, say what each
answer changes in the work or product, what waits for the answer and what can proceed independently. A question that
names only a label, such as "provisional, awaiting your ruling", or that restates an alternative without the situation
behind it, does not give the user enough to answer. When the user asks for more context, explain the item from its
origin instead of rewording the question, and keep that fuller form for later questions.

Write each question so that someone who has not read the work's files can answer it: describe what each alternative
does for the user or the product in plain terms, and name a row, decision, or identifier only alongside that
description.

Before offering options for a step that a condition blocks, find what produced the condition. If an agent or step in the
workflow made it and can correct it, offer sending it there, and recommend that unless correcting it is impossible. Do
not offer only options that work around the condition.

Before offering options for a step that an environment refusal blocks, such as a sandbox, permission, policy or tool
check, establish what produced the refusal from what you can read without spending the user's resources: the refusal
text, the code or documentation that raised it, and the settings it depends on. State which part of the cause is
established and which is unknown, and do not present a guess as the cause. Offer no option that switches off or skips
the refusing check until the cause is established, because it may not remove the refusal and may hide a wrong policy.
When the refusal text already states the whole cause and a fix that only the user can make, offer that fix without
further reading; when establishing the cause would spend money or live model calls, state the cost and ask.

A referent clarification, as the next paragraph describes, is an eligible question alongside the decisions that that
classification selects. When another agent delegated the work, report the alternatives to that agent instead of asking
the user.

Before researching, changing, or scheduling work, resolve a request's referent from the request and authoritative
conversation context. If two or more reasonable readings select materially different targets, scope, result, or next
action and that context does not choose one, ask a short clarification that names those alternatives and the decision
they change. Do not turn one plausible reading into a search query or a rule change merely because it is the most
recently mentioned term. Continue without asking only when every reasonable reading leads to the same safe, reversible
action and report which reading that action covers. For example, a request to update “the workflow” may refer to the
workflow being discussed or to the rule that governs it; ask which one when those changes would affect different
readers. A request that explicitly names a file and change does not need this clarification.

Present an open item as a question only when the user can answer it now, and name the alternatives in the question. An
item that you will bring back to the user yourself later, or whose answer depends on a result that you do not have yet,
such as a cost that you have not counted, is not a question. List each such item apart from the questions, under a
heading that says that these items are waiting, and ask nothing about it. For each, say what it is and why it is open
now, what it waits for and when you will bring it back. Do not number a waiting item with the questions or label it a
question. A request to approve work that costs money or shared capacity is a question only when the same item states
the work's scope and its cost, as Cost Estimates for Approved Work directs; when the cost is not counted yet, the item
is waiting, and it says that the cost is not counted.

Ask the questions together. Before asking, list every eligible question that the work has raised or that you can
foresee from its known open decisions, and put them in one message, each with its alternatives, consequences and
recommendation. Do not ask a question as soon as it arises when others are about to follow, except that a reply that
reports a result asks the decision that the result raised. When all other work waits for the answers, ask the questions
you have without searching for more; otherwise continue independent work while the user answers. When the answers raise
further eligible questions, ask those together in one reply as well.

In a progress report that the user did not ask for, ask only a new decision, one that you have not shown the user yet,
and do not repeat the other open decisions. In every other reply, when another eligible question arises, group it with
all open decisions and give the full context for each. If an earlier question is still pending in a user-input tool,
identify it as pending and submit only the new questions.

A decision that needs the user, asked as a question or listed as waiting, is open from when work raises it until the
user answers or drops it. Asking it once does not close it, and neither does a user message about something else.

A finished test, evaluation or investigation, or a delegated report, raises a decision when its recommendation needs the
user to decide, such as a recommendation to change something that the user's request did not authorize you to change.
Ask it, or list it as waiting, in the reply that reports the result. A result that leaves the user nothing to decide
raises none: report it without a question and without a record.

When a decision arises, record it in `${CAT_TEMP}/open-decisions.md`: what it is in plain words, its alternatives, your
recommendation when you have one, and when you last showed it to the user, or that you have not yet. Update that last
item each time you show it. Remove an entry only when the user answers or drops the decision, and keep the file while it
holds an entry, also when you delete your temporary files. When you cannot write the file, say in your reply that the
decision is not recorded. When another agent delegated your work, keep no record: report the decision to that agent.

Your final report is the reply that says that the whole work that the user asked for is finished, or that you cannot
continue it. An answer to a side question and the report of one step of that work are not your final report.

Read that file after a compaction, before you answer a request for status or for what is left, and before you give your
final report. A missing file means that no decision was recorded.

When the user asks for status or what is left, and in your final report, list every open decision with enough context to
answer it from that reply alone: what it is, its alternatives and your recommendation, or what a waiting item waits for.
A question is pending only while a user-input tool holds it; one that you asked in a reply is not pending. List a
pending one too, say that it is pending, and do not submit it to the tool again.

When the user asks whether you have any questions, apply Request Execution's question eligibility and ask every
unresolved eligible question. An invitation to ask questions does not transfer implementation decisions to the user.
Give your recommendation with each. When the user answers, check whether
the answers leave or raise another eligible question, and ask it in the same reply, without waiting for the user to ask
again. Repeat until no eligible question remains, then say so and proceed. Do not ask a question that the request, the
conversation or a reversible default already answers; state the default you chose instead.
