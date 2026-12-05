# Delegation in This Project

## Design Goals

- Run delegated work for this repository on the delegate and in the workspace that its maintainers chose, so that a
	delegate's builds and edits neither collide with another agent's nor leave the parent to repair them.
- Base each brief and its gates on facts about this repository that the parent checked, so that a delegate does not
	spend rounds finding where the affected work runs or which tests check it.
- Carry this project's standing practices into every brief, so that a delegate follows them without rediscovering them.

## Guidance

This rule adds this project's practices to the plugin's
`${CAT_PLUGIN_ROOT}/rules/include/common/delegation.md`, which governs splitting work, choosing an agent, task
contracts and integration.

Delegate to Claude agents first, using the narrowest CAT agent type that fits. Use a nested Codex session through
`codex-runner` only as a fallback, until the user names another target. Never use the harness's catch-all agent: when no
CAT agent has the tools that a task needs, say so and ask. Delegate every fix that you find instead of editing the code
yourself.

Give each delegate that builds, tests or edits files its own `git clone` of the branch, outside the main checkout, and
have it hand back a commit. A `git worktree add` fails in the sandbox, and two agents that run `clean verify` in one
checkout delete each other's classes and archives.

Before you write a brief or design text, check its assumptions in the code: where the affected work actually runs,
every place where the changed behavior occurs, and which modules' tests check it. For example, Distribution tests check
rule text. Give the delegate gates that cover every affected module. When the task adds or changes tests, require the
test-runtime report that `${CAT_PROJECT_ROOT}/.cat/rules/include/build.md` describes.

When delegates that draft design or plan text run in parallel, reserve in each brief the identifiers it may use, such as
decision, requirement, work-item and question numbers, so that two delegates do not claim the same one.

State these practices in every brief for this project:

- Start each behavior change with a failing test, and describe the outcome in the commit message.
- Start no hosted CI run, with no push and no workflow dispatch, unless the brief says so.
- Cite no planning document or its identifiers in code, comments, tests or commit messages, as
	`${CAT_PROJECT_ROOT}/.cat/rules/include/plan-references.md` directs.
- Work only in the delegate's own clone and in the brief's temporary folder.
