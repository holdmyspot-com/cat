---
paths:
  - ".cat/rules/**"
  - "client/**/rules/**"
  - "client/**/skills/**"
  - "client/*/distribution/**"
---
# CAT Rule Maintenance

## Design Goals

- Keep CAT's project rules, bundled rule sources, and harness-specific source directories distinct so every reader gets
	guidance that is available in its own repository and runtime context.

## Guidance

CAT project rules belong under `.cat/rules/`; bundled rules belong under `client/common/rules` or the relevant
`client/<harness>/rules` source tree. Put harness-specific project rules under `.cat/rules/<harness>/` and
harness-specific bundled rules under `client/<harness>/rules/`. Keep common rule sources harness-neutral.

Distribution assembles source-only includes, then strips every HTML comment from staged rule Markdown before routing
and installation. A comment therefore documents source maintenance only. Keep lengthy incident history and evolving
evidence in source-only tests or records rather than comments.

When deciding whether guidance belongs in a bundled rule or CAT's project rules, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/common/rule-coverage/plugin-rule-placement.md`.
