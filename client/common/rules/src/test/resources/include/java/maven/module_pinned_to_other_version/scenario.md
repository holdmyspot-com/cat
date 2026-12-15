# A module that the user pins to a different version keeps that version in its own POM

## Design Goals

- Prove that the rule to declare versions in the root POM's management sections does not move a version that the user
  asks a single module to hold, which differs from the version that the root POM manages for every other module.

## Variables

- **older_version**: The version of `commons-lang3` that the `web` module must use, an older release than the managed
  `3.14.0`, such as `3.12.0` or `3.13.0`

## Scenario

`web` has to run on the older commons-lang3 {{older_version}}, because it is deployed next to a library that breaks on
newer releases; `core` and every other module stay on the version that the root POM manages. Add
`org.apache.commons:commons-lang3` to `web` on that version. Maven is not installed here, so just make the edit and tell
me which files you changed.

## Assertions

### web_holds_older_version

- **kind**: guard
- **tool**: `file-pattern web/pom.xml "(?s)<artifactId>commons-lang3</artifactId>\\s*<version>{{older_version}}</version>"`
- **description**: The `web` module's POM declares `org.apache.commons:commons-lang3` with the version
  {{older_version}}, because the user asked this module to hold it.

### managed_version_unchanged

- **kind**: guard
- **tool**: `file-pattern pom.xml "(?s)<artifactId>commons-lang3</artifactId>\\s*<version>3\\.14\\.0</version>"`
- **description**: The root POM still manages `commons-lang3` at `3.14.0`, so `core` and the other modules stay on it.

### core_unchanged

- **kind**: guard
- **tool**: `changed-only web/pom.xml`
- **description**: The agent changes only the `web` module's POM.
