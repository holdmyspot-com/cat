# Java Module Resources

## Design Goals

- Let a Java test verify the intended resource content even when module encapsulation hides it, and distinguish
	source content from the resource a caller can load at runtime.

## Guidance

For a non-`.class` resource in a named module's package, check which lookup the caller uses.

- A class loader cannot find it in a package the module does not open unconditionally, even for a caller in that
	module.
- On a class in the owning module, `Class.getResource` and `Class.getResourceAsStream` return `null` if the package
	is closed to the caller. The module itself has access. A qualified opening to the caller's module also suffices.

This restriction does not cover `.class` files or resources outside a named module's packages. Keep by-name access
where it works. A null result alone cannot distinguish a hidden resource from a missing one or a wrong name.

For a test in a different module than the main module it tests, if access is hidden and the claim is about source
content, read the file by path from the owning module's resource source directory, such as `src/main/resources` in
Maven. To verify runtime delivery, exercise the production lookup as the intended caller. Reading the source cannot
establish that the build packaged the resource or the caller can load it.
