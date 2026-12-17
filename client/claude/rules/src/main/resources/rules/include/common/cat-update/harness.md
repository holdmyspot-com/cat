# Update CAT: Claude Code

## Design Goals

- Give the update procedure the identifier by which CAT's installer names Claude Code, so that every installer
	command and entry address that it writes acts on Claude Code's installation.

## Guidance

CAT's harness identifier for Claude Code is `claude`, as in `--harness claude`. Wherever the update procedure writes
`<h>`, write `claude` in its place.
