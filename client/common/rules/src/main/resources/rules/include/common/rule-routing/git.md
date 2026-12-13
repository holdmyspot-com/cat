<!-- Generated from the route table, client/common/distribution/src/test/resources/routing/rule-routes.yaml -->
# Git Rule Routing

## Design Goals

- Route each Git history, commit-message, commit-identity and publishing-run decision to its focused rule before the
	reader selects, writes, sets or starts it.

## Guidance

When locating or selecting a Git commit, file history, or change to amend, backport, or replay, lazy load
`../git-history-scope.md`.

When creating or revising a Git commit message, lazy load `../commit-messages.md`.

Before running a command that sets, unsets or overrides Git's author or committer identity, or after a commit fails
because Git has no configured identity, lazy load `../git-identity.md`. Also apply this route when writing such a
command, including in a test fixture or throwaway repository.

Before starting a run of a workflow that publishes, such as by pushing a release tag or dispatching a deployment, lazy
load `../publishing-workflows.md`.
