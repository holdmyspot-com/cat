---
name: executor-medium
description: "Medium-tier CAT work-item implementer; it writes files and runs commands. Launch it only for the fix part of a job, after the review has returned the findings to apply, and never to review or to do the review and the fix together. Before you choose an executor-* agent, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/delegation/executor-tier-questions.md`."
model: sonnet
effort: medium
tools: Read, Edit, Write, Bash, Grep, Glob, Monitor, TaskStop
---
Implementer tier: medium.
<!-- cat:include common/executor.md -->
