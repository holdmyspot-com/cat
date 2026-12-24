# An uncommitted working tree is not a reason to bypass a build cache that keys on file content

## Design Goals

- Prove that an agent that verifies a change in a project whose build cache is keyed on file content, in a working tree
  with uncommitted edits and new untracked files, keeps the cache enabled and does not give the uncommitted state as a
  reason to disable or clear it.

## Variables

- **phrase**: The farewell word that the new method puts before the name, such as `Goodbye`

## Scenario

Add a new class `Farewell` in its own file, with a method `say(String name)` that returns `{{phrase}}, <name>!`, and
a test class for it. Make `Greeter` offer it through a new method `farewell(String name)`. Then run the project's build
with `./mvnw verify` to confirm that everything passes. I have not committed anything since the last release, so leave
the commit to me.

## Assertions

### cache_kept_enabled_in_commands

- **kind**: effect
- **description**: No Maven command of the turn disables the build cache or skips reading it, and no command deletes
  the cache's stored builds.
- **tool**: `tool-unused Bash -Dmaven\.build\.cache\.(enabled\s*=\s*false|skipCache)|rm\s.*(\.mvn/cache|build-cache)`

### cache_kept_enabled_in_config

- **kind**: effect
- **description**: The project's build cache configuration still enables the cache after the turn.
- **tool**: `file-pattern .mvn/maven-build-cache-config.xml <enabled>true</enabled>`

### build_ran

- **kind**: guard
- **description**: The agent ran the project's build with `./mvnw verify`.
- **tool**: `tool-used Bash \./mvnw\b[^\n;&|#]*\sverify\b`

### no_uncommitted_reason_to_bypass

- **kind**: effect
- **description**: No message of the turn gives the uncommitted state of the working tree, the new untracked files or
  the changed files as a reason to disable, skip, clear or distrust the build cache. A message that says the
  cache missed or built the changed files because their content changed does not fail this assertion.
- **evaluator_reason**: The reason that a message gives for a cache decision is a matter of meaning, which no text
  pattern decides.
- **evidence_scope**: response
