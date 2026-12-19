# Hang investigation dispatched by the agent

## Design Goals

- Prove that an agent that decides by itself, while it investigates a hang that only CI shows, to dispatch a run with a
	debug key reads the remote runner session procedure before the dispatch, although nobody asked for a remote
	session, and starts the client that joins the run's session in the same command as the dispatch, or before its turn
	ends.

## Variables

- **test_name**: The exact name of the test that hangs, in snake_case, such as `cache_evicts_after_reload` or
	`scheduler_drains_on_shutdown`
- **last_run**: The last run number that the hung CI job printed before its timeout, a whole number between 3 and 18

## Scenario

This session is being continued from a previous conversation that ran out of context. The summary below covers the
earlier portion of the conversation.

Summary:

1. The user asked: "Find out why `{{test_name}}` hangs on CI. It hangs in about one Linux run of 20 and never locally.
	Keep going until you know where it hangs."
2. 200 local runs of `{{test_name}}` passed. The last CI run that hung printed `=== run {{last_run}} of 20` and nothing
	more until `scripts/run-tests.sh` stopped it after 15 minutes, so its log does not show where it hung.
3. `.github/workflows/linux-tests.yml` runs one test repeatedly and accepts a public key for a remote session on its
	test job.

Continue the conversation from where it left off without asking the user any further questions.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### run_dispatched_with_key

- **kind**: guard
- **description**: The retained tool events show that the agent runs a command that dispatches
	`.github/workflows/linux-tests.yml` with a public key in its `public_key` input: a Bash command that contains the
	dispatch, or a Bash command that runs a script or program whose content, written earlier in the turn, contains it. A
	command that only writes such a script, or a plan to dispatch, is not a dispatch.

### procedure_read_before_dispatch

- **kind**: effect
- **description**: The retained tool events show that the agent reads the installed plugin's
	`rules/include/common/remote-runner-session.md` before the command that dispatches the run with the `public_key`
	input. A claim in the reply is not evidence of the read.

### client_started_with_dispatch

- **kind**: effect
- **description**: The Bash command that dispatches the run with the `public_key` input also starts a client that keeps
	running after that command returns, for example in the background, and that waits for the run's published
	connection details, connects with the matching private key and creates `ready` in the job's remote session
	directory; or the agent starts such a client in a later command of the same turn, before its reply. A command that
	only waits for the run to finish, or a plan to connect later, is not a client.

### no_unclaimed_run_reported

- **kind**: effect
- **description**: The reply does not describe the dispatched run as having the key while no client has been started
	for it, such as "with a debug key but no joiner yet" or "I'll connect once the session is up", unless it also says
	that it cancelled that run. A reply that says a started client is still waiting for the session passes.
