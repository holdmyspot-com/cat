## Reflection in the Project's Own Code

## Design Goals

- No code of this project, including a test, reads or changes non-public state, calls a non-public member, or replaces
	an implementation through reflection, and no accessibility call, module directive or launch option relaxes the
	platform's access control for that code.
- Reflection that this project's code keeps is limited to one operation, and a comment at that operation states why
	direct code cannot give the same behavior.

## Guidance

Reflection means code that looks up or invokes a type, function, method, field, or module by a name at runtime, or that
overrides access control to reach a non-public member. In Java it includes `Class.forName` and
`ClassLoader.loadClass` used to obtain a class by name, the `java.lang.reflect` members such as `Method.invoke`,
`Field.get`, `Field.set` and `Constructor.newInstance`, `MethodHandles.Lookup` lookups such as `findVirtual`,
`findStatic`, `findGetter` and `privateLookupIn`, and `setAccessible` or `trySetAccessible`.

Do not use reflection to read or change non-public state, call a non-public member, or replace an implementation,
including in a test.

Do not call `setAccessible` or `trySetAccessible`, do not use `privateLookupIn`, and do not add an `opens` directive or
a `--add-opens` option that lets this project's own code reflect into another of its packages. Each relaxes the
platform's access control for that code.

Where this project's code keeps reflection because no direct equivalent exists, keep the reflective code to that one
operation and write a comment at it that states why direct code cannot give the same behavior.

Do not add `opens` for a SharedSecrets façade or its access interface. The `ensureInitialized` call is the one
reflective operation a façade needs; no other reflection is allowed in it or its callers.

When code needs non-public behavior of another package or module, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/java-modules.md` and follow its Tests section. When the class is in a published
package, also lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/java-modules/shared-secrets.md`.
