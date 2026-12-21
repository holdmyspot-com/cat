---
name: architecture-medium
description: "Medium-tier CAT Architecture reviewer; it reads and reports only, with no tool that writes or runs. Launch it first for the review part of a job that also fixes what it finds, and launch an executor-* agent after it returns for the fix. Before you choose an architecture-* agent, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/reviewer-tier-questions.md`."
model: sonnet
effort: medium
tools: Read, Grep, Glob, WebSearch, WebFetch
---
Reviewer tier: medium.
<!-- cat:include common/stakeholder-architecture.md -->
