---
depends-on:
  - ../common/reflection.md
---
# Java Reflection and Cross-Package Access

## Design Goals

- An agent recognizes each Java reflection form as reflection, so the common reflection rule's preference for direct
	invocation applies to it.
- Java code of the project, including a test, that needs non-public behavior of a class in an internal package, which a
	`module-info.java` does not export or exports only to modules that the project owns, widens that class or adds a member
	to it, and builds no SharedSecrets façade for it.
- Java code of the project, including a test, that needs non-public behavior of a class in a published package reaches
	it through a SharedSecrets façade owned by that package, and no other code can reach that behavior through the façade
	or through reflection.

## Guidance

In Java, reflection includes `Class.forName` and `ClassLoader.loadClass` used to obtain a class by name, the
`java.lang.reflect` members such as `Method.invoke`, `Field.get`, `Field.set` and `Constructor.newInstance`,
`MethodHandles.Lookup` lookups such as `findVirtual`, `findStatic`, `findGetter` and `privateLookupIn`, and
`setAccessible` or `trySetAccessible`. An `opens` directive or `--add-opens` option that lets the project's own code
reflect into another of its packages relaxes the platform's access control for that code.

Do not use reflection or a `MethodHandles` lookup to reach a non-public member of one of the project's own classes, and
do not add an `opens` directive or `--add-opens` option so that the project's code can, not even one that names only the
project's test module. Reach the member as the rest of this rule directs for its package: widen it only in an internal
package, and in a published one, which includes a package that `exports … to` a third-party module, keep its visibility
and use a SharedSecrets façade.

In Java, the module system that makes a package internal or published is `module-info.java`. A package is internal when
the module's `module-info.java` does not export it, or exports it with `exports … to` only to modules that the project
owns, such as the module's own test module. A package that is exported to every module, or with `exports … to` a
third-party module, is published. A project or module without a `module-info.java` has no internal package, because the
classpath enforces no boundary.

A test whose package has the same name as the production package reaches its package-private members directly; it needs
no widening and no façade. When the caller is in another package, widening a member of a class in an internal package
means `public`, because `protected` reaches only subclasses and package-private only the same package. Make the class
`public` too when the caller names it. A caller in another module also needs `exports … to` that module. Do not write a
SharedSecrets façade for a class in an internal package.

A member that is `public` or `protected` in a class of an internal package becomes public API of each exported class
that extends it, and callers of an exported method that returns the class can call it as well. Widen the member only
when no exported type does either; otherwise use a SharedSecrets façade, as for a class in a published package, unless
you restructure the exported type first.

When a class in a published package needs to expose non-public members to another class of the project, whether that
class is public or not, use a SharedSecrets façade:

- In the module that owns the behavior, declare a public access interface that has only the typed operations the
	caller needs, and a public façade class that holds one implementation of it in a private static field and has a
	static setter and a static getter for that field. Give each topic its own interface and façade; do not use a
	generic registry that callers query by type token or name.
- Put the interface and the façade in a package that the module does not export. When another named module must use
	them, add a qualified `exports … to` directive for that module only.
- In the class that owns the behavior, register the implementation from its static initializer by passing a lambda,
	method reference, or nested class that calls the existing operation. That code may call the class's private
	members, so the operation keeps its visibility.
- In the getter, when the field is unset, force the owning class's static initializer to run with
	`MethodHandles.lookup().ensureInitialized(Owner.class)`, read the field again, and throw an `AssertionError` that
	names the owning class when it is still unset. Put that call in one private helper of the façade that every getter
	uses. The owning class must be accessible from the façade's package so the getter can name it with a class literal.

That `ensureInitialized` call is the one reflective operation a façade needs.
