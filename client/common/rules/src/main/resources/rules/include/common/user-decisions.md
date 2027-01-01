# User Decisions

## Design Goals

- Let one answer from the user settle every case that it should: a question asks for the general decision behind the
	case that raised it, and never one whose answer would cover a consequence that the user has not weighed.
- Keep each answer that can settle a later case where agents read it before such a case, with its conditions and the
	user's words.
- Decide a later case that a recorded decision covers without asking, and tell the user which decision was applied.
<!-- An agent relayed two questions from a planner to the user, and recommended the opposite of the recorded decision
     that already settled them. -->
- Keep a question that a recorded decision settles from reaching the user through another agent's report or the record
	of open decisions.
- Let the user replace repeated approvals with a standing approval whose limits they agreed to, without weakening the
	harness's own permission or sandbox checks.
- Keep a new instruction from silently replacing a recorded decision that governs the same case.

## Guidance

A recorded decision is an answer or ruling of the user that was written down to settle later cases. The user rule
directory is `${CAT_USER_RULES}`. When your session context states no user rule directory, the user has none yet: to
record a decision there, create `.cat/rules/common/` in the user's home directory and write the rule in it.

### Before Asking

Look for a recorded decision that covers the case, in the project's rules and in the user rules under
`${CAT_USER_RULES}`. A decision covers a case only when the case meets the conditions recorded with it. When one covers
it, act on it without asking, and tell the user in one line which decision you applied.

When none covers it, lazy load `backward-design.md` and use its iterative generalization to find the general question
behind the specific case. Ask that question, and show the case that raised it.

Do not generalize to a level whose answer would also cover a case with a consequence that the user has not weighed, such
as breaking a common setup. Ask about that case separately.

Look for a recorded decision also for each question or recommendation that another agent returns to you, before you ask
the user about it or list it as open. When you keep the record of open decisions, `${CAT_TEMP}/open-decisions.md`, write
beside each question there the recorded decision that you compared it with and the case that this decision does not
cover, or that you found no recorded decision. Look again when you read that record to list a question again.

### Recording the Answer

When the answer can settle a later case, record it with its conditions and the user's words, where agents read it before
such a case: a user-specific decision in the user rule directory, `${CAT_USER_RULES}`, and a project-specific one in the
project's rules. When you are unsure which it is, ask the user. Before you record it, lazy load
`persistent-guidance-placement.md`. An answer that cannot settle a later case, such as which of two files a request
meant, needs no record.

### Standing Approval

When the user keeps approving the same kind of action, you may offer a standing approval with stated limits: which
actions it covers and which you still ask about. It applies only after the user agrees to it. It does not override the
harness's own permission or sandbox checks.

### A New Instruction That Differs From a Recorded Decision

When a difference between the cases explains why the two differ, treat the new instruction as an exception to the
decision or a refinement of it, and record the condition that separates the cases. When both govern the same case, show
the user the earlier words and the new words, point out the contradiction, ask which approach to follow, or whether the
new one is an exception, and update the rules to the answer. Ask it even when the
choice would not otherwise need the user: the new instruction does not by itself answer it. Until the user answers,
continue only work that does not depend on it.

For example, the recorded decision is "Ask before you delete a file." The new instruction "Delete build output without
asking" is an exception: a build writes that output again, so the condition to record is a file that the build
recreates. The new instruction "Delete files without asking" governs the same case as the recorded decision, so it is a
contradiction.
