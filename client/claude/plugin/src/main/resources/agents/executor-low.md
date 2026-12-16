---
name: executor-low
description: "Low-tier CAT work-item implementer; it writes files and runs commands. Launch it only for the fix part of a job, after the review has returned the findings to apply, and never to review or to do the review and the fix together."
model: haiku
effort: medium
tools: Read, Edit, Write, Bash, Grep, Glob
---
Implementer tier: low.
<!-- cat:include common/executor.md -->
