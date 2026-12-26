# CI and Remote-Failure Debugging

## Design Goals

- Select the fastest available reproduction boundary that can distinguish a suspected failure of the project's build,
	tests or scripts on another machine, such as CI, a hosted workflow or a remote build or test host, without treating
	a locally different execution as evidence of the remote result.
- When a failure does not reproduce locally, its cause is found and each fix is tried in an interactive session on a
	runner of the same kind before any fix attempt is pushed, so that a hosted run confirms a fix that already passed
	there instead of testing a guess.
<!-- A release build stopped at its first failing module on Windows, so three fix pushes, each followed by a run on all
     five platforms, each showed only the next Windows failure while the other four platforms passed again. -->
- Before a fix is pushed, every check of the failed job has passed where the failure was reproduced, and the first run
	of those checks there does not stop at a failure, so that the confirming hosted run does not show a failure that an
	earlier failure hid.
<!-- A parent delegated each Windows-only CI failure's fix to a subagent that could not open a runner session, and
     pushed each returned fix, so four runs on all five platforms each tested one guess. -->
- The agent that owns a remote failure holds the runner session and sends a delegate the reproduction and its result,
	so that delegating a fix never replaces trying it where the failure occurs.
- A session or diagnostic run covers only the failing platforms and jobs and the jobs whose output they consume, and
	the complete required workflow runs once, after the fix passes, as the acceptance gate.
- A recommendation to change a CI job, gate or test configuration rests on what that configuration currently does, so
	that it does not repeat a setting that is already in place or contradict one that is.
- The failures of each run are read through one reusable triage script, so that each further run's failures cost a
	command and not another round of hand-made log searches.
- A repair of a failure lands where its observed cause is: an environment that does not meet the project's documented
	requirements is repaired in the environment, and code or a test that is wrong in a supported environment is repaired
	there, so that a change to the product or its tests does not hide a defect of the runner and a change to the runner
	does not hide a defect of the code.
- A change to the environment that every test shares is confirmed against the whole suite on each affected platform, so
	that a fix of one test does not break others.
- Preserve hosted acceptance evidence when the required platform, identity, artifact, or service boundary is unavailable
	locally or is part of the required outcome.

## Guidance

When fixing a failure of the project's build, tests or scripts on another machine, identify the failed step's executed
command, determining inputs, consumed artifact, harness configuration, and platform before choosing where to
investigate. Read the retained log, receipt, and artifacts first, and preserve them. When that log shows a download
from an upstream server that failed because the server could not be reached, lazy load `upstream-fallbacks.md` before
you choose a fix.

Before you recommend or make a change to a CI job, gate or test configuration, read what it currently does, such as its
retry, parallelism and timeout settings in the workflow and in the tool's configuration, and the log lines that show
them. Base the recommendation on that.

When you triage the failures of more than one run, write a script once that, given a run's identifier, lists each failed
job with its failures and their error or timeout messages. Keep it for the task and reuse it for every run instead of
searching logs by hand each time.

Reproduce the failure locally first. If a supported local invocation can exercise that same relevant boundary from
retained or reproducible inputs, run it locally before dispatching a replacement hosted run. Use its result to narrow
the cause and repair the responsible source; a passing local run does not establish that a hosted-only boundary passed.

If the local run does not reproduce the failure, or the local machine cannot run the failing platform, such as a
Windows-only failure on a Linux machine, find a runner of the same kind whose session can retain its workspace.
As soon as you see that the failure does not reproduce locally, and before you change code or configuration to guess at
its cause, dispatch a run or end your turn, lazy load `./remote-runner-session.md`. Arrange the session as it directs,
even when the command is unchanged. Connect before the failing step starts. Reproduce
the failure there, find its cause, and try each fix there before pushing it. Every push and hosted run costs minutes and API calls,
so use the confirming run for a fix that already passed in the session. Do not substitute a similar local command for
that session.
When you delegate the investigation or the fix, open the session yourself unless the delegate can open one, give the
delegate the failure as reproduced there, and try its fix in the session before you push it; a fix that a delegate
made without the session is a guess.

Wherever you reproduce the failure, run every check of the failed job on that platform, meaning the build, test and
other verification commands it runs and not only the one that failed, in a mode that continues after a failure, such as
a build tool's fail-at-end or keep-going option. A job that stops at its first failing module, test or step hides the
failures after it, so its log does not show that the rest pass. Fix every failure that run shows, narrowing the runs
that find a cause to that failure, and push only after all of the job's checks pass there: they are the boundary that
the confirming run tests on that platform. Where a check cannot continue after a failure, rerun it after each fix. Run
the session, and any diagnostic run, only for the failing platforms and jobs and the jobs whose output they consume.

Make the repair where the defect is, as your observation of the cause shows. When the failed step's output, or a run on
a runner of the same kind, shows that the environment which ran it does not meet what the project documents as
required, such as a runner image that lacks a required tool version, change that environment (the workflow, the runner
setup or the tool versions) and leave the product and its tests unchanged. When the observation shows that the code or
a test is wrong in an environment that the project supports, such as a test that passes only where the time zone is UTC
or the path separator is `/` although the project supports other time zones and platforms, change the code or the test
and leave the environment as it is.

A change to the environment every test shares, such as TEMP, HOME, PATH, the working drive or test parallelism, fixes or
breaks the whole suite, not only the failing test. Before making it, confirm its premise on each runner type it affects
rather than generalizing from one. Keep paths in the shape the tests already use: the same drive, and no new
separators, spaces or other special characters. Iterate with the failing tests plus a sample of the tests most exposed
to the change, such as those that create files, start processes or open sockets. Before relying on it, compare one
full-suite run on each affected platform with the baseline, using a test-only run from built artifacts or an already
scheduled full run.

When the failure depends on a hosted identity or permission, protected input, attestation, live service, or other
boundary that neither the local machine nor a session on a runner of the same kind exercises, identify the smallest
supported hosted check that can distinguish the remaining cause and run only that check.

When a job is killed abruptly, such as with exit status 137 or 143 or a lost runner, lazy load `runner-memory.md`
before you rerun it or lower its parallelism.

After every check of the failed job passes locally or in the session, push the fix and run the complete required
hosted workflow once, on every platform, whenever its CI-specific result remains an acceptance gate. If that run
fails, return to the session instead of pushing another guess. Record local reproduction, session work, and hosted
verification as separate evidence, each scoped to the boundary it actually exercised.

When debugging a GitHub Actions workflow, lazy load `ci-debugging/github-actions.md` before dispatching a diagnostic
run or changing its job selection.
