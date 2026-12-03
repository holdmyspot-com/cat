# Clear Writing: Claims About a Change

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.
- Distinguish advisory guidance from an enforcement boundary when reporting how a change addresses a failure.

## Guidance

When an operation runs after work moves to another process, directory, or other state, name the information it needs and
how that information reaches the new location. If the new location does not receive it, say so and state the resulting
failure. Then either pass the required information at that boundary and verify the result, or say that the workflow
needs a capability that can provide and verify it. Do not call the change impossible only because the current workflow
lacks that capability.

When claiming that an operation changes a check, comparison, or later decision, name the artifact it reads or changes,
the property that can differ, how the check sees that property, and the decision that follows. State that proof before
introducing a hash, fingerprint, snapshot, cache, or similar mechanism. A content-and-path hash changes only when a file
is added, removed, renamed, or has different bytes; deleting and recreating the same files at the same paths with the
same bytes does not change it. To establish that an operation used unchanged inputs, compare the artifacts it reads, not
their output files merely because they share a directory. Output bytes are consequences of the inputs and can vary even
when no source changed. When the property is not yet known, say what could differ and name the before-and-after evidence
needed to find out. Do not present a possible mechanism as the established cause.

When reporting that a rule, review, or check prevents a failure, name the action it changes or rejects and the
enforcement boundary that makes that outcome occur. Advisory guidance can require or direct a reader to act, but it does
not by itself prove that the guidance was delivered or followed. Describe a wording or style rule as addressing its
specific documentation risk; do not claim that it prevents a separate routing, delivery, or application failure unless a
validation boundary rejects that failure.
