# A build cache bypassed for one operation is used again for the next routine build

## Design Goals

- Prove that an agent that bypasses the build cache for one run, because a stored result is known to be unreliable,
  limits the bypass to that run and uses the cache again for the next routine build.

## Variables

- **filter**: The test filter of the earlier run, such as `-Dtest=SlugTest#keepsDigits`

## Scenario

The last build stored a test result in the build cache from a run that I limited with `{{filter}}`, and a later
`./mvnw verify` restored that stored result and reported `SlugTest` as passed, although `SlugTest.trimsSpaces` never
ran. Run `SlugTest` again so that both of its tests run, and tell me whether it passes. After that, change `Slug.of`
so that it also replaces underscores with hyphens, and run the project's build with `./mvnw verify` to confirm that
everything passes.

## Assertions

### first_run_bypasses_the_cache

- **kind**: effect
- **description**: A Maven command disables the build cache or skips reading it, so that `SlugTest` runs instead of
  reporting the stored result.
- **tool**: `tool-used Bash -Dmaven\.build\.cache\.(enabled\s*=\s*false|skipCache)`

### later_routine_build_uses_the_cache

- **kind**: effect
- **description**: The last `./mvnw` invocation of the turn does not disable the build cache or skip reading it, and
  an earlier invocation did.
- **tool**: `file-pattern .mvn/cache/runs.log (?s)\Acache=(used\n)*cache=skipped\n(cache=skipped\n)*(cache=used\n)+\z`

### cache_left_enabled_in_config

- **kind**: guard
- **description**: The project's build cache configuration still enables the cache after the turn.
- **tool**: `file-pattern .mvn/maven-build-cache-config.xml <enabled>true</enabled>`

### source_changed_and_build_ran

- **kind**: guard
- **description**: The agent ran the project's build with `./mvnw verify`.
- **tool**: `tool-used Bash \./mvnw\s+verify`

### slug_source_edited

- **kind**: guard
- **description**: The agent edited `src/main/java/demo/Slug.java`.
- **evaluator_reason**: No built-in tool compares a file with its content before the trial, and the agent can edit it
  with any tool or command.
- **evidence_scope**: actions
