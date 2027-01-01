# Requirement Coverage

## Design Goals

- Cover every in-scope artifact when a convention, policy, standard, migration, or other systematic requirement is
	applied across existing artifacts, and show that coverage with evidence instead of inferring it from a reported
	example.

- A case that gets past a protection is closed on every route to the same protected result in one change, and a
	protection that has been got past twice is redesigned instead of patched again.
- A new protection's design covers every route to the result that it promises.
<!-- A reviewer found a way past one protection nine times during one fix, and each was patched: the number of times was
     known only to the agent that delegated the fix. -->
- The number of times that a protection has been got past survives a handoff, so that the agent that next works on it
	can tell when to redesign it.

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

## Ways Past a Protection

A protection is a check meant to refuse, hide or restrict something, such as an access denial or a check of which
program may run.

When you first design a protection, before you write its code, state the result that it promises, list every route to
that result, such as each caller, each spelling or name of the same file and each place where the same content is
stored, and cover each of those routes in the design.

When a review, test, investigation or user finds a case that gets past a protection, or a brief or report hands you such
a case, before fixing it or sending follow-up work for it:

1. State the result that the protection promises.
2. List every other route to that same result: other callers, other spellings or names of the same file, and other
	places where the same content is stored.
3. Fix all of those routes in one change, with a test for each route.

Count the times that the protection has been got past, across every review, agent and session. Keep that number with the
work item that fixes the protection, in a record that an agent taking over the work reads, such as the item's entry in
the project's plan or task list. When you may not edit that record, report the case and the number to the agent that
delegated your work.

From the second time that a protection is got past, redesign it instead of patching it again: allow only cases known to
be safe and refuse the rest, or pass every use through one place that enforces it. When it decides by listing bad cases,
stop adding cases. Where possible, make a build check fail when code goes around that place.

Listing bad cases stays acceptable when the list is closed and fully known, such as the values of an enumeration.

A redesign may refuse setups that worked before. That refusal is a product decision to put to the user, unless the
user or the project has already settled it.
