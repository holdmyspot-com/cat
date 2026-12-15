# Public API Types

## Design Goals

- A public type's contract consists only of types and members that its callers can see: no non-public type becomes part
	of it by being a supertype of the public type or by appearing in the signature of one of its public members.
- Behavior that a public type shares with a non-public type reaches the public type by composition or through a narrow
	access point, so the non-public type stays free to change and nothing in it is published by accident.

## Guidance

A public API is the set of types and members that code outside their own package or module can use. A type is non-public
to the callers of a public type when the language's access control keeps them from naming it, such as a type that is
visible only within its package or module, or a type in a package that its module does not export to them.

When you declare or change a public type, or review a public API, check each position in which the public type names
another type: the type it extends or implements, and the declared type of each parameter, return value, field, thrown or
raised error, and type argument or bound in the signature of a member that callers can use. Do not let a public type use
a non-public type in any of these positions. Callers can then reach every member of the non-public type that the public
type inherits or hands out, so those members become part of the public contract: callers rely on them, and the
non-public type can no longer change or hide them.

Choose the first change that applies:

1. When callers need only a capability of the non-public type, name a public type that provides it, such as a public
	interface that the public type implements.
2. When the public type needs the non-public type's behavior for its own implementation, hold the non-public type in a
	non-public field and forward only the operations that the public type is meant to offer (composition).
3. When another part of the project, such as a test, needs the non-public type's members, give the package that owns
	them a narrow, typed access point that only the project's own code can reach and that delegates to the existing
	operation, instead of a public member.
4. When callers need the type itself, make it public on purpose: review each member that callers can then reach as a
	contract that later changes must preserve, and narrow the members that they should not use.

The check does not apply to a non-public type that names other non-public types in its own signatures, to a public type
that holds a non-public type in a non-public field or local variable, or to a non-public type that extends or implements
a public type: none of them gives callers a way to reach the non-public type's members.
