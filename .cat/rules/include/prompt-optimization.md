# Prompt Optimization Runs

## Design Goals

- Make each end-to-end optimizer run, probe and screen of a prompt measure behavior that arises from the situation it
	creates, so that its result counts as evidence.
- Keep each run in a place and on a model where its result is valid and its cost is the smallest that can decide the
	question.
- Keep a nested session from seeing what lets it cheat during optimization, and nothing else.

## Guidance

Create each end-to-end optimizer test project in its own directory under the worktrees folder next to the main checkout,
such as `~/cat/worktrees/<name>`. A project inside a repository checkout lets the optimizer's deriver walk upward into
this project's own sources and rules, which costs about 1.6 million tokens a derivation, and a Codex session whose
working directory lies under the Claude Code scratch directory (`/tmp/claude-*`) drops its user prompt. Leave a campaign
that is already running where it is, because its records hold absolute paths.

Write the prompt of a live probe, an end-to-end scenario or a certification check as the request that a real user would
send, such as "print these files". Never tell the model the expected result, that the run is a test, or to act despite
its configuration, and never coach it toward the outcome. A run whose prompt does so is not evidence. When the model
declines on its own, record that as the outcome. Rephrase a request only when the new wording stays free of hints.

Screen prompt variants on the weakest model and effort cell first, and test a stronger cell only after the weakest
passes fully. Do not offer to certify on stronger cells while the weakest still fails.

Trust a nested session with whatever its parent session has, including the user's harness credentials. Hide from it only
what could let it cheat during optimization, such as held-out data, other runs, and judge or test material. Do not
propose an isolation that only hides from a child what its parent already holds, and keep the read denials that protect
the integrity of optimization.

Declare the gateway login class of a live check on that run, as
`${CAT_PLUGIN_ROOT}/rules/include/common/harness-runners.md` directs. Never encode a mapping from a local proxy or
`localhost` address to a subscription login in this project's code, defaults, documents or rules: the mapping holds for
one user's test runs and not for end users.
