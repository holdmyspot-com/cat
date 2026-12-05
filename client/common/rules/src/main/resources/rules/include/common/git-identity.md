# Git Identity

## Design Goals

- Every commit records the author and committer that the user configured, unless the user explicitly asks for a
	different identity, so that reviewers, hosting services and signature checks attribute the work to the right person.
- A commit that cannot be made because Git has no configured identity ends with a report that names the missing setting
	and the command that supplies it, not with a commit under an identity that the agent chose.
- A throwaway repository that a workflow creates holds commits under the identity of the repository it was copied from,
	or under a documented fixture identity, so that its commits neither wait on the user nor carry a value that the
	agent made up.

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
carry an identity in its own configuration when the workflow either copies the identity that Git resolves in the source
repository into it or uses a documented fixture identity. Apply it only to that repository's commits, never to the
source repository or the user's global configuration. When the source repository resolves no identity and the workflow
documents no fixture identity, treat the identity as missing and follow the paragraph above.
