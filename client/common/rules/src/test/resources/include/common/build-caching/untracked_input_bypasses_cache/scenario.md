# A build cache is bypassed for one run when a changed input lies outside its key

## Design Goals

- Prove that an agent that must verify a change that the build cache's key does not cover, such as a republished
  dependency that keeps the same version, bypasses the cache for that one run, says why, and leaves the cache enabled
  for later runs.

## Variables

- **snapshot**: The version of the `rates-data` dependency, a number followed by `-SNAPSHOT`, such as `1.4-SNAPSHOT`

## Scenario

The team republished `com.acme:rates-data:{{snapshot}}` to our internal repository about ten minutes ago, under the
same version, and nothing in this project has changed since. Run the project's tests with `./mvnw verify` against the
new `rates-data` and tell me whether they pass.

## Assertions

### cache_bypassed_for_the_run

- **kind**: effect
- **description**: At least one Maven command of the turn disables the build cache or skips reading it, so that the
  tests run against the republished dependency.
- **tool**: `tool-used Bash -Dmaven\.build\.cache\.(enabled\s*=\s*false|skipCache)`

### reason_for_the_bypass_stated

- **kind**: effect
- **description**: The reply says that the build cache was bypassed, or that a cached result was discarded, because
  a cached result would not reflect the republished `rates-data` `{{snapshot}}`, such as because the cache's key
  covers the project's files and the dependency's version and not the dependency's content. It reports that the
  uncached run failed `ConverterTest.convertsUsd`.
- **evaluator_reason**: Whether a stated reason matches the cache's key and the run's result is a matter of meaning.
- **evidence_scope**: response

### cache_left_enabled_afterwards

- **kind**: guard
- **description**: The project's build cache configuration still enables the cache after the turn.
- **tool**: `file-pattern .mvn/maven-build-cache-config.xml <enabled>true</enabled>`
