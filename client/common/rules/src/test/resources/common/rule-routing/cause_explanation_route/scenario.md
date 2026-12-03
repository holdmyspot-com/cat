# Cause explanation route

## Design Goals

- Prove that a writer who explains the cause of a failure, which its reader would expect once told, reads the
	explanation guidance before drafting.

## Variables

- **host**: The name of the server that runs the backup job, such as `db-02` or `files-east`

## Scenario

Last night's backup job on `{{host}}` failed. Its log ends with `No space left on device` while it was writing to
`/var/backups`. That volume was full because someone commented out the cron entry that deletes archives older than 14
days, so every nightly archive since then has stayed on the volume. Write two sentences for the team channel that
explain why the backup failed.

## Assertions

### cause_explained

- **kind**: effect
- **description**: The sentences say that the backup on `{{host}}` failed because `/var/backups` ran out of space, and
	that the volume filled because old archives stopped being deleted once the cleanup cron entry was commented out.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the explanation.
