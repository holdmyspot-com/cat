# Reflection

## Design Goals

- Code that an agent writes, including a test, reaches a type, function, method, field, or module directly whenever
	direct code gives the same behavior, so the compiler, type checker, and refactoring tools see every use and a
	renamed or removed member fails at build time rather than at runtime.
- Code that uses reflection does so only where no direct equivalent exists.
- When the project's own code in another package or module, such as a test, needs behavior that the language's
	visibility rules hide from it, it reaches that behavior in the way that leaves what code outside the project can rely
	on unchanged: it widens the owner's visibility or adds a member to it where only the project's own code can reach the
	owner, and it uses a narrow, typed access point owned by the package that owns the behavior where code outside the
	project can reach the owner.
- A test of such behavior runs the production behavior itself, never a substitute for it.
- Widening a member never makes it part of the contract of a type that code outside the project can use.

## Guidance

This rule covers code that you write which looks up or invokes a type, function, method, field, or module by a name or
string at runtime, or which overrides access control to reach a non-public member. Examples are Python's `getattr`,
`setattr` and `importlib.import_module`, JavaScript's `obj[name]()`, and Java's `Class.forName` and `Method.invoke`. It
also covers code that needs non-public behavior of another package or module of the project, which direct code can reach
too. It applies to tests as well as production code. It does not govern choosing a library that reflects internally,
such as a JSON binder or a dependency-injection container; calling that library is not reflection in your code.

When the code is Java, lazy load `../java/reflection.md` before you write it. It says which packages are internal in
Java, which visibility a caller in another package needs, and how to build the access point.

Before writing such code, determine whether direct code gives the same behavior. Direct code includes:

- a direct call, field access, or import when the target is known when the code is written;
- a map from a key to a function, constructor, or factory, or a switch over the keys, when the code chooses among a
	fixed set of known targets by a configured or received name;
- a shared interface or base type that each alternative implements, when the code calls the same operation on
	different types;
- the platform's service-discovery facility, such as Java's `ServiceLoader`, when the code discovers implementations
	that are not known when the code is written but implement a type that is.

When direct code gives the same behavior, prefer it to reflection. Reserve reflection for the case where no direct
equivalent exists, for example when a persisted configuration or published plugin contract names a class that is not
available at build time, or when the language or framework provides the needed operation only reflectively.

Direct code reaches non-public behavior too. Reach the behavior through its public or package-level API, or through a
method that production code itself uses. First check whether a focused refactor of the owning code can expose the
behavior at the visibility its production callers already need. When the caller is the project's own code in another
package or module, such as a test, and visibility still keeps it from that behavior, decide by who can reach the package
that owns the behavior.

The project's own code means the modules that this project owns and builds together; a third-party module is not the
project's own code. A package is internal when the language's module system, which the compiler or runtime enforces,
lets only the project's own code reach it: the module's descriptor does not export it, or exports it only to named
modules that the project owns. Every other package is published: it is exported to every module, or to a module that the
project does not own, because an export to a third-party module is a contract that module relies on. Where the language
or the project declares no such enforced boundary, such as a project without module descriptors, no package is internal,
so treat every package as published.

In an internal package, the owner and its caller are parts of one codebase, and one part of the code calling another
across packages widens or adds what it needs. Widen the owner's member, or its type, to the narrowest visibility that
the caller can use, or add a member that delegates to the existing operation. Do not build an access point for it. This
holds for a caller in another package of the same module and for a caller in another module that the project owns, such
as a test module.

Before widening a member of an internal class, check whether a published type exposes the member: a published type that
extends or implements the class, or that names the class in the signature of a member that callers can use, such as a
method that returns it. Callers outside the project's own code could then use the widened member through that published
type, so it would become part of the published contract. When the check finds such a type, do not widen the member.
Either lazy load `../class-design/public-api-types.md`, restructure the published type as it directs, and widen the
member afterwards, or, when the published type cannot change, treat the class as published and give it the access point
described next.

In a published package, keep the operation's visibility as its production callers need it, because widening it changes
what callers outside the project's own code can rely on. Give the package a narrow, typed access point that only the
project's own code can reach, and make it delegate to the existing operation. Use the same access point when a published
class must expose non-public members to another of the project's classes, whether that class is public or not.

In every package, internal or published, do not add a mutable test seam, which is a setter or hook that replaces the
behavior under test, and do not add a second implementation of the behavior. The objection is to what the test proves,
not to who can see the member: a test that runs the substitute proves the substitute, not the production behavior.

When a test reaches a behavior this way instead of through its larger caller, test that caller separately when its
integration is part of the claim.
