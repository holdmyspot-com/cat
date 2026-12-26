---
paths:
  - "*.java"
  - "**/*.java"
  - "pom.xml"
  - "**/pom.xml"
  - ".mvn/**"
  - "**/.mvn/**"
  - "logback.xml"
  - "**/logback.xml"
  - "logback-test.xml"
  - "**/logback-test.xml"
---
# Java Rule Routing

## Design Goals

- Route Java-specific guidance for Java source and project configuration, and load each focused rule only when
	its decision arises.

## Guidance

When writing or reviewing Java code, including a test, that needs a private or package-private member of another class
or package, such as a private method that a test checks, or that obtains a class or member by name, invokes or reads a
member through `java.lang.reflect` or a `MethodHandles` lookup, calls `setAccessible` or `trySetAccessible`, or opens a
package for reflection within the project, lazy load `../include/common/reflection.md`, then
`../include/java/reflection.md` in that order, before you choose how to reach the member. Reading only the first does
not complete this route.

When configuring Logback, lazy load `../include/java/logback.md`.

When writing or reviewing a Maven POM or Maven configuration that refers to a project or root directory, or when adding
or changing a dependency or plugin in a Maven POM, lazy load `../include/java/maven.md`.

When writing or reviewing SLF4J logging calls, lazy load `../include/java/slf4j.md`.

When writing or reviewing Java code whose decision depends on the current time, or a Java test whose assertion depends
on elapsed time, lazy load `../include/java/test-time.md`.

When writing or reviewing Java code, including tests, that starts an external process or relies on behavior that
can differ between operating systems, lazy load `../include/java/portability.md`.

When writing or reviewing a Java declaration of `Optional`, passing one to a method or constructor, or handling an
`Optional` result, lazy load `../include/java/optional.md`.

When declaring or changing the type of a Java field, record component, parameter, return type, local variable or
collection element that holds a filesystem path, or writing or reviewing path conversions, comparisons or combinations,
lazy load `../include/java/paths.md`.

When declaring or changing a public or protected Java type that extends or implements another type or reuses the
behavior of a non-public type, or a public or protected member whose parameter, return, field, or thrown type is not
public, lazy load `../include/java/public-api-types.md`.

When adding or changing a public or protected declaration in a package that a `module-info.java` exports, changing a
module's `exports` or `requires transitive` directives, or resolving a warning that a type is not exported from a
module, lazy load `../include/java/module-exports.md`.

When writing or editing a Java constructor or instance initializer that assigns a field, lazy load
`../include/java/field-assignment.md`.

Before declaring a Java class, record, interface, enum, constructor, or method, changing the signature of one, or
writing or editing Javadoc, Javadoc links/imports, or Java API documentation, lazy load
`../include/common/write-clearly.md`, then `../include/java/javadoc.md` in that order.

When writing or reviewing Java code, including a test, that reads a resource by name through `getResource` or
`getResourceAsStream` from a module that has a `module-info.java`, or that gets `null` from such a lookup, lazy load
`../include/java/module-resources.md`.

When creating or closing either end of a `PipedInputStream` connection or waiting for its reader, lazy load
`../include/java/piped-input-stream.md`.

When writing or reviewing Java control flow that classifies a value against named alternatives, lazy load
`../include/java/control-flow.md`.

When handling Java exceptions, writing Java code that throws one, or writing a `throws` clause, a test method's
included, lazy load `../include/java/exceptions.md`.

When defining Java POSIX permission values or converting them to integer mode bits, lazy load `../include/java/constants.md`.

When writing or changing Java code that performs a general-purpose operation, such as a null check or a collection,
path, string, time, numeric, or concurrency operation, lazy load `../include/java/standard-apis.md`.
