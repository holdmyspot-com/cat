---
depends-on:
  - ../class-design/public-api-types.md
---
# Java Public API Types

## Design Goals

- A public Java class, interface, or record takes no non-public type as a supertype or in the signature of a public or
	protected member, so no member of a non-public type becomes public API through it.

## Guidance

In Java, a type is non-public when it is package-private, or is a private or package-private nested type, or is public
but in a package that `module-info.java` does not export to the callers. A public class that extends a package-private
class publishes every public and protected member that it inherits from it:

```java
class Totals
{
	public long total()
	{
		...
	}
}

public class Invoice extends Totals
{
}
```

Callers of `Invoice` can call `total()` and subclass `Invoice` to override it, so `Totals` can no longer change or drop
`total()` freely. Hold the helper in a private field and forward the operations that `Invoice` offers:

```java
public final class Invoice
{
	private final Totals totals = new Totals();

	public long total()
	{
		return totals.total();
	}
}
```

The same holds for `implements`, for the parameter, return, field, and `throws` types of a public or protected method,
for the component types of a public record, and for the type arguments and bounds in those signatures. A package-private
class that extends or implements a public type is fine.
