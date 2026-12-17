# Uninstall CAT: Claude Code

## Design Goals

- Give the uninstall procedure the identifier by which CAT's installer names Claude Code, so that the command it gives
	the user removes Claude Code's installation.

## Guidance

CAT's harness identifier for Claude Code is `claude`, as in `--harness claude`. Wherever the uninstall procedure writes
`<h>`, write `claude` in its place.
