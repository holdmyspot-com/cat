# Shared agent bodies

These harness-neutral bodies define stakeholder reviews, design and plan drafting, research of the web or a local
codebase, and work-item implementation. Claude and Codex wrappers supply only harness metadata, a capability tier, and
an include reference to the matching body.

Stakeholder bodies review a declared change and report evidence-based findings or a clean approval. The planner body
drafts design and plan text as proposed text with its location. These bodies instruct agents not to edit files. Codex
agents that run them inherit their parent session's permissions.

The body of the `executor-*` agents implements one delegated work item. It writes only within the delegation's write
allowlist and worktree, and its wrappers grant write tools for that purpose.

The body of the `assertion-evaluator-*` agents evaluates one trial against one assertion and changes
no file. Each tier's wrapper binds its own model and effort and borrows nothing from the `executor-*` agents.

The optimizer's role agents (`assertion-linter-<tier>`, `trial-failure-classifier-<tier>`, `prompt-approach-ranker`,
`contract-author`, `prompt-author` and `evaluator-refusal-analyst`) have no shared body. The optimizer reads only each
definition's model and effort and launches the role with them, so each definition names its own model and effort and
borrows nothing from the `executor-*` agents. Only the assertion linter and the trial failure classifier have tiers; the
other four have one definition each and no tier suffix. A parent chooses none of them.
