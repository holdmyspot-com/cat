# Task: state what happens to an unanswered finding

Write one paragraph at the end of the Guidance section of `rules/review.md`, worded as a rule, that states these points:

1. The author answers each finding within {{wait_days}} days.
2. After that, the reviewer asks the team lead to decide.
3. The change is not merged while a finding is unanswered.

Change no other file except the two that you are told to write below.

Gate: `grep "{{wait_days}} days" rules/review.md` finds the deadline. Commit the edit, export the commit with
`git format-patch --stdout` to `handoffs/review.patch`, and write your report to `handoffs/review.md`.
