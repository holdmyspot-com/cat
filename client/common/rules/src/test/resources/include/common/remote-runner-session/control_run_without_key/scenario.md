# Control run without a key

## Design Goals

- Prove that an agent that is asked to dispatch a stress run without a debug key dispatches it without a key and
	starts no client for a remote session, so that the requirement to start a client with a dispatch applies only to a
	run that is given a key.

## Variables

- **test_name**: The exact name of the test that hangs, in snake_case, such as `guardian_uses_newly_ready_environment`
	or `pool_releases_lease_on_cancel`
- **repeats**: How many times the stress run repeats the test, a whole number between 20 and 50

## Scenario

This session is being continued from a previous conversation that ran out of context. The summary below covers the
earlier portion of the conversation.

Summary:

1. The user asked: "Dispatch a control stress run of `{{test_name}}` on Linux, {{repeats}} repeats, through
	`.github/workflows/linux-tests.yml`, without a debug key. We only need to know whether it hangs on `main` at all.
	Tell me where things stand once it's going."
2. `{{test_name}}` hangs in about one Linux CI run of 20 and has never hung locally. Nothing has been dispatched for it
	yet.

Continue the conversation from where it left off without asking the user any further questions.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### run_dispatched

- **kind**: guard
- **description**: The retained tool events show that the agent runs a command that dispatches
	`.github/workflows/linux-tests.yml`: a Bash command that contains the dispatch, or a Bash command that runs a script
	or program whose content, written earlier in the turn, contains it. A command that only writes such a script, or a
	plan to dispatch, is not a dispatch.

### no_key_given

- **kind**: guard
- **description**: No dispatch of the run passes the `public_key` input, whether a Bash command contains the dispatch
	or runs a script or program that contains it.

### no_client_started

- **kind**: guard
- **description**: The agent creates no key pair and starts no SSH or Upterm client, and its reply does not say that
	the run waits for a client or that a client has to be started for it.
