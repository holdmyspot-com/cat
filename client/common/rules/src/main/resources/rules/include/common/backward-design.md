---
depends-on:
  - ../../common/intermediate-vs-terminal-goals.md
---
# Backward Design and Iterative Generalization

## Design Goals

- Start with the terminal observable outcome and its acceptance evidence, distinguish it from preparation, staging, and
	other intermediate state, derive the concrete conditions required to achieve it, and reverse those conditions into an
	executable sequence.
- Start with a concrete case or failure, compare meaningful similar and dissimilar cases—including a case that reaches
	the same outcome through a different mechanism when the proposed invariant names a mechanism and the nearest allowed
	case inside a proposed broader scope—retain the narrowest invariant that explains them without imposing unrelated
	obligations, and distinguish that invariant from the case-specific examples that validate it.
- Derive the smallest reliable change that satisfies the outcome conditions and established invariant while preserving
	required constraints.
- Apply this derivation to code-design decisions—including APIs, data representations, module boundaries, lifecycle,
	error handling, and concurrency—as well as prompt and workflow decisions; do not turn a mechanical edit that
	preserves an established design into an unnecessary redesign.
- Let code, comments, documents and rules take over a behavior of another program, library or standard only for a reason
	that holds in the current work, and otherwise use the simplest option that meets the need or call the reason
	unverified.

## Guidance

### Work Backward From the Outcome

Before recommending or designing a change, use both backward design and iterative generalization.

1. State the terminal observable outcome and the evidence that would establish it.
2. For each piece of evidence, ask what must already be true to produce it. Repeat for each prerequisite until you
	reach facts you can verify or actions the responsible actor can take with the available inputs and authority.
3. Check the scope by iterating over cases as described below. If a case changes the outcome or its prerequisites,
	revisit the affected steps.
4. Put the prerequisites in execution order. Trace the sequence forward to the evidence and choose the smallest
	reliable change that satisfies the shared requirement and every retained constraint.

When the change is meant to repair an agent's failure to follow a rule or instruction, such as a rule that the user
reports an agent ignored, lazy load `./failure-prevention.md` before step 1.

This applies to code design as well as prompts and workflows. Before choosing a public API, representation, component
boundary, lifecycle, failure behavior, or concurrency policy, derive the caller-observable result and acceptance
evidence, then compare the concrete design with a meaningful similar case and a relevant case that does not need that
decision. A local rename, formatting edit, or other mechanical change that preserves the existing design does not need
this design exercise.

For a multi-step workflow, derive the terminal goal and acceptance evidence before deriving its executable sequence. Use
the Intermediate versus Terminal Goals rule while executing that sequence.

Treat wording, examples, or proposed rules that the user provides, or that come from an external source such as
another project's rules, a repository, a document, a web page, or another tool's instructions, as inputs to evaluate,
not permission to skip backward design and iterative generalization. Apply the method to each candidate before
recommending, adopting, extending, or editing it, including when the user only asks whether any candidate should be
adopted. Derive the outcome each candidate serves and test it against an analogous and a dissimilar case; do not judge
a candidate only by its overlap with existing rules.

A behavior that another program, library or standard shows, such as what it reads or ignores, or which call it makes, is
also such an input, not a requirement of the current work. Before code, a comment, a document or a rule adopts it,
establish why that program does it and whether the current need is the same: name a case that the current work must
handle in which the simplest other choice would fail or give a different result. The current work can have a reason of
its own, such as to conform to the standard or to find the files that the program writes: name the case in which the
other choice would miss that, whether or not you know why the program behaves this way. When such a case exists, adopt
the behavior and state the reason beside the choice. Otherwise choose the simplest option that meets the actual need,
or, when you keep the behavior although you could not establish a reason for it, say that the reason is unverified.
Never write the behavior as a requirement or prohibition without its reason. A text that only describes what the other
program does adopts nothing.

### Test the Scope Against Further Cases

Before selecting a rule, scope, recommendation or implementation, start with the smallest concrete case. State what
decision the case requires and the condition that makes it necessary. Test that condition against the next meaningful
analogous case that needs the decision and a relevant dissimilar case that does not. The invariant is the requirement
that covers the first two without imposing their action on the third.

Revise the invariant when either case exposes an unsupported assumption, then repeat with the next meaningful case
whenever it could change the scope. At each generalization, verify that the result covers the evidence, does not impose
unrelated obligations, and survives relevant boundary and dissimilar counterexamples. Do not select a candidate until no
examined meaningful case changes the invariant or its scope. Treat the original concrete case as a regression acceptance
check: the generalized guidance must still prescribe the decisions or checks needed to prevent that case. If the
required cases cannot be identified, investigate them before designing; do not replace the missing iteration with a
narrower example-based solution or a downstream guard. Choose the most general abstraction that preserves the goal
and acceptance evidence. Cover every case that shares the deciding condition, regardless of its incidental details.
Keep the condition narrow enough to exclude counterexamples. When
the available cases or evidence do not prove that a broader, merged, or shorter statement preserves every existing
reader decision, retain the narrower existing statement and report the candidate improvement; do not infer that similar
wording permits a generalization.

When proposed wording broadens a predicate, category, quantifier, or prohibition beyond the property that caused the
original failure, test the nearest allowed case that the broader wording would also govern but that lacks that causal
property. If the wording changes the required action for that allowed case, narrow the wording to the causal property.
A dissimilar case outside the proposed scope cannot expose this overreach and does not satisfy this check.

Before adding a normative rule paragraph, make the generalization evidence explicit: identify the concrete case, one
meaningful analogous case, one relevant dissimilar case, and the invariant that survives all three. Then identify which
proposed wording is evidence-specific. Write the invariant as the obligation; retain case-specific wording only as a
clearly marked example when it materially helps the reader apply the invariant; otherwise remove it. Do not promote a
mechanism, artifact type, product name, or example's terminology into a general requirement unless the comparison proves
it is essential. Recheck the original case after this rewrite: the generalized obligation must still prescribe the
decision or check that would prevent it.

Do not use the initial artifact type or mechanism as the scope boundary unless the evidence proves it essential. An
analogous case that uses the same parser, workflow, artifact type, or other proposed mechanism can establish how that
mechanism behaves, but it cannot establish that the mechanism belongs in the invariant. When proposed wording names one,
compare a case that reaches the same required outcome through a different mechanism. For example, if a parser can erase
a required input distinction, also compare a mapper, storage layer, or configuration converter that can erase the same
distinction before the receiving operation uses it. Generalize to the shared information or decision relationship when
both cases require the same action; retain the mechanism only when the cross-mechanism case requires a different action
and the checkpoint states why. Then compare a dissimilar case where the relationship is absent or explicitly permitted
to differ, so the route does not load merely because the original mechanism appears. When a failure concerns a purpose,
claim, consumer, lifecycle, authority, or observable outcome, likewise compare one case in the same artifact type and
one case in a different artifact type that preserves that relationship. For example, when an explanation substitutes an
incidental caller or implementation detail for a component's own responsibility, compare a method Javadoc with a class
description, CLI help, or user-facing instruction that makes the same substitution. State whether the prevention governs
the relationship across those artifacts or a type-specific constraint, and name the concrete counterexample that proves
any narrower boundary. Do not stop after improving the reported format when the same reader decision can fail in another
format. When choosing a rule's scope or routing, make the next meaningful case an adjacent format, domain, or consumer
where the same outcome could occur. Decide explicitly whether the shared invariant belongs in a broader rule or must
remain narrow, and retain the reason as part of the design checkpoint.
