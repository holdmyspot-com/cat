---
paths:
  - ".cat/rules/**"
  - "client/**/rules/**"
  - "client/*/distribution/**"
---
# Rule Maintenance

## Design Goals

- Keep the project rules, bundled rule sources, and harness-specific source directories distinct so every reader gets
	guidance that is available in its own repository and runtime context.
- Verify a changed rule with the evidence that a change of its kind can supply.
- Word each command that a shipped rule gives once for every platform, although Codex runs commands in PowerShell on
	Windows and in a POSIX shell elsewhere.

## Guidance

Project rules belong under `.cat/rules/`; bundled rules belong under `client/common/rules` or the relevant
`client/<harness>/rules` source tree. Put harness-specific project rules under `.cat/rules/<harness>/` and
harness-specific bundled rules under `client/<harness>/rules/`. Keep common rule sources harness-neutral.

Distribution assembles source-only includes, then strips every HTML comment from staged rule Markdown before routing
and installation. A comment therefore documents source maintenance only. Keep lengthy incident history and evolving
evidence in source-only tests or records rather than comments.

When deciding whether guidance belongs in a bundled rule or the project rules, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/common/rule-coverage/plugin-rule-placement.md`.

A change to rule text needs neither a prompt certification nor the user's approval of the change. Verify it with the
build, the routing and audience tests, a check that its route reaches the text, and at most one or two runs whose
transcripts you read; a pass count from so few runs proves nothing, so do not report one. Until the prompt optimizer is
complete, do not run baseline-versus-candidate screening batches: they cost about 25 minutes a round, give results that
are not significant at 10 to 20 runs, and are ruined by infrastructure faults. Write a scenario for later optimizer use
when the change calls for one. A prompt certification campaign that the plan requires still runs.

When a live measurement shows that agents miss a routing trigger, reword the trigger and measure it again until they
follow it, with as many runs as that takes despite the limit above, instead of asking the user to accept the lower rate.

Do not start a campaign that shortens the behavior rules, such as User Request Scheduling, Intermediate versus Terminal
Goals and Request Execution, by merging repeated decisions, until the prompt optimizer is complete: without it, no one can
check that compliance rates stay the same. A conflict fix that moves or consolidates text is not that campaign and
proceeds. A scenario written for later optimizer use, such as the two under
`client/common/rules/src/test/resources/include/common/consistent-terminology/`, runs only inside a campaign that the
user starts on a clean worktree; when the optimizer is complete, remind the user and offer to start it.

Codex runs a rule's commands in PowerShell on Windows and in a POSIX shell elsewhere, and one common or Codex rule
serves both. Do not write shell syntax in a command that such a rule gives, such as a variable, a default value, a pipe,
or a call operator; a single-quoted argument is the same in both shells. Describe each command as the launcher or
program to run, its argument list, and the lines it reads on standard input, with each value the agent supplies written
as a placeholder such as `<project>`, and say in words where a value comes from, such as an environment variable. Each
platform's Codex `cat-env.md`, which every Codex session receives, states how its shell reads an environment variable,
runs a launcher and pipes lines to standard input; add a convention there when a rule needs one that it lacks, in both
versions. Claude Code runs commands in Git Bash on Windows, so a Claude rule may show bash commands.
