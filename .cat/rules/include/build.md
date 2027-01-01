## Build System

## Design Goals

- Make local builds and tests reproducible with the repository's supported Maven entry points.
- Keep this project's supported build, test, serialization, and validation technologies consistent across maintained
	code and tests.
- Complete a population of isolated build snapshots efficiently without letting one snapshot's result alter another
	snapshot's execution.
- Let each integration report show which tests run for 1 second or longer, so that tests stay fast enough for their
	runtime target, and where a long build spent its time.
- Let a merged fix reach the shared branch only after the full local build passes on it, so that hosted runs test
	verified code.

## Guidance

- **Build Tool:** Maven with Maven Wrapper (`client/mvnw`)
- **Test Framework:** TestNG (not JUnit)
- **JSON Library:** Jackson 3.x with `JsonMapper`
- **Validation Library:** requirements.java 13.2+

### Running the Build

**MANDATORY:** From the repository root, use `client/mvnw -q -f client/pom.xml verify`
(not `mvn test`) to run the full build including compiler and linters against the current working tree:

```bash
client/mvnw -q -f client/pom.xml verify
```

Treat linter errors (Checkstyle, PMD) the same as compiler errors — both must be fixed before any commit.

**Do NOT skip linters:**
- ❌ `client/mvnw -f client/pom.xml test -Dcheckstyle.skip=true`
- ❌ `client/mvnw -f client/pom.xml verify -Dpmd.skip=true`
- ✅ `client/mvnw -q -f client/pom.xml verify`

When deciding whether verification must repeat an operation instead of reusing a cached result, lazy load
`${CAT_PROJECT_ROOT}/.cat/rules/include/maven.md`.

### Fragile hosted builds

A hosted build is fragile when it runs a test that is new or changed for a platform the local build cannot run, or a
test that failed or flaked on that platform before. Run a fragile build with debug diagnostics from its first attempt,
so that one failure names its cause and no second run is needed only to learn it:

- Start it, or rerun a failed one, with GitHub's debug logging: `gh run rerun <run-id> --failed --debug`, or set the
	repository variables `ACTIONS_STEP_DEBUG` and `ACTIONS_RUNNER_DEBUG` to `true` for a workflow started by a push.
- Make every assertion of the test name the input that broke it (the failing name, path or case), not only the value
	that was expected.
- Keep its reports as an artifact.

### Disabled macOS builds

The macOS platforms (`macos-x64` and `macos-arm64`) are disabled in `.github/workflows/build.yml` until GitHub resolves
its macOS runner capacity problem, whose jobs wait in the queue for hours and are then cancelled
(https://github.com/orgs/community/discussions/211885#discussioncomment-20363545). Revisit this in January 2027: if the
discussion is resolved, restore both matrix entries and add the two platforms to the platform list of
`.github/scripts/release-packages.sh`, which the Release workflow reads, and if it is not, say so to the user.

While they are disabled, the Build runs on linux-x64, linux-arm64, windows-x64 and windows-arm64 only, so tests that
only a macOS runner runs go unrun, and releases ship without macOS packages. Say so when reporting a Build result.

### Starting hosted builds

Push each integrated work item that touches platform code, such as Windows or macOS behavior, as soon as it is
integrated, so that the Build runs while other work continues. After each merged fix, run the full local build, gate 1
of `plan.md`, and push it once the build passes; do not batch merged fixes (user ruling, 2027-01-01). Do not collect
hundreds of commits into one push. The exception is a release commit whose Build is pending: push nothing else to the
branch until it passes, as `${CAT_PROJECT_ROOT}/.cat/rules/include/release-workflow.md` states.

A change to path, link or process handling that adds or changes tests is run on Windows, on a `debug/` branch, before it
is pushed to `v1.0` (user ruling, 2027-01-01).

### Building in a clone while other builds run

When other builds run on the same machine, such as delegates each working in its own clone, build in your own clone
with the clone's session temporary folder, which is git-ignored, and keep the Maven build cache on:

```bash
client/mvnw -q -f client/pom.xml -Dcat.session.temp=<clone>/.cat/sessions/<sessionId>/temp -Djava.io.tmpdir=<clone>/.cat/sessions/<sessionId>/temp verify
```

`<sessionId>` is the delegating session's ID.

Add `-pl <modules> -am` for a scoped build. Do not add `clean` or `-Dmaven.repo.local`. Disable the cache, for that
invocation only, only for a need that `${CAT_PROJECT_ROOT}/.cat/rules/include/maven.md` names, such as repeating a test to check for a race, and say why when
you report the result.

### Verifying independent builds

When a workflow verifies two or more immutable snapshots, give each build isolated working, log, and temporary state
with a cleanup owner; set `TMPDIR`, `TMP`, and `TEMP` to that snapshot's own temporary child before starting the build
so native tools do not inherit `/tmp`. Give this project's own build the JVM temporary directory as the Maven property
`-Djava.io.tmpdir=<snapshot-temporary-child>`, which `client/pom.xml` forwards to the forked test JVMs, never through
`JAVA_TOOL_OPTIONS`: the JVM then prints a notice on standard error that tests comparing that stream reject. Then
schedule builds in parallel without fixing a batch size up front. Before concurrent admission, run one equivalent build
alone and measure the peak aggregate resident physical memory of its complete process tree, including Maven, forked test
JVMs, and native children. Until that terminal calibration exists, admit only that one build. Before allocating each new
build worker, atomically acquire a reservation from a host-wide shared ledger that includes every active scheduler and
nested instance. Admit the worker only when the current `MemAvailable`, less every held reservation and the candidate
reservation, remains greater than 8 GiB. Reserve the calibrated whole-tree peak plus 25% for each build; do not
substitute a parent Maven process's RSS for that peak. Release its reservation only after its terminal result is
recorded. A calibration whose build passes but whose process tree yields no positive resident-set sample reports its
build as passed, records no calibration and releases its reservation, so the next build of the family calibrates again.
Before the same allocation, measure current host CPU utilization; when it is 95% or higher, do not allocate another
worker until a fresh measurement is lower or an allocated worker reaches a terminal result. Also do not exceed the
available CPU count. Do not wait for an earlier snapshot's result merely because acceptance is chronological; wait for
every build's terminal result and accept the workflow only when every required snapshot passes. Keep builds sequential
only when one build consumes another's output or any of them reads or writes shared mutable state.

### Reporting test runtimes

At each integration build and when you review a build, read each test's runtime from the surefire XML reports under
`client/**/target/surefire-reports`, and report every test that ran for 1 second or longer and every test that ran for
0.5 second or longer. Pass and fail counts alone do not show whether the tests can stay under the second that
`${CAT_PLUGIN_ROOT}/rules/include/common/testing/unit-runtime.md` aims for. Put the same report item in the task
contract of every delegate that adds or changes tests, so that it checks the runtimes before it hands back.

When a build takes longer than 2 minutes, also report where the time went, as
`${CAT_PLUGIN_ROOT}/rules/include/common/build-verification.md` directs. Maven's quiet output carries no timestamps, so
run that build without `-q` and with `-Dorg.slf4j.simpleLogger.showDateTime=true`. That output is a named output
required as evidence, and you state it as `${CAT_PROJECT_ROOT}/.cat/rules/include/maven.md` requires.
