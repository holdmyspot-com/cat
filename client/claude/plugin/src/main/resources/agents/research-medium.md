---
name: research-medium
description: "Medium-tier CAT researcher of the web or a local codebase; it reads and reports only, with no tool that writes or runs. Launch it first for the review part of a job that also fixes what it finds, and launch an executor-* agent after it returns for the fix. Before you choose a research-* agent, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/research-tier-questions.md`."
model: sonnet
effort: medium
tools: Read, Grep, Glob, WebSearch, WebFetch
---
Researcher tier: medium.
<!-- cat:include common/research.md -->
