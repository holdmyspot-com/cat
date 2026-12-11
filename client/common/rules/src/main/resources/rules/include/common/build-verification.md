# Build Verification

## Design Goals

- Ensure a claim that a project build passes is supported by the complete build scope rather than a faster diagnostic
	subset, with a clean full run of the revision being claimed.
- Let a reader of a build report see how long the build took and, for a long build, where the time went, from
	measurements of that build, together with the cache state that it started from, so that a step that did nothing
	but took time is found.
- Judge a test run by its test results and not by the job's status, so that a job that passes while tests fail is not
	recorded as a pass.

## Guidance

Before claiming that a project's build passes, identify its complete documented build command and run that command
without module, package, test, or other scope selectors unless the documented command itself requires them. A
selected-module build is diagnostic evidence only: it can localize a failure or validate a changed component, but cannot
establish that the whole build passes. Record diagnostic command scope separately and run the complete build before
passing the build gate. Run it from a clean start on the same revision being claimed; an incremental run is diagnostic
evidence only, even when it completes the entire workflow. A clean run must rebuild the workflow's outputs rather than
reuse outputs or cached build results from earlier attempts.

Report the duration of every build that you run, measured on that run, and never quote a duration from notes, an earlier
session or memory. Run a build that may take longer than 2 minutes with timestamped output. When it takes longer, also
report where the time went, by breaking the total down by module and by step from those timestamps.

When you report a build's duration, also state the cache state it started from (cold, a partial restore or an exact
hit) and how much it compiled, checked against the tool's own summary. Before calling a run fast or a cache change
proven, compare each step's duration with the work it had to do; a step with nothing to do that takes more than a few
seconds is a defect to find.

Judge a test run by its test results, not by the job's status: read each job's or shard's test summary and failing-test
list, because a passing job can hide failed tests, such as through a step allowed to fail, an ignored exit status or a
retry. When you record a pass, name the run and the test counts.
