# Clear Writing: Explanations

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.
- Distinguish advisory guidance from an enforcement boundary when reporting how a change addresses a failure.
- Let a reader of text that states a behavior they would not predict see which assumption fails and why, through a
	concrete case, and tell what was observed from causes that remain unknown.

## Guidance

Use a product, framework, or implementation name only when it changes the explained behavior. When an ordinary parent
and child process would behave the same way, name those generic roles instead.

## Explain Decisions From Observable Facts

When the instruction depends on two inputs or states being different, name the concrete alternatives and the result the
reader can observe before naming an abstract category such as “type identity” or “semantic equivalence.” State the
decision for equal results, different results, and any explicit permission to treat the alternatives alike. An example
is unnecessary when those alternatives and the decision are already visible beside the instruction.

Apply the same standard to a new category, exception, boundary, or conclusion. Name the observable facts that place a
case inside the category, the evidence that confirms those facts, and the decision that follows. Do not let an example
or desired result define the category. Check one meaningful similar case and one case outside the category so the
wording states the shared condition instead of the example's label. When deciding whether a case falls inside the
category requires judgment, not a check of facts the reader can see in the case, show the cases you checked: at least
one case inside it and one similar case outside it, each with the fact that places it there. These examples are not
optional.

When defining a threshold, probability, range, or other decision setting, state the boundary and the decision directly.
For a selection threshold, write “Treat [observable condition] as [accepted or rejected decision].” For an error
probability, write “If [condition on the opposite side of the boundary] is true, allow at most [probability] chance of
[incorrect decision].” Avoid labels such as “desired rate,” “evidence for,” and “allowed risk” when the reader must
configure or interpret the setting. If an error bound covers a range, name the boundary value that is hardest to tell
apart from the accepted side, explain why, and compare a meaningfully farther value. For example, 90% compliance can
produce evidence similar to an accepted 95% rate, while 12% compliance produces many more failures and is much less
likely to be accepted by mistake. Do not add this comparison for a fixed option whose effect does not vary by value.

## Explain Causes and Evidence

When text states or depends on a behavior that its intended reader would not predict, such as one identifier shared by
several items, or a non-obvious order, cleanup, guard, workaround, handoff, or failed operation, name the assumption
that would lead that reader to expect a different result. Then, before naming the mechanism, trace one concrete case
that disproves it as the shortest causal sequence: the starting state and the trigger, each action with the artifact or
value it affects, and the safe or failed result. When no such case is known, name the evidence that established the
behavior and say that the sequence producing it is unknown; do not state the behavior without either. State how a later
action obtains each needed value—for example through an argument, durable artifact, child-process inheritance, or newly
created value. Do not say an earlier action merely “left” a value available. Say which steps were observed; when a
step's internal cause was not observed, call it unknown instead of supplying a plausible mechanism. A behavior that the
reader would already predict needs no assumed misconception or invented failure story.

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
