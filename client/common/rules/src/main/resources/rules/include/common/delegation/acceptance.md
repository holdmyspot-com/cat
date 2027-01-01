# Delegation: Accepting a Delegate's Work

## Design Goals

<!-- A parent coordinating about 24 subagents spent about a quarter of a long run re-checking returned evidence, mostly
     recomputing hashes that showed only that files were unaltered, while the claim that decided acceptance was one
     result inside that evidence; one result was often checked by its delegate, a review subagent, and the parent. -->
- Have a parent accept or reject a delegated result once, when the delegate reports completion, by confirming each
	claimed outcome that the acceptance condition decides through the check that decides it, and reuse that decision
	until an input it depended on changes, so acceptance time goes to the claims that decide it rather than to evidence
	that decides nothing or to repeated checks of the same result.
<!-- A user ruling (2026-12-02): a parent accepted an executor agent's commits from its report and a rerun of its gate
     without reading the diff. A passing gate shows that the tests pass, not that they cover the work item's
     requirements, and a reviewer that has not read the executor agent's report is not anchored on its account of the
     change. -->
- Before a parent integrates an `executor-*` agent's commits for a work item that is not purely mechanical, have a
	fresh requirements reviewer check them against the work item and the requirements, decisions and design that it
	cites. Commits whose tests pass but that miss or change a requirement are then fixed before integration, by the
	executor agent that wrote them when the tier questions for `executor-*` agents select its tier for the fix and by a
	new agent of the selected tier otherwise, and a dispute with the design itself reaches the user.
- Keep the parent's branch as it was until the delegate's work has passed its checks and its review, so that work that
	a check or a reviewer then rejects is never on it.
- Integrate accepted results through one parent-owned boundary, one at a time, so that no result reaches paths outside
	its allowlist or overwrites changes that the parent's worktree already holds.
<!-- A fix's implementer was told to follow the prescribed approach exactly, and no reviewer had challenged that
     approach before it was accepted. -->
- Keep a plan or design that a delegate returns from being accepted before a reviewer has challenged its approach.

## Guidance

Work that another agent did for a task is accepted the same way whether that agent reported to you or someone else, such
as the user, hands you its report, patch, commits or branch to take in. Check it first, then have it reviewed when it
needs a review, and integrate it last.

When a delegate reports completion, accept or reject its result once, at that point; for an `executor-*` agent's
commits, that decision includes the requirements review below. For each claimed outcome that the acceptance condition
decides, rerun or inspect the decisive check that the report names, and compare its result with the claim; do not search
the delegate's other evidence for it. When the report names no decisive check for such an outcome, run the check that
the acceptance condition specifies. Run each decisive check where it leaves your own branch unchanged: in the delegate's
worktree, or in a separate worktree or clone that holds its commits or applies its patch. Reject the result when a
decisive check fails or contradicts the claim. Do not check the integrity or provenance of the returned files, for
example by recomputing payload hashes, re-validating archive contents, or comparing source identities, unless the task
names tampering, corruption in transit, or a stale input as a risk; that check then decides the outcome the risk
threatens. Reuse an accepted result afterwards: a later review, integration, or status report does not check it again
unless an input it depended on changed. When you copy evidence out of a delegate's clone, copy only the files that those
checks read. Before you conclude that a delegate or a background run produced no result, read its evidence directory and
then the agent's own transcript, and only then report the result as missing.

After the decisive checks of an `executor-*` agent's commits pass, and before you integrate them, have a
`requirements-*` agent review them, unless the work item is purely mechanical: its contract gives every edit as exact
text at an exact place, or every command to run as written. Save the commits' combined diff to a file, because a
reviewer may have no shell to run the version-control tool, and give the reviewer that file, that agent's worktree root,
and a reading list of the task contract and of the work item, requirements, decisions and design sections that it cites.
Do not give it that agent's report, so that its review does not start from its account of the change. Give it three
criteria to check, and list them in its brief: that each of those is implemented, that their tests check what each one
requires, and that no behavior changes that none of them asks for. Decide each finding yourself, from the evidence it
cites. Send each finding that you accept as follow-up work within its contract and allowlist, as `../delegation.md`
directs for follow-up work: answer the tier questions of `executor-*` agents again for the fix alone, and send it to the
executor agent that wrote the commits when they select its tier. When a finding shows that the task needed a decision
that its contract did not settle, settle that decision first and answer the questions for the fix against the completed
contract. Rerun the decisive checks on the fix before you integrate it. A finding that disputes the design itself,
rather than how the commits follow it, is a design question: put it to the user, or, when another agent delegated the
work to you, to that agent, and do not send it to the executor agent. Dismiss a finding that the governing passages do
not support, and state why when you report the result.

Before you accept a plan or design that a delegate returns, lazy load `../implementation-planning.md` and apply its
"Challenge Before Accepting" section.

A requirements review that already returned its verdict on the same commits is that review: do not request another.
Before you launch a reviewer or send follow-up work, lazy load `../delegation.md`.

A delegate never integrates its own result. The parent or an authoritative integration operation first rejects changed
paths outside the allowlist, then integrates accepted results one at a time, runs the combined affected checks, and then
runs the full build once. A clean integration worktree may use the repository's approved merge operation. A dirty
parent worktree must not receive a direct merge or cherry-pick; use an authoritative validated patch replay that
preserves its existing changes, or keep the result isolated until a clean integration boundary exists.

After you integrate a delegate's commits, stop that delegate through the harness's stop operation. A delegate that
reported its result and stays open looks active to the user and can refuse a later report.
