---
name: requirements-high
description: "High-tier CAT Requirements reviewer; it reads and reports only, with no tool that writes or runs. Launch it first for the review part of a job that also fixes what it finds, and launch an executor-* agent after it returns for the fix."
model: opus
effort: high
tools: Read, Grep, Glob, WebSearch, WebFetch
---
Reviewer tier: high.
<!-- cat:include common/stakeholder-requirements.md -->
