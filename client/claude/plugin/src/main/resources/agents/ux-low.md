---
name: ux-low
description: "Low-tier CAT User Experience reviewer; it reads and reports only, with no tool that writes or runs. Launch it first for the review part of a job that also fixes what it finds, and launch an executor-* agent after it returns for the fix. Before you choose a ux-* agent, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/reviewer-tier-questions.md`."
model: haiku
effort: low
tools: Read, Grep, Glob, WebSearch, WebFetch
---
Reviewer tier: low.
<!-- cat:include common/stakeholder-ux.md -->
