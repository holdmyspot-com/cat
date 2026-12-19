---
depends-on:
  - ./common/backward-design.md
---
# Class Design

## Design Goals

- Make each component's responsibility, lifecycle, ownership, safety, and concurrency guarantees explicit, and keep its
	API and collaboration boundaries compatible with them.
- Before a behavior is added to a component or a new component is designed, find the responsibilities involved by
	naming a likely change to each and checking what else that change would force a reader to read or edit; give
	responsibilities that change independently focused components and keep together those that one invariant couples,
	without splitting a component for its number of collaborators or a method for its number of steps.
- Place a helper by the responsibility its full contract serves, reusing a suitable existing operation before
	introducing a helper or a new owner.
- Give behavior that a change adds for one new situation only to that situation, so that existing callers and their
	tests keep their behavior without being edited, unless the change is meant to alter every caller's behavior.
- Give every user of a shared dependency the instance that its owner configured and cleans up, not a second instance
	that lacks that configuration and cleanup.
- Make components replaceable and testable only where a supported variation or external integration needs a boundary,
	without exposing operations that callers do not need or unsafe convenience paths, test-only production
	responsibilities, or trivial indirection such as a pass-through wrapper or a builder that only shortens an argument
	list.
- Keep public contracts faithful to their domain constraints so callers cannot supply values the domain excludes, and so
	a call site names the behavior it selects instead of passing a bare literal.
- Check untyped input, such as a parsed document, against its contract once where it enters, so that code past that
	point receives a domain type that holds only valid values.

## Guidance

When designing or changing a component, API, collaborator, variation point, integration boundary, construction path, or
test-support boundary, and the change adds a behavior to a component or designs a new one, first identify the
responsibilities involved: policies, external interactions, persistence operations, and lifecycle decisions. A bug fix
or mechanical change inside one existing responsibility skips this step. For each responsibility, name a likely
concrete change and check which other responsibilities that change would force you to read or edit. Put
responsibilities that change independently in focused components, and keep together those that must change together to
preserve an invariant. When callers need one operation, keep a coordinator that offers it and delegates each distinct
responsibility. A component whose job is to assemble and own several collaborators has that one responsibility: neither
the number of its collaborators nor the number of steps in a method justifies a split. For example, adding polling of
a device-login endpoint to an account component should not require reading the code that authorizes offline use of a
product from a stored license, and changing how a report queue finds the workers it delivers to should not require
changing how it stores delivered reports; a scope object that builds, owns, and closes several services stays whole when
it gains another. Then identify the guarantees each participant needs: caller-visible results and failures,
ownership and lifecycle, safety, concurrency, and the supported variations. State each of them in that participant's
contract, where its callers can read it. Then compare each affected type's name with the responsibility you identified,
using the identifier-naming route. Evaluate only the conditions that can prevent those guarantees: one component owns
unrelated outcomes; a supported variant requires changing stable policy; an implementation weakens a contract; a
consumer receives operations it does not need; or policy depends directly on integration mechanics. Restore a failed
guarantee with the smallest boundary or contract that makes it verifiable. Do not add an abstraction when no independent
variation, external integration, or testable boundary needs one. Before reporting the change complete, compare the
component's actual members and callers with the responsibility boundaries you identified, and move any member that
crosses one.

When adding or moving a helper, identify its own inputs, results, guarantees, and failures before choosing its owner.
Check existing project and platform operations against that full contract first; reuse a matching operation instead
of adding a helper. If a helper remains necessary, place it with the responsibility it performs, not with a caller
merely because that caller uses it. A domain-specific caller does not make a generic operation domain-specific. Prefer
an existing cohesive owner; introduce a new one only for a required responsibility that has no suitable owner, without
inventing speculative utility classes. Keep domain policy and interpretation with their domain owner, and retain a
cohesive operation when its steps jointly enforce one invariant. This boundary concerns an independently meaningful
helper contract; do not extract ordinary private implementation details or generic statements from a cohesive domain
operation merely because they use general-purpose APIs. Do not broaden an owner's name into a catch-all to accommodate
unrelated behavior.

When supported variants differ in behavior, put that behavior behind a narrow contract and add an implementation rather
than repeatedly extending a central conditional. Every implementation must preserve its contract's caller-visible
preconditions, results, state guarantees, and failure behavior. Give each consumer only the operations it uses, and keep
high-level policy independent of an integration's concrete mechanics. Select the concrete integration at the composition
boundary.

When a change adds behavior for one new situation, such as a new caller, mode, or request type, select that behavior by
an input that only that situation supplies, such as an argument, request field, or mode that the new caller passes, or
by a separate operation that only it calls. A setting or flag whose default turns the new behavior on does not limit
it: every existing caller receives the new behavior, and each one that relied on the old behavior must be edited to
turn it off. Before writing the change, list the existing callers and tests that run the changed code. When the change
would make you edit one of them only so that it keeps its current behavior, look for a narrower selecting input. When
none exists and the shared contract must change, state why in the change's description, and edit only the tests whose
expected behavior that change alters. This does not apply to a change meant to alter behavior for every caller, such
as a defect fix.

Place a third-party tool, service, process, or other external interaction behind a focused access boundary. That
boundary owns the external request, environment, lifecycle, output, and external failures; application policy and
interpretation remain outside it. Apply the same boundary to test fixtures unless external behavior itself is the
subject under test.

When code can reach the owner of a shared dependency, such as a scope, context, or container, or the object that
assembled the code, get the dependency from that owner when the owner holds its configuration, identity, cleanup, or
lifetime, such as a configured JSON mapper, an HTTP client, a connection pool, or a clock. Do not build a second
instance in an application class, helper, or test fixture: it lacks the owner's configuration and escapes its cleanup.
Build such a dependency only where its owner is assembled. Code that has no such owner, such as a standalone program's
entry point, builds its own without adding an owner. A value object, or an object used only within one operation, stays
local.

Keep a helper out of production when only tests use it. Make shared test support explicitly available to the tests that
need it, and move it into production only after identifying an actual production consumer. State a component's intended
concurrency guarantee in caller-visible terms, then choose state-management mechanisms that preserve it; do not add
concurrency machinery merely as speculative protection.

Expose only the operations intended callers need. Do not add a wrapper, override, helper, or command that merely passes
the same inputs to another operation; add one only when it changes behavior, visibility, contract, or composition. Do
not introduce a builder merely to reduce mandatory argument count; use one when optional values, independent defaults,
staged required-value checks, or named configuration materially improve the API.

When a caller-facing parameter represents one of a known finite set of domain choices, expose a constrained domain type
at that boundary. Use the language's idiomatic form, such as an enum, literal union, algebraic data type, or closed
value object; do not declare that type and then accept a broad primitive such as a string or number instead. Preserve
the constrained type through internal calls. At an untyped ingress such as a request, file, or command-line argument,
validate the raw value once and convert it to the constrained type before calling the domain API. Do not apply this rule
to genuinely open-ended text or numeric input. Test one accepted value and one excluded value at the public boundary.
Treat a boolean or null-sentinel parameter that selects between behaviors as such a choice when call sites would show
only a bare literal, such as `render(true)` or `find(null)`: split it into two named operations when each behavior is a
distinct operation, otherwise accept a constrained type whose values name the behaviors. A bare literal forces readers
to open the declaration and lets callers swap adjacent flags without a type error. Keep the boolean when the language
requires named arguments at the call site, or when the value is a genuine true/false domain fact, such as a setter for
an enabled state, rather than a behavior selector.

When code reads a structured document at an untyped ingress, such as a JSON or YAML file or a request body, check its
required fields once where it is parsed, reject a missing or malformed field with an error that names that field, and
pass on a domain type that holds the contract's fields instead of the parsed tree or map. Keep the parsed tree only
where the code's job is to handle any document, such as a formatter or a proxy that forwards documents unchanged.

When designing or changing an externally callable API, derive the caller-visible guarantees first. For each offered
input, output, option, overload, or operation, check whether it lets callers violate a required guarantee merely by
choosing the convenient option. Omit that option when it does; do not present an unsafe representation as a convenience
alternative.

Do not add or retain an overload, convenience method, adapter, default, or conversion that accepts or returns a
representation known to violate a primary guarantee. A safe core behind that entry point is still unsafe: callers can
choose the weaker path and lose the guarantee before the core can restore it. Reject the entry point instead of
converting it internally. A convenience is allowed only when it preserves every guarantee of the primary contract.

For example, an API whose monetary contract requires exact decimal values must not offer binary floating-point input or
output merely to simplify callers; use an exact decimal or domain money representation throughout that API. Likewise, an
API that must protect a secret must not accept a plaintext string merely because it is easy to pass. These are unsafe
entry points even when their implementation immediately converts the supplied value.

When an external boundary unavoidably supplies a less-safe representation, isolate its acceptance at that boundary,
validate and convert it immediately, and do not propagate it as an ordinary API choice.
