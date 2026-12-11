# Testing and Build Rule Routing

## Design Goals

- Route each test, build, and CI decision to its focused rule before the reader changes, runs, or reports on it.
- After an infrastructure failure, rerun only the failed jobs of the same run when its gate accepts a later attempt,
	so that the work that passed is not repeated.

## Guidance

When the project's build, tests or scripts fail on a machine other than the local one, such as in CI, a hosted workflow
or a remote build or test host, whatever the task is called, such as fixing failing tests, a red build or a release step
that waits for a required check, lazy load `../ci-debugging.md` before retrying the run, changing code to fix it or
delegating its fix. Do
not load it for a production incident, or for an infrastructure failure, which the project's commands did not cause: no
runner assigned, a service or network outage, a quota or rate-limit refusal, or the platform cancelling the job or
timing it out before the project's commands ran. For such an infrastructure failure, rerun only the failed jobs of the
same run, when its gate accepts a later attempt, instead of starting a new full run. A flaky test or a timeout inside
the project's own steps is a project failure. When the cause is unclear, such as a job killed abruptly or a runner lost,
first lazy load `../runner-memory.md`. Then rerun the job once, as that rule directs, without loading
`../ci-debugging.md`, and lazy load it if the same failure occurs again.

When writing or changing a CI job, workflow step or build script that compiles, links or tests on a runner or other
machine with limited memory, lazy load `../runner-memory.md`.

After you read the log of a job that failed on another machine, and before you choose a fix, lazy load
`../upstream-fallbacks.md` when the log shows a download from an upstream server that failed because the server could
not be reached, whether or not you loaded `../ci-debugging.md`.

Before dispatching a CI or hosted run to test changed workflow commands, or to investigate an unresolved project
failure that needs the failing worker's state or a retry in its workspace, lazy load `../remote-runner-testing.md`.
The diagnostic trigger applies even when the workflow and command are unchanged.

Before dispatching, pushing or rerunning a hosted build that runs a test that is new or changed for a platform that
the local build cannot run, or a test that failed or flaked on that platform before, lazy load
`../fragile-hosted-builds.md`.

Before starting a run of a workflow that publishes, such as by pushing a release tag or dispatching a deployment, lazy
load `../publishing-workflows.md`.

Before changing testable production behavior, lazy load `../tdd.md`.

When designing, changing, running to verify a change, or reviewing tests, lazy load `../testing.md`.

When designing, changing, or reviewing a test or other check, lazy load `../distinguishing-causes.md`.

Before preparing, starting, dispatching or requesting, or handing to an agent, a build, test suite, workflow run, live
check, end-to-end run or probe whose setup or execution takes many minutes or draws on shared capacity, such as the
runners of a hosted workflow, before pushing integrated work that needs a slow or queued hosted run, before publishing a
new build while such a run uses the current one, when a change lands while such a run that you started is in progress,
and when a job of such a run that you started has failed while other jobs of it are queued or running, lazy load
`../expensive-verification-runs.md`.

When a test's outcome varies between runs of unchanged code and inputs, a test fails or times out under load or on a
slower machine while it passes on a faster or less loaded one, a test that should reproduce a problem
triggers it on only some runs, another check, such as a build step or CI job, fails on only some runs, or before adding
a randomized or property-based test, lazy load `../flaky-tests.md` before changing, rerunning, or removing that test or
check.

When a test creates or shares a fixture, lazy load `../temporary-resources.md`.

When running a build, when a revision's tests are about to run again (a rerun, a filtered subset, a repeated stress run
or a run on another machine), or when selecting, configuring, or reusing a build or workflow cache, or relying on a
registry or other service that many jobs call, or building a dependency once for the jobs of a workflow to share, lazy
load `../build-caching.md`.

When writing or changing a build or job step that downloads dependencies, packages or tools from one upstream server,
lazy load `../upstream-fallbacks.md`.

When creating, updating, or debugging a build script, pipeline, or multi-step build, introducing or repairing an
expensive many-unit workflow, or when a build run fails with errors to fix, lazy load `../build-workflow.md`.

When writing or changing a CI step that deletes preinstalled tools, caches or other files to free disk space on a
runner, or when a job failed for lack of disk space, lazy load `../runner-disk-space.md`.

Before selecting or reporting a command or a CI run as evidence that a project's build or tests pass, lazy load
`../build-verification.md`.
