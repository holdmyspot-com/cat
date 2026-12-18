---
depends-on:
  - ./common/write-clearly.md
---

# Documentation Contracts

## Design Goals

- Explain each maintained product, legal, workflow, configuration, or callable interface's observable behavior,
	constraints, rights, obligations, and consequences clearly enough for its intended reader to act correctly.
- Keep replaceable implementation choices outside the documented interface unless they change a decision the intended
	reader must make, so an internal choice does not become a contract that later implementations must preserve.
- Let a reader of maintained documentation, help text or comments learn the current contract without being told how
	it differed before, while a record whose subject is change, such as a changelog, still states that difference.
- Let the reader of each kind of documentation site, such as a type, callable, parameter, value, comment, or document
	section, find there the content listed for that kind of site, and find each other fact at the site whose reader uses
	it, unless a language-specific rule sets another convention that still gives the reader that information.

## Contract Boundary

Before drafting, identify the explicit product, legal, API, or workflow contract. When a supplied fact describes how
the current implementation works, determine whether the contract makes that fact part of the reader-visible interface.
A task mentioning an implementation detail does not make that detail part of the interface.

Omit an implementation detail, such as a fallback order, a data source, a delegation, or an algorithm, when readers do
not need it to understand or use the explicit contract. A reader needs one to choose an input, predict an output or
failure, understand a security, lifecycle, or concurrency guarantee, or recover from a failure. Do not introduce that
detail merely to state that it is not guaranteed, is not promised, or may change. Silence leaves the implementation
choice unspecified without making it part of the interface. State a negative boundary when it defines an observable
rejection or failure, a reader's right or obligation, a compatibility boundary, or a security or lifecycle guarantee
needed to use the interface correctly.

This boundary does not exclude purpose, context, definitions, rationale, or examples that help the intended reader
understand the documented contract without exposing replaceable implementation choices.

Describe the contract as it is now. In maintained documentation, help text and comments, do not describe it by how it
differed before, with wording such as “now returns”, “no longer”, “previously” or “instead of the old”: a reader who
starts with the current version has nothing to compare it with. Write “returns an empty `Optional` when no user has the
id”, not “now returns an empty `Optional` instead of null”. State a past form only where it is the subject: in a record
of changes, such as a changelog, release notes or an upgrade guide; in a comment that records the incident that
prompted a requirement; and beside code that still reads data written in an earlier form, where the comment names that
form and why the code still reads it. A form that is deprecated but still supported belongs to the current contract:
document it as deprecated.

When an abstract description leaves a behavior, constraint, or decision unclear, use the shortest concrete example
that demonstrates it. Give the representative input or state, the observable result without the behavior, and the
resulting form or invariant. Do not rely only on a label such as “safe” or “normalized” when an example states the
consequence directly.

When a comment or documentation explains a local representation of an external actor, resource, or boundary, name both
the represented role and the concrete value or scope that models it. At a lifecycle transition, identify the actor, the
resource it owns or affects, the statement or scope that performs the transition, and the resulting effect. Do not
describe only a local type such as a stream, pipe, or queue when the reader needs the represented role to understand
the behavior. For example, explain that the scope containing a child process's standard-error output closes that output
and thereby delivers EOF to the parent consumer; do not leave the reader to infer the process relationship from a pipe
type.

## Write for Each Site's Goal

A documentation site is the element or place where a reader meets documentation, such as a field, a method, a
parameter, a source comment, or a document section. Apply Clear Writing's rule on writing for the reader and the place
they read to each site: a fact that serves another site belongs in that site's documentation.

For example, a method that only reads a conversation's requests says “Reads the next conversation portion without
retaining earlier portions,” not “Reads the next verified portion without retaining earlier portions”; the method that
checks the requests says “Checks that request indices are consecutive and that the turn has ended before returning its
counts.” A factory that skips that check still says so, because its caller must then supply the requests in order.

The goal of each kind of site:

- A module, file, or type: what it represents or is responsible for, and when a reader uses it.
- A method, function, constructor, script, command, or configuration entry: what it does or returns for its caller,
	the inputs it accepts, the results it returns, and the failures it reports.
- A parameter: its effect on the result. A return value: each result and when it occurs. An error or exception: the
	condition that causes it.
- A variable declared outside a function body, such as a field, property, record component, or constant: the content
	that Declared Values lists. Lazy load `./documentation/declared-values.md` when documenting one.
- A source comment: why the code beside it does something that the code does not make obvious.
- A document section: the decision, right, obligation, or action that its reader needs it to support.

A language-specific documentation rule may replace a convention of this rule, such as a description's opening words or
the place where a fact appears, with its language's convention. It still gives the reader the information this rule
requires.
