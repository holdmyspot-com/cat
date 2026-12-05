# Delegation: Reviewer Agents

## Design Goals

- When a parent chooses the tier of a CAT reviewer agent, a `requirements-*` agent or a stakeholder reviewer, including
	the requirements review of an `executor-*` agent's commits, choose it by the review contract and the reasoning
	needed to detect a defect, independently of the executor agent's tier and of whether the change is code or text, so
	that a precisely specified edit whose consequences need substantial review gets that review and a mechanically
	checkable review does not run on a higher tier.
- Put more of the delegated review work on lower tiers without raising the total tokens spent, by moving whole
	self-contained tasks and not pieces of them, so that the savings are not lost to the briefs and re-reading that each
	handoff costs or to retries of a task that a tier too low guessed wrong.
- Send a reviewer's re-review of a fix to the same reviewer, so that resuming it reuses its context and a fresh agent
	does not re-read everything.
- When a reviewer reports that it cannot decide something and the parent cannot settle the choice from what it found,
	re-brief the task one tier up with its findings attached, so that the work is not started over.

## Guidance

Choose the tier of each CAT reviewer, a `requirements-*` agent or a stakeholder reviewer, by asking the questions below
about its review contract in order, from the low tier upward. Choose the first tier whose question covers the whole
review. This applies to the requirements review of an `executor-*` agent's commits before you integrate them as well as
to a stakeholder review: choose from the review contract and the reasoning needed to detect a defect, independently of
the tier of the executor agent whose work it reviews, because a precisely specified edit can have consequences that
need substantial review. Move a whole self-contained task to a lower tier and not a piece of one: each handoff costs a
brief and the new agent's re-reading, and a low tier that guesses wrong costs more in retries than it saves.

- Low: is the entire review an exact comparison against supplied, authoritative expected content or an explicit
	mechanical checklist, with no need to assess broader behavioral consequences?
- Medium: can the reviewer judge the change against explicit requirements and established invariants through bounded
	tracing and comparison, without discovering missing criteria or challenging the design?
- High: does the review require independent judgment about missing requirements, conflicting assumptions, design
	soundness or subtle failure modes, including concurrency, timing, security or policy defects?

Send a reviewer's re-review of a fix to the same reviewer: resuming it reuses its context, and a fresh agent re-reads
everything. When a reviewer reports that it cannot decide something, and you cannot settle the choice from what it
found, re-brief the task one tier up with its findings attached, and do not start over.
