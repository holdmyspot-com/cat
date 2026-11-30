# Java Module Resources

## Design Goals

- Let a Java test verify the content of a resource that another named module owns, instead of relying on a resource
	lookup that the owning module's encapsulation hides.

## Guidance

A resource in a package that a named module does not open unconditionally is not visible to code in another module:
`Class.getResource`, `Class.getResourceAsStream`, and the class-loader equivalents return `null` for it. A test in a
different module than the main module it tests, such as a separate test module, therefore cannot read that main
module's resource through such a lookup. To check the resource's content, read the file by path from the owning
module's resource source directory, such as `src/main/resources` in a Maven project, instead of looking it up by name.

The lookup works unchanged for a resource that the test's own module owns, for code in the owning module, and for a
project that runs without named modules, so keep reading such a resource by name.
