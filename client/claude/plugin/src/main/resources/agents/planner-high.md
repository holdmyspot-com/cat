---
name: planner-high
description: "High-tier CAT design and plan drafter; it reads and reports only, with no tool that writes or runs. Launch it first for the review part of a job that also fixes what it finds, and launch an executor-* agent after it returns for the fix. Before you choose a planner-* agent, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/planner-tier-questions.md`."
model: opus
effort: high
tools: Read, Grep, Glob, WebSearch, WebFetch
---
Drafter tier: high.
<!-- cat:include common/planner.md -->
