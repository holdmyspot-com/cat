# CAT Procedure Routing

## Design Goals

- Route each request for one of CAT's own procedures, such as CAT help, a sandbox status report, a prompt optimizer
	campaign, a code-flow review, a plan review or a remote runner session, to its procedure before the reader acts on
	the request.

## Guidance

When the user asks for CAT help or to verify the installed CAT plugin, lazy load `../cat-help.md`.

When the user asks whether this session's sandbox lets its commands write the folders on `PATH`, or asks for the sandbox
status of this session, lazy load `../sandbox-status.md`.

When the user asks to optimize a prompt, prompt file or prompt system, to certify its compliance or to improve how well
models follow it, or to check, resume, stop or accept results from an existing prompt optimization campaign, lazy load
`../prompt-optimizer.md`.

When the user asks to review, walk through, or explain a code change, branch, commit range, or pull request in the order
the code runs, following each use case from its entry point through the calls it makes, lazy load
`../code-flow-review.md`.

When the user asks to challenge or question a plan, or to review or reduce what it would build, lazy load
`../question-plan.md`.

When the user asks to test workflow changes on a remote CI worker, diagnose an unresolved CI job failure on its worker
even with unchanged commands, retry a failed step on the same worker, or set up, connect to, or troubleshoot an Upterm
session, lazy load `../remote-runner-session.md`.
