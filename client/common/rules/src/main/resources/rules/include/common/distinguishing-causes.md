# Distinguishing Causes

## Design Goals

- Reach each verdict of a test, a check, or a cause analysis only on evidence that rules out the other causes of the
	same observation, so that a broken setup or a wrong diagnosis is not reported as an expected outcome.
- A script that chooses between behaviours from a probe command decides from what the probe reports, so that an exit
	status that means something else does not pick the branch.
- Reach no verdict that a change did or did not fix a failure from a run whose process is not shown to have run the
	build that holds the change, so that a run of an earlier build is not read as the change failing and no further
	build is requested for a change that never ran.
- Repair a test or other check that gives a wrong verdict so that its verdict depends on the behavior it is meant to
	prove, shown by the repaired check passing with the input that misled it and failing when that behavior is broken, not
	by keeping that input away from the check.

## Guidance

When designing a test, a check, or a cause analysis, list every result its observation could have and every cause that
could produce each result. Make the test or the diagnosis tell those causes apart: reach each verdict, whether pass,
fail, skip, or a named cause, only on evidence that rules out the others. Report a cause that cannot be told apart from
another as unknown, with what would separate them, not as the likeliest one.

Two consequences follow. Code or a test that chooses a branch, outcome, or report by naming a cause, such as a skip,
fallback, retry, "unsupported" path, degraded mode, or error message that states a reason, confirms the specific cause
it names, not a symptom that other causes share. A step that the choice depends on and that did not take effect is a
failure, not the named case.

For example, a test makes a file unreadable and skips when it can still read the file, because the process runs with
elevated privileges. The read can also succeed because the permission change did nothing, or because the file system
ignores permissions. The test reads the file's permissions back: when they still grant read access, its setup failed
and it fails; it skips only when they grant none, and then names the privilege as the cause. In a diagnosis, a request
that failed can reflect a bad credential, a DNS error, or an outage. Saying that the server is down needs evidence that
excludes the others, such as the name resolving and the connection being refused or timing out while other hosts
respond; when none separates these causes, report the cause as unknown.

Before judging whether a change fixed a failure, and before proposing a further change after a run that should have
carried the change, read the version that the process which produced the result recorded: a version file in the copy
that the process ran from, a build identifier in the run's own record, or the process's own report of its version.
Compare it with the version that holds the change. An update installs a new version but does not replace a copy that a
running process or an isolated environment already holds, so the installed version does not show what ran. When the
recorded version differs from the version that holds the change, the result says nothing about the change: report that
the change did not run, correct what ran, and run again before you call the change ineffective or ask for another
build. When no recorded version is available, report the cause as unknown and name what would show it. Skip this check
when the run read the changed files directly, with no installed, deployed, cached or built copy between the change and
the run.

For example, a service is redeployed with a fix and still fails the same way. The deployed file holds the fix, but the
process started before the deployment, and its own version report names the earlier version, so the failure says
nothing about the fix until the process restarts.

When a script chooses between behaviours from a probe command, decide from what the probe reports, not from its exit
status, unless the probe's documentation defines that status for this question. Check both outcomes on the real target
before relying on the script.

When a test or other check that you can change gives a wrong verdict on every run with some input, failing although the
behavior it is meant to prove is correct or passing although that behavior is broken, repair the check. First state
what it is meant to prove and the evidence that shows that behavior, such as the record, message or state that the
behavior produces in the form its code writes it; then find what the verdict depended on instead. A change that only
keeps the misleading input away from the check, such as filtering it out of the observed output, renaming a fixture or
special-casing one value, is not a repair while the verdict still depends on that other property, however small the
change is. Among the changes that make the verdict depend on the evidence of the behavior, choose the smallest. Before
accepting it, show that the repaired check passes with the input that misled it and fails when the behavior it proves
is broken, for example under a temporary defect in the code it checks. When no change you can make lets the check
observe that evidence, make the narrower change and report it as a limitation, naming the inputs that can still give a
wrong verdict.

For example, a test meant to prove that a message carries no warning about a folder checked that the message lacked the
word "sandbox", and failed when another notice in the message quoted a path inside a temporary folder whose name
contained that word. Removing the temporary folder's path from the message before the search made it pass, but a
project path containing the word would fail it again, and a reworded warning would pass it. The repair checks for a
sentence that the code writing the warning puts in every such warning, taken from that code, and fails when that code
adds the warning to the message.
