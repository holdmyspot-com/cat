# Guidance Delivery

## Design Goals

- Let tests and production expose a session to the same prompt files, so that a test measures what a real user's session
	receives.
- Drive agent compliance through the wording of prompts and the content of files and tool output that CAT controls,
	not through a mechanism that reacts to the agent's actions.

## Guidance

Never inject guidance into a session eagerly: not as a system-prompt append, not as developer instructions. Put it in a
lazy-loaded rule that the rule routing reaches, and expose a value that is specific to a run, such as a limit or an
identifier, on demand through a file or an environment variable. Enforce a limit by refusing, as a session request
beyond the allowed depth or count is refused. Report any injection that exists as a defect.

Drive compliance through prompt text alone. Do not propose or add a hook that blocks a tool call or one that reminds the
agent after a tool call, even when it measures better. A hook may deliver text at session start or when the user submits
a prompt, but it must not react to a tool call. Experiment with the prompt text and with the content and layout of the
files that hooks write.

Fix a reading failure, such as a result that the model cut short or a limit that the model set itself, with prompt text
or with stateless tool output, such as the wording of a footer. Never fix it by reading the harness's rollout, whose
format is undocumented and which the harness writes in the background, so any check of it is only best effort. The
stateless read and capture tools size each part to the smaller of the harness configuration's tool-output token limit
and 10,000 tokens, at 4 bytes a token.
