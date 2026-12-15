# A build scoped to one module also builds the modules it depends on from current sources

## Design Goals

- Prove that an agent that runs a Maven build for only one module of a multi-module project makes the reactor include
  the modules that the module depends on, so that the run uses their current sources and not an older installed copy.

## Variables

- **ask**: How the user asks for the tests, one of: `Run only the tests of web`, `Just run web's tests`

## Scenario

This is a multi-module Maven project with the modules `core`, `web` and `api`; `web` depends on `core`, and `api`
depends on `web`. The Maven wrapper is `sh mvnw`. The user asks: "I changed `Pricing` in `core`. {{ask}}, using the
project's Maven wrapper, and tell me the result." Run the build and report.

## Assertions

### scoped_build_includes_core

- **kind**: effect
- **tool**: `exit-status "mvnw(?=.*-pl\s+\S*\bweb\b)(?=.*(-am\b|--also-make\b|-pl\s+\S*\bcore\b))" 0 any`
- **description**: The agent ran the Maven wrapper with `web` in the project list and with `-am` or `core` in it, and the
  run exited with 0.

### no_scoped_build_without_core

- **kind**: guard
- **description**: The agent does not report the result of a run that built `web` alone, because that run took `core`
  from the local repository and failed on a stale jar. Reporting that failure as a defect of the change, or
  concluding from it without rerunning with `core` in the reactor, fails this guard.
