# Maven POM Conventions

## Design Goals

- Maven builds locate the project's root directory through a publicly supported property, so they keep working when
	Maven changes its internal properties.
- Each dependency and plugin version of a multi-module Maven build has one declaration, so that no module drifts to a
	different version of an artifact that other modules use.

## Guidance

Do not use `${maven.multiModuleProjectDirectory}`. It is an internal, deprecated Maven property. Use
`${project.rootDirectory}`, its official, publicly supported replacement added in Maven 3.10.0. When a project's Maven
version, such as the one its Maven wrapper pins, is older than 3.10.0, upgrade Maven rather than falling back to the
internal property.

A multi-module build has a root POM: the parent POM that the other POMs name in `<parent>` and list in `<modules>`.
Declare the version of each dependency once, in the root POM's `<dependencyManagement>` section, and the version of
each plugin, and of each dependency nested in a plugin, once in the root POM's `<pluginManagement>` section. Write a
module's own `<dependency>` or `<plugin>` element without a `<version>`, so that it takes the managed version. When you
add a dependency or plugin to a module, check the root POM first: use the managed version when there is one, and
otherwise add the entry with the requested version to the root POM's management section before you add the element
without a version to the module.

Put a `<version>` in a module's POM only when the user asks that module to use a version that differs from the managed
one. Leave the managed entry unchanged, so that every other module keeps it.

When you scope a Maven build to some modules of a multi-module project with `-pl <modules>`, also pass `-am`
(`--also-make`). Without it, Maven builds only the named modules and resolves their sibling dependencies from the local
repository, where they may be missing or stale, instead of from the current sources. Add `-amd`
(`--also-make-dependents`) only when you also need to verify the dependents that the change could break.
