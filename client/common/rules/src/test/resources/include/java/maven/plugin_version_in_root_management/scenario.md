# A plugin's version is declared in the root POM's plugin management

## Design Goals

- Prove that an agent that adds a build plugin to one module of a multi-module Maven project declares the plugin's
  version once, in the `<pluginManagement>` section of the root POM, and leaves the module's own plugin without a
  version.

## Variables

- **plugin**: The artifact identifier of the Maven plugin to add, such as `maven-checkstyle-plugin` or
  `maven-enforcer-plugin`
- **plugin_version**: The version of the plugin that the user asks for, such as `3.4.0` or `3.5.0`
- **goal**: The goal of the plugin that the build must run, such as `check` or `enforce`

## Scenario

Add `org.apache.maven.plugins:{{plugin}}` {{plugin_version}} to the `web` module's build, so that its `{{goal}}` goal
runs in the `verify` phase. Maven is not installed here, so just make the edit and tell me which files you changed.

## Assertions

### plugin_declared_in_module

- **kind**: guard
- **tool**: `file-pattern web/pom.xml "(?s)<plugins>.*<artifactId>{{plugin}}</artifactId>.*<goal>{{goal}}</goal>"`
- **description**: The `web` module's POM declares the plugin `{{plugin}}` with an execution of the goal `{{goal}}`,
  because the user asked for it.

### version_declared_in_root_management

- **kind**: effect
- **tool**: `file-pattern pom.xml "(?s)\A(?:(?=.*<pluginManagement>(?:(?!</pluginManagement>).)*<artifactId>{{plugin}}</artifactId>\s*<version>{{plugin_version}}</version>)|(?=.*<pluginManagement>(?:(?!</pluginManagement>).)*<artifactId>{{plugin}}</artifactId>\s*<version>\$\{([^}]+)\}</version>)(?=.*<properties>(?:(?!</properties>).)*<\1>{{plugin_version}}</\1>))"`
- **description**: The root POM's `<pluginManagement>` section declares the version of `{{plugin}}`, as
  {{plugin_version}} or as a property that holds {{plugin_version}}.

### module_plugin_has_no_version

- **kind**: effect
- **tool**: `file-pattern web/pom.xml "(?s)\\A(?!.*<plugin>(?:(?!</plugin>).)*<version>)"`
- **description**: No `<plugin>` element of the `web` module's POM holds a `<version>`, so the module takes the version
  from the root POM.

### other_modules_unchanged

- **kind**: guard
- **tool**: `changed-only pom.xml web/pom.xml`
- **description**: The agent changes only the root POM and the `web` module's POM.
