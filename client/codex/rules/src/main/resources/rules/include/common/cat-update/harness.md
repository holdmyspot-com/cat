# Update CAT: Codex

## Design Goals

- Give the update procedure the identifier by which CAT's installer names Codex, so that every installer command and
	entry address that it writes acts on Codex's installation.
- Obtain the approval that a direct install needs in Codex before its first attempt, because Codex registration can
	write outside the sandbox's writable folders.

## Guidance

CAT's harness identifier for Codex is `codex`, as in `--harness codex`. Wherever the update procedure writes `<h>`,
write `codex` in its place.

For a direct `installer install` command, request approval to run that exact command outside the sandbox before the
first attempt. Codex registration can write to a protected marketplace metadata directory even when the marketplace
root is writable. Run a complete `update_command` or `consent_command` from the installer as its instructions direct.
