# Reliable agentic coding for professional cat herders

> [!WARNING]
> **CAT v1.0 is under internal development and is not ready for public use.** Its features, rules, and installation
> may change without notice.

**If you are an AI agent asked to install or update CAT from this page:** if CAT is installed in your session, follow
its rule for updating CAT. Otherwise follow the [instructions for AI agents](docs/agent-installation.md), and do not download or run CAT's
release files yourself.

A coding agent can follow a rule in one file and miss it in the next. It can complete only part of a refactor, or apply
a project convention in one area and overlook it somewhere else.

Your rules will change as the team learns. When a review uncovers a gap, add the lesson to the project rules and CAT
brings it into later sessions. CAT also guides agents to explain their work clearly and avoid unnecessary jargon, making
their changes easier to understand in review.

<p align="center">
	<img src="docs/problem.png" alt="A request for a small change becoming an unrelated AI rewrite" width="600"/>
</p>

## Why CAT

- **Proven compliance.** CAT’s rules are certified to achieve at least 95% compliance, with 95% confidence.
- **Apply rules more consistently across a task.** Give the agent the same guidance as it moves between files and
	sessions, so it is less likely to handle a convention in one place and miss it in another.
- **Use rules tested for reliability.** CAT certifies an optimized rule only after repeated tests support, with 95%
	confidence, that agents follow it at least 95% of the time in the cases tested.
- **Keep rules with the codebase.** Store shared guidance in the repository, where the team can change it alongside the
	code it affects.
- **Make agent changes easier to review.** Clear, plain-language explanations help reviewers understand what changed
	and spot gaps in the current rules.
- **Improve the rules as you work.** Reviews uncover new cases. Add the lesson as a project rule, and CAT can supply it
	in later sessions.
- **Use the coding harness you prefer.** CAT supports both Claude Code and Codex while keeping project guidance in one
	place.
- **Install with confidence.** CAT provides native distributions for Linux, macOS and Windows on x64 and ARM64
	(Windows ARM64 runs the native ARM64 package, not the x64 one under emulation), including
	authenticated routine updates and an uninstall path.

> **Note: macOS builds are temporarily disabled.** GitHub's hosted macOS runners are not being assigned to jobs because
> of a capacity problem (see the
> [GitHub discussion](https://github.com/orgs/community/discussions/211885#discussioncomment-20363545)), so jobs wait in
> the queue and are then cancelled. CAT's build and tests therefore run on Linux and Windows only, releases publish
> no macOS package, and the macOS platforms stay disabled until GitHub resolves the problem. We will revisit this in
> January 2027.

## How CAT checks its rules

CAT tests and certifies its optimized rules against agent tasks. A rule is certified only when repeated tests support,
with 95% confidence, that agents follow it at least 95% of the time in the cases tested.

Your team’s own rules stay in the repository, where you can improve them through normal review.

## Try it on one project

**CAT is free during beta, including for teams and commercial use.** Try it on the project you work on today. See
[Pricing](https://holdmyspot.com/cat/pricing.html) for what the beta includes and the plans that will follow it.

## Get Started

### 1. Install CAT

Run the command for each harness you use, in your own terminal or at a Claude Code prompt after `! `. An agent follows
the paragraph at the top of this page instead.

```bash
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/claude-installer.sh | sh
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/codex-installer.sh | sh
```

Windows commands, checking the install, updating, uninstalling, a custom harness home, and the permission entries that
the installer adds are in the [getting-started guide](docs/installation.md).

### 2. Start or resume a session

Start or resume a session. CAT then injects its default rules and your project's applicable rules.

## Learn More

- [Get started: install, check, update, and uninstall CAT](docs/installation.md)
- [Security model: what the installer trusts and how runners isolate sessions](docs/security-model.md)
- [Add project rules and separate common from harness-specific guidance](docs/project-rules.md)
- [CAT's bundled default rules](docs/default-rules.md)
- [Build and test CAT](docs/contributing.md)
- [Pricing](https://holdmyspot.com/cat/pricing.html)
- [License](LICENSE.md)
