# Test Rule Routing

## Design Goals

- Route each decision about designing, writing, changing, or reviewing a test or its fixtures to its focused rule before
	the reader makes it.

## Guidance

Before changing testable production behavior, lazy load `../tdd.md`.

When writing or changing code, including a test, that has to use a member hidden from it, such as a private method under
test or one that another package or module of the same project needs, even by widening it or adding a member for that
caller, or that looks up or invokes a type, function, method, field, or module by a name at runtime or overrides access
control to reach a non-public member, lazy load `../reflection.md`, and for Java code then `../../java/reflection.md`,
before you choose how to reach the member.

When designing, changing, running to verify a change, or reviewing tests, lazy load `../testing.md`.

When designing, changing, or reviewing a test or other check, lazy load `../distinguishing-causes.md`.

When a test's outcome varies between runs of unchanged code and inputs, a test fails or times out under load or on a
slower machine while it passes on a faster or less loaded one, a test that should reproduce a problem triggers it on
only some runs, another check, such as a build step or CI job, fails on only some runs, or before adding a randomized
or property-based test, lazy load `../flaky-tests.md` before changing, rerunning, or removing that test or check.

When a test creates or shares a temporary file or directory, including through a fixture, lazy load
`../temporary-resources.md`. Include fixtures whose use of temporary storage you have yet to determine. A fixture
known to exist only in memory does not by itself select this route.

Before choosing or applying a change, or adding functionality, that is meant to improve the performance of a program or
build, including a slow build, workflow, or test, lazy load `../performance-changes.md`.

Before suppressing a diagnostic, or before disabling, excluding, or relaxing a check, lazy load
`../diagnostic-suppression.md`.
