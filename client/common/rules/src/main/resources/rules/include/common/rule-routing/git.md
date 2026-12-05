# Git Rule Routing

## Design Goals

- Route each Git history, commit-message, committed-file-list and commit-identity decision to its focused rule before
	the reader selects, writes, lists or sets it.

## Guidance

When locating or selecting a Git commit, file history, or change to amend, backport, or replay, lazy load
`../git-history-scope.md`.

When creating or revising a Git commit message, lazy load `../commit-messages.md`.

Before staging or committing files, or listing the untracked or modified files that a commit or release will include or
leave out, in a report or a question to the user, lazy load `../sandbox-placeholders.md`.

Before running a command that sets, unsets or overrides Git's author or committer identity, or after a commit fails
because Git has no configured identity, lazy load `../git-identity.md`.
