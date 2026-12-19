# External Bug Workarounds

## Design Goals

- Use an external workaround only when authoritative evidence shows it is necessary, and keep it narrowly scoped,
	traceable, and removable when its upstream cause is fixed.
- A local patch or workaround to another project's code has a test that decides whether it is still needed, so that it
	is removed, together with the tests it added to that project's code, when that project's own fix makes it
	unnecessary, and does not conflict with that fix.
- A failure is called an upstream project's own, accepted in a baseline or excluded from a gate only when that project's
	CI shows the same failure unignored, so that a defect in the agent's own setup is not filed as someone else's.

## Guidance

Before classifying behavior as an upstream defect or proposing a workaround, compare it with any known-good
implementation available in this project. Compare the working and failing artifacts, configuration, inputs, and
observable lifecycle behavior. Attribute the failure externally only after that comparison rules out a relevant project
difference.

Use a workaround only when the upstream defect and its impact are known. Mark the smallest affected code region with
`WORKAROUND: <upstream issue URL>` and explain the temporary behavior when the code alone is not clear. Remove the
workaround when the upstream fix is adopted.

Give every local patch or workaround to another project's code a test that fails without it and passes with it.
Whenever you update to a new version of that project, run each such test with its patch left out; remove the patch when
that run passes, deciding from that run rather than from the changelog or the code. With the patch, remove every test
that it added to that project's code, because that project's change carries its own test. Keep a test of that behavior
only when it is in your project's own tests and checks a contract that your code relies on. Write the fix the way that
project would, at its cause and reusing its helpers and style, so that its own later fix replaces yours instead of
conflicting.

Before you classify a failure as an upstream project's own, accept it in a baseline, or exclude it from a gate, check how
that project's CI treats the test at the same commit or tag: whether it runs the test on that platform and whether the
test passed. When it does not run the test there, say so and report the failure as unverified upstream behavior. When
upstream released a commit whose CI appears to have failed the test, do not call the failure upstream's until you show
how its configuration ignored that failure, such as a job marked advisory or `continue-on-error`, a workflow that the
release does not depend on, a test filtered as flaky or manual, or a retry that passed, and cite the workflow file, line
and run. When the test passed in upstream's CI, treat the failure as a possible defect in your own setup: compare the
two workflows for runner type and size, disk and memory setup, build-tool flags, caches, parallelism, timeouts and
retries, test selection, environment variables, toolchain versions, and sandboxing or network access. Report the
difference that most likely causes the failure, with its evidence, and the smallest change that aligns your workflow
with upstream's. When upstream's history or logs are no longer available, say so instead of assuming that the test
passed or failed there.
