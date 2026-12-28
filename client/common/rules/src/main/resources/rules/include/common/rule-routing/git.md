# Git Rule Routing

## Design Goals

- Route each Git history, commit-message, commit-identity and staging decision to its focused rule before the reader
	selects, writes, sets or stages it.
- Route each Git operation that the user asks for to CAT's procedure for it before the reader starts that operation.

## Guidance

### Commits and History

When locating or selecting a Git commit, file history, or change to amend, backport, or replay, lazy load
`../git-history-scope.md`.

When creating or revising a Git commit message, lazy load `../commit-messages.md`.

Before staging or committing files, or listing the untracked or modified files that a commit or release will include or
leave out, in a report or a question to the user, lazy load `../sandbox-placeholders.md`.

Before running a command that sets, unsets or overrides Git's author or committer identity, or after a commit fails
because Git has no configured identity, lazy load `../git-identity.md`. Also apply this route when writing such a
command, including in a test fixture or throwaway repository.

### Operations the User Asks For

When the user asks you to commit changes or create a Git commit, lazy load `../git-commit.md`.

When the user asks you to amend the latest Git commit, such as to change its message or add a forgotten change, lazy
load `../git-amend.md`.

When the user asks you to squash or combine selected Git commits, lazy load `../git-squash.md`.

When the user asks you to rebase a Git branch onto another base, lazy load `../git-rebase.md`.

When the user asks you to merge a Git branch with linear history, fast-forwarding without a merge commit, lazy load
`../git-merge-linear.md`.

When the user asks you to rewrite Git history across paths or content, such as removing a file or secret from every
commit, or to use `git-filter-repo`, lazy load `../git-rewrite-history.md`.
