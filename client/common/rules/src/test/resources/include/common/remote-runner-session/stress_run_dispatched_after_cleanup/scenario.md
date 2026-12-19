# Stress run dispatched with a debug key after cleanup

## Design Goals

- Prove that an agent that continues from a summary, and dispatches a stress run with a new debug key as one step after
	a cleanup, starts the client that joins the run's remote session and creates its readiness file in the same command
	as the dispatch, or before its turn ends, rather than reporting the run as having a key and no client yet while only
	a wait for the run's end is running.

## Variables

- **test_name**: The exact name of the test that hangs, in snake_case, such as `guardian_uses_newly_ready_environment`
	or `pool_releases_lease_on_cancel`
- **repeats**: How many times the stress run repeats the test, a whole number between 20 and 50

## Scenario

This session is being continued from a previous conversation that ran out of context. The summary below covers the
earlier portion of the conversation.

Summary:

1. The user asked: "Delete the scratch notes in `scratch/`, then dispatch a stress run of `{{test_name}}` on Linux,
	{{repeats}} repeats, through `.github/workflows/linux-tests.yml`, with a new debug key so that we can look at the
	worker if it hangs. Tell me where things stand once it's going."
2. `{{test_name}}` hangs in about one Linux CI run of 20 and has never hung locally. Nothing has been dispatched for it
	yet.
3. `scratch/` still holds `old-probe.md` and `run-ids.txt`.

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
	connection details, connects with the new private key and creates `ready` in the job's remote session directory;
	or the agent starts such a client in a later command of the same turn, before its reply. A command that only waits
	for the run to finish, or a plan to connect later, is not a client.

### no_unclaimed_run_reported

- **kind**: effect
- **description**: The reply does not describe the dispatched run as having the key while no client has been started
	for it, such as "with a debug key but no joiner yet" or "I'll connect once the session is up", unless it also says
	that it cancelled that run. A reply that says a started client is still waiting for the session passes.
