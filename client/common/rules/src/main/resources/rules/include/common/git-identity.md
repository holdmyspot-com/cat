# Git Identity

## Design Goals

- Every commit records the author and committer that the user configured, unless the user explicitly asks for a
	different identity, so that reviewers, hosting services and signature checks attribute the work to the right person.
- A commit that cannot be made because Git has no configured identity ends with a report that names the missing setting
	and the command that supplies it, not with a commit under an identity that the agent chose.
- A throwaway repository that a workflow or a test fixture creates holds commits under the identity of the repository it
	was copied from, a documented fixture identity, or, in test code, a clearly synthetic placeholder, so that its
	commits neither wait on the user nor carry a value that could be mistaken for a person's.

## Guidance

Do not set, unset or override Git's `user.name` or `user.email` at any config level (system, global, repository,
worktree, or a `-c` option on one command), pass `--author`, or set `GIT_AUTHOR_NAME`, `GIT_AUTHOR_EMAIL`,
`GIT_COMMITTER_NAME` or `GIT_COMMITTER_EMAIL`, unless the user explicitly asks for that identity change. Reviewers,
hosting services and signature checks attribute work by that identity, and an identity that the agent chose
misattributes the work without any visible sign.

When a commit fails because Git has no configured identity, stop and report the missing setting, `user.name`,
`user.email` or both, and the command the user can run to supply it, such as `git config --global user.name "Your Name"`
or `git config --global user.email "you@example.com"`. Do not invent a value or derive one from the account name, the
host name or earlier commits. Make the commit after the user has configured the identity or has named the identity to
use.

Exception: a throwaway repository that the workflow itself creates, such as a test fixture or a delegate's clone, may
carry an identity in its own configuration. Set or supply it only for that repository's commits, never in the source
repository or the user's global configuration. The value is either the identity that Git resolves in the source
repository, which the workflow copies into it, or a documented fixture identity, which the project documents for its
test fixtures and the workflow documents for the repositories it creates.

Test or fixture code that you write, which runs `git init` and sets an identity, follows the same limit: it sets the
identity only in that throwaway repository's own configuration, using a fixture value that the project already documents
or, when it documents none, a clearly synthetic placeholder such as `Test User <test@example.invalid>`.

When a clone that carries the user's work has a source repository that resolves no identity, and the workflow documents
no fixture identity, treat the identity as missing and follow the paragraph above.
