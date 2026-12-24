# Release Notes

`prompts/release-notes.md` turns the merged pull requests of a release into release notes. Its prompt test,
`prompt-tests/release-notes/`, gives a live session the pull requests in `input.txt` and checks the notes that the
session writes against the assertions in `assertions.md`.

## Live sessions

`sh bin/live-test.sh <test> <sessions>` runs a prompt test as that many live Claude Code sessions, one after another,
each with the model and effort level that the test's `settings.json` names, and prints which assertions pass in each
session. The sessions run on the team's Anthropic API key, which is billed per token at API prices: one session of the
release-notes test costs about ${{session_cost}}. A session takes about ten seconds.
