# Release Notes

`prompts/release-notes.md` turns the merged pull requests of a release into release notes. Its prompt test,
`prompt-tests/release-notes/`, gives a live session the pull requests in `input.txt` and checks the notes that the
session writes against the assertions in `assertions.md`.

## Live sessions

`sh bin/live-test.sh <test> <sessions>` runs a prompt test as that many live Claude Code sessions, one after another,
each with the model and effort level that the test's `settings.json` names, and prints which assertions pass in each
session. The sessions run on the Claude Code login of the person who runs the command and count against that login's
subscription usage. A session takes about ten seconds.
