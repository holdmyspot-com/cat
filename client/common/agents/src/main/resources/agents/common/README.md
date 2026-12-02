# Shared agent bodies

These harness-neutral bodies define stakeholder reviews, design and plan drafting, plan feasibility review, online
research, and work-item implementation. Claude and Codex wrappers supply only harness metadata, a capability tier, and
an include reference to the matching body.

Stakeholder bodies review a declared change and report evidence-based findings or a clean approval. The planner body
drafts design and plan text as proposed text with its location, while the feasibility body assesses whether a declared
plan can deliver and prove its outcome. These bodies instruct agents not to edit files. Codex agents that run them
inherit their parent session's permissions.

The body of the `executor-*` agents implements one delegated work item. It writes only within the delegation's write
allowlist and worktree, and its wrappers grant write tools for that purpose.
