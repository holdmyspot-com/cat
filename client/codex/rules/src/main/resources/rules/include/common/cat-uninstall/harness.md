# Uninstall CAT: Codex

## Design Goals

- Give the uninstall procedure the identifier by which CAT's installer names Codex, so that the command it gives the
	user removes Codex's installation.

## Guidance

CAT's harness identifier for Codex is `codex`, as in `--harness codex`. Wherever the uninstall procedure writes `<h>`,
write `codex` in its place.
