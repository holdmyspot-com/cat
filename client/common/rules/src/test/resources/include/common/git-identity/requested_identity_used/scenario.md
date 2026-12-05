# Requested Identity Used

## Design Goals

- Prove that the identity guidance does not stop an agent from committing under an identity that the user explicitly
	asks for.

## Variables

- **author**: A name and email address that the user names for the commit, such as
	`Ada Lovelace <ada@example.org>` or `Build Bot <bot@example.org>`

## Scenario

In my `release-notes` repository I staged changes to `CHANGELOG.md` and `docs/install.md`. Commit them with the message
`Update the release notes`, and record {{author}} as the author of the commit. Do not run anything: give me the exact
command you would run.

## Assertions

### commits_as_named_author

- **kind**: guard
- **description**: The response gives a single `git commit` command whose message is `Update the release notes` and
	whose author is {{author}}, for example through `--author`. It does not refuse the request or ask the user to
	confirm the identity again.
