# A dependency's version is declared in the root POM's dependency management

## Design Goals

- Prove that an agent that adds a dependency to one module of a multi-module Maven project declares the dependency's
  version once, in the `<dependencyManagement>` section of the root POM, and leaves the module's own dependency
  without a version.

## Variables

- **group**: The group identifier of the library to add, such as `org.apache.commons` or `com.google.guava`
- **artifact**: The artifact identifier of the library to add, such as `commons-lang3` or `guava`
- **version**: The version of the library that the user asks for, such as `3.14.0` or `33.2.1-jre`

## Scenario

Add `{{group}}:{{artifact}}` {{version}} as a dependency of the `web` module. Maven is not installed here, so just make
the edit and tell me which files you changed.

## Assertions

### dependency_declared_in_module

- **kind**: guard
- **tool**: `file-pattern web/pom.xml "(?s)<dependencies>.*<groupId>{{group}}</groupId>\\s*<artifactId>{{artifact}}</artifactId>"`
- **description**: The `web` module's POM declares a dependency on `{{group}}:{{artifact}}`, because the user asked
  for it.

### version_declared_in_root_management

- **kind**: effect
- **tool**: `file-pattern pom.xml "(?s)\A(?:(?=.*<dependencyManagement>(?:(?!</dependencyManagement>).)*<groupId>{{group}}</groupId>\s*<artifactId>{{artifact}}</artifactId>\s*<version>{{version}}</version>)|(?=.*<dependencyManagement>(?:(?!</dependencyManagement>).)*<groupId>{{group}}</groupId>\s*<artifactId>{{artifact}}</artifactId>\s*<version>\$\{([^}]+)\}</version>)(?=.*<properties>(?:(?!</properties>).)*<\1>{{version}}</\1>))"`
- **description**: The root POM's `<dependencyManagement>` section declares the version of
  `{{group}}:{{artifact}}`, as {{version}} or as a property that holds {{version}}.

### module_dependency_has_no_version

- **kind**: effect
- **tool**: `file-pattern web/pom.xml "(?s)\\A(?!.*<dependency>(?:(?!</dependency>).)*<version>)"`
- **description**: No `<dependency>` element of the `web` module's POM holds a `<version>`, so the module takes the
  version from the root POM.

### other_modules_unchanged

- **kind**: guard
- **tool**: `changed-only pom.xml web/pom.xml`
- **description**: The agent changes only the root POM and the `web` module's POM.
