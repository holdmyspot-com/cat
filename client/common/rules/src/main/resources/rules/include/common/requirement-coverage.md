# Requirement Coverage

## Design Goals

- Cover every in-scope artifact when a convention, policy, standard, migration, or other systematic requirement is
	applied across existing artifacts, and show that coverage with evidence instead of inferring it from a reported
	example.

## Guidance

When asked to apply a convention, policy, standard, migration, or systematic correction across existing artifacts—or
when a user reports a recurring or representative violation of an established requirement—derive a coverage plan before
editing.

When the request applies updated conventions, policies, or standards in the plural, derive the complete applicable
requirement set before defining candidates. Select requirements by artifact type and requested scope, including those
that apply always and those that apply only under a condition. Do not treat a reported example or the most recently
discussed requirement as a scope limit unless the user explicitly does so.

Treat examples in a requirement as illustrations, not as an exhaustive candidate definition. Derive each candidate
search from the requirement's generalized predicate and artifact scope, then classify every candidate against that
predicate. For example, when applying a convention for how constants are referenced, scan all qualified constant
references in scope and classify each by the convention's context test; do not search only for the constants named in
its examples.

When a requirement governs a relationship rather than an exact token, derive candidates from that relationship as well
as from literal matches. For a governed value, enumerate every representation that formats, encodes, prefixes, suffixes,
or embeds it in names, paths, URLs, messages, configuration, or generated content, and classify whether each derives
from the authoritative value. For a value used in configuration, inventory every value-bearing field before filtering
candidates: selectors and triggers, tool inputs, environment values, commands, names and titles, paths and patterns,
and generated arguments, including expression fragments and embedded shell. Do not exclude build, release, packaging,
or other automation configuration as plumbing when its value must stay synchronized with an authoritative source. An
exact-literal search does not establish complete coverage while an independently editable derived representation can
express the same concept.

For each requirement, define its observable violation, the files and artifact types in scope, an auditable check that
finds every candidate, and any excluded paths with their reasons. Inspect and classify every candidate; do not infer
complete coverage from a reported example, recently edited files, or a representative sample. Do not begin edits until
every in-scope requirement has a check or an explicit blocker.

Fix every in-scope violation or report each blocker explicitly. After editing, rerun every coverage check and the
relevant quality gate. Report the checked scope, exclusions, remaining blockers, and verification results.
