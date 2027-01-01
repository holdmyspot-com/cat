# Fragile Hosted Builds

## Design Goals

- One failure of a fragile hosted build names its cause, so that no second hosted run is needed only to learn it.
- A change to how paths, links or processes are handled, when it adds or changes a test for a platform that the local
	build cannot run, is seen passing on that platform before it reaches a shared or release branch.

## Guidance

A hosted build is fragile when it runs a test that is new or changed for a platform that the local build cannot run, or
a test that failed or flaked on that platform before. Before you dispatch, push or rerun a fragile build, set it up to
run with full diagnostics from its first attempt:

- Make every assertion of the test name the input that broke it, such as the failing name, path or case, and not only
	the value that was expected.
- Keep complete, untrimmed stack traces in its reports, using the test tool's option that disables trimming.
- Keep its reports as an artifact that survives the run.
- Enable the hosted provider's debug logging for the run. For GitHub Actions, load `ci-debugging/github-actions.md`.

`diagnostic-runs.md` governs the runs that follow a failure; this rule governs the first run.

Before you push a change to how paths, links or processes are handled to a shared or release branch, when the change
adds or changes a test for a platform that the local build cannot run, run that test on that platform, such as on a
temporary branch when you are authorized to push one. Push the change to the shared or release branch only after that
run passes.
