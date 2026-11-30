# Command Output Contracts

## Design Goals

- Keep the standard output, standard error, and exit status of a command or hook that another program consumes stable
	and deterministic, so the consumer neither misreads a diagnostic as payload nor depends on an undocumented
	convention.

## Guidance

Treat the output of a command, script, or hook that another program reads as a stable contract. Write only the
documented payload to standard output and diagnostics to standard error. Keep field names, line endings, ordering, and
error behavior deterministic. When a consumer such as a harness, tool, or service defines the format or exit behavior,
verify the consumer's current documentation before defining the output, use only the conventions it documents, and keep
the boundary test tied to that documented contract.

Test the contract through the command's public entry point or its external launcher, as appropriate: run it as its
consumer does, and separately assert standard output, standard error, and exit status.
