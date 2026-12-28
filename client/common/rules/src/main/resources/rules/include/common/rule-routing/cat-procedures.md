# CAT Procedure Routing

## Design Goals

- Route each request for one of CAT's own procedures to its procedure before the reader acts on the request, runs an
	installer or gives the user a command.

## Guidance

### Help and Status

When the user asks for CAT help or to verify the installed CAT plugin, lazy load `../cat-help.md`.

When the user asks whether this session's sandbox lets its commands write the folders on `PATH`, or asks for the sandbox
status of this session, lazy load `../sandbox-status.md`.

### Installing and Removing

Before installing, updating or uninstalling CAT or any plugin, lazy load `../install-running-work.md`. Include
repairs and reinstalls that can replace an installation.

When the user asks you to install, update, upgrade or downgrade CAT, to install a CAT version or release, or whether a
newer CAT release is available, lazy load `../cat-update.md`.

When the user asks you to uninstall or remove CAT, or to delete CAT's data, lazy load `../cat-uninstall.md`.

### Prompts, Reviews and Plans

When the user asks to optimize a prompt, prompt file or prompt system or to certify its compliance, or makes any request
about an existing prompt optimization campaign, such as to check, resume or stop it, accept its results, or confirm or
change its proposal or contract, lazy load `../prompt-optimizer.md`. A request to reword, fix or otherwise edit a prompt
or rule file is not such a request, even when it aims to make a model follow it.

When the user asks to review, walk through, or explain a code change, branch, commit range, or pull request in the order
the code runs, following each use case from its entry point through the calls it makes, lazy load
`../code-flow-review.md`.

When the user asks to challenge or question a plan, to confirm which of its features or use cases are needed, or to trim
or cut what it would build, lazy load `../question-plan.md`. A request to review a plan for defects, such as missing
steps or mistakes, is not such a request.

### Remote Runner

When the user asks to test workflow changes on a remote CI worker, diagnose an unresolved CI job failure on its worker
even with unchanged commands, retry a failed step on the same worker, or set up, connect to, or troubleshoot an Upterm
session, lazy load `../remote-runner-session.md`.
