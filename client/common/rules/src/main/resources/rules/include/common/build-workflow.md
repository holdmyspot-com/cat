# Build Workflow Development

## Design Goals

- Get fast feedback when introducing or repairing an expensive many-unit workflow by validating representative small
	scopes before progressively reaching the complete scope.
- Preserve valid successful-step outputs while repairing a build workflow until it passes end to end incrementally.
- Follow incremental success with verification of the same revision from a clean start before claiming the build passes.
- Let each run of a failing build show new information, by fixing every error that a run reports before the next run
	and by collecting missing diagnostics once instead of guessing.
- Keep the output of routine builds out of the agent's context, and get full output only for a diagnostic need that
	quiet output left unmet.
- Make a build scoped to part of a project use the current sources of what that part depends on, so that its result
	does not come from a stale installed copy.
- Fail a CI run in minutes on a defect that a cheap check catches, instead of after its expensive build steps.

## Guidance

When introducing or repairing an expensive build or workflow that processes many units and supports valid subsets,
begin with a small representative subset through the same production execution path, including its final assembly and
checks. Choose units the workflow actually supports, such as packages, datasets, or jobs; account for required
dependencies separately from the selected unit count. In the main progression, double the selected unit count after
each successful stage, capped at the full scope. Fix and retry a failing stage before increasing scope, reusing valid
earlier outputs. Select work that exercises relevant failure and lifecycle paths, rather than only the easiest units.
Add small targeted diagnostic stages when needed, including a deliberately short workload to reach terminal handling.
Do not invent a partition for an indivisible operation.

When creating, updating, or debugging a build script, pipeline, or multi-step build, identify the cause of a failed step
before changing the workflow or retrying it. Preserve outputs from successful steps while their determining inputs
remain valid after the fix. Apply the focused fix and resume incrementally from the failed step; if the fix invalidates
an earlier step's outputs, resume from that earliest affected step and rebuild its dependent outputs.

Order each CI job so that its cheap, independent checks, such as unit tests and script tests, run before its expensive
build steps, or in a fast job that the expensive jobs depend on, so a defect they catch fails the run in minutes.

When a build run fails with errors, read every error that its output reports and fix all of them before running the
build again; an error that only follows from an earlier one needs no fix of its own. A run after each single fix repeats
the whole build time and shows nothing new about the errors already listed.

When you build or test only some modules or packages of a project, include what they depend on in the scope, so that
those dependencies build from current sources and not from previously installed artifacts. For a Maven project, lazy
load `../java/maven.md` for how.

Run a routine build, test run, package or verification in the build tool's quiet mode, the setting that prints errors
and failures but not progress, such as a `-q` or `--quiet` flag. Use the tool's normal output in only three cases.
First, when quiet output ends without the information needed to choose the next action: rerun the same command once
with the tool's normal output to collect the missing diagnostics instead of guessing. Second, when the user asks for it. Third,
when a successful output that the task names is itself the required evidence; an exit status or an artifact is not such
evidence. Quiet mode changes only how much the build prints: it never permits skipping a module, a test, a linter or
another gate to reduce output. A tool that has no quiet mode runs with its normal output.

Record each diagnostic stage's actual scope and result; neither a subset pass nor a cached full pass replaces required
clean full acceptance. A small stage may prove workflow behavior without producing artifacts reusable under the full
run's configuration. Do not restart from a clean state on each attempt. First get the workflow to pass end to end
incrementally, reusing valid outputs. Then, before verifying that same revision from a clean start, lazy load
`build-verification.md`.
