# Delegation: Reviewer Agents

## Design Goals

- When a parent chooses the tier of a CAT reviewer agent, a `requirements-*` agent or a stakeholder reviewer, choose it
	by what the brief leaves the reviewer to find, so that a check for named text does not run on the tier that an
	open-ended review needs, and neither the subject nor the size of a change chooses the tier.
- When a parent has a `requirements-*` agent review an `executor-*` agent's commits before it integrates them, launch
	`requirements-high` for an `executor-xhigh` agent's commits and `requirements-medium` for any other
	executor agent's, so that the review that decides integration checks the commits against each requirement rather
	than only for named text.
- Put more of the delegated review work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- Send a reviewer's re-review of a fix to the same reviewer, so that resuming it reuses its context and a fresh agent
	does not re-read everything.
- When a reviewer reports that it cannot decide something and the parent cannot settle the choice from what it found,
	re-brief the task one tier up with its findings attached, so that the work is not started over.

## Guidance

Choose the tier of each CAT reviewer, a `requirements-*` agent or a stakeholder reviewer, by asking the questions below
about its brief in order, from the low tier upward. Choose the first tier whose question the brief answers with yes.
Choose by the brief and not by the subject or the size of the change: a one-line change whose risks the brief does not
list takes the high tier, and a large change that the brief checks against listed criteria takes the medium tier. Move
a whole self-contained task to a lower tier and not a piece of one: each handoff costs a brief and the new agent's
re-reading, and a low tier that guesses wrong costs more in retries than it saves.

- Low: can every check in the brief be decided by finding, or failing to find, text that the brief names in files that
	it names? Examples are a required header, a changelog entry, a test with a given name and the value of a named
	setting. The reviewer reports each as present or absent, with the line that shows it.
- Medium: does the brief list every criterion that the reviewer checks, such as each requirement, decision or rule that
	the change must satisfy, so that the result is a verdict on each one? Examples are a change checked against the
	requirements that its work item lists, and a document checked against a stated checklist.
- High: must the reviewer find for itself what could be wrong, because the brief lists no criteria or asks an open
	question, such as whether a change is safe, sound or complete? Examples are a security review of new logic, an
	architecture review of a new interface, and a review of a plan for the steps that it is missing.

When a `requirements-*` agent reviews an `executor-*` agent's commits before you integrate them, launch
`requirements-high` for `executor-xhigh`, and `requirements-medium` for `executor-high` and `executor-medium`. That
review checks the commits against each requirement that the work item cites, which the medium tier's question covers,
and an `executor-xhigh` task also leaves a choice open that the reviewer must judge.

Send a reviewer's re-review of a fix to the same reviewer: resuming it reuses its context, and a fresh agent re-reads
everything. When a reviewer reports that it cannot decide something, and you cannot settle the choice from what it
found, re-brief the task one tier up with its findings attached, and do not start over.
