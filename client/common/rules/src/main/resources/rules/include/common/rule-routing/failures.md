# Failure and Workaround Rule Routing

## Design Goals

- Route each decision about explaining, analyzing, preventing, repairing, retrying or working around a failure or
	limitation to its focused rule before the reader acts on that failure, and tell a reader that does not load a rule
	what to do instead.

## Guidance

### Cause

When a script or command of the project fails, or cannot run, because the CAT version folder that a path in it names is
gone, such as with `.../cat/1.0+b1a2b3c4d5e6/bin/wait-until: not found`, lazy load
`../cat-update/replaced-plugin-paths.md` before you change the script or search for that program.

When the user asks why something still fails, or why a fix, change or update did not work or had no effect, lazy load
`../distinguishing-causes.md` before you investigate or answer.

When diagnosing the cause of a failure or unexpected result, choosing which cause to report, judging whether a
change fixed a failure, or proposing another change after a run that should have carried the change, lazy load
`../distinguishing-causes.md`.

Before accepting a stated cause, lazy load `../check-assumptions.md`.

When a run of changed code shows a failure, a timeout or an intermittent result, before you say or act on whether the
change caused it, and before you accept a failure as a baseline entry that lets a gate pass despite it, lazy load
`../run-comparisons/failure-baseline.md`.

When finding why a program starts slowly, or why a startup cache, a profile or another file that only adds speed does
not work, lazy load `../speed-only-files.md`.

### Prevention and Retry

When the user reports that you or another agent ignored or misapplied a rule or instruction, or asks why that happened,
lazy load `../failure-prevention.md` before you explain it, read a record of it or propose a fix.

When analyzing a reported or newly observed unexpected failure, discovering that an earlier action violated the
user-authorized scope, diagnosing why an agent ignored or misapplied an instruction, or designing a prevention, and
before you choose, send or approve a retry, resume, continue, restart or rerun that a tool, campaign or workflow offers
after it reports a failure, or before you tell another agent to do so, lazy load `../failure-prevention.md`. Do not load
it for the choice of a retry when the task expects the failure, as a negative test does.

When the Failure Prevention analysis confirms a reproducible failure involving prompt, rule, or workflow guidance and
the affected guidance is user-owned, lazy load `../failure-regression-promotion.md` before resuming dependent work. The
first qualifying failure is the trigger. User-owned guidance is under the current project's `.cat/rules/` tree or the
current user's `${HOME}/.cat/rules/` tree, or is other guidance that a project rule declares user-owned. Do not load
this rule for installed/cache, third-party, or unknown-owner guidance. A subagent does not load this rule or edit that
guidance: it reports the confirmed failure, the affected guidance and the attribution evidence to the agent that
delegated its work, then continues only work that does not depend on the correction.

Before starting another run of an operation that failed and that is expensive to run in full, such as a hosted build,
a long local build, or a long probe, lazy load `../diagnostic-runs.md`.

When work that you or an agent you started ran is killed or fails for lack of memory, lazy load
`../memory-headroom/killed-work.md` before you retry it.

### External Defects and Limits

Before classifying a failure or other behavior as an external or upstream defect, accepting it in a baseline, or
excluding it from a gate, when considering a workaround for an external defect, and when adopting an upstream fix for a
defect that a `WORKAROUND:` marker names, lazy load `../external-workarounds.md`.

When assessing an apparently absent condition, a helper's apparent limitation, or a proposed workaround, or when a
restriction, refusal or failed precondition stops an attempted path, lazy load `../limitations-and-workarounds.md`.

When a safeguard stops an operation or the available turn record shows a non-retryable policy or invalid-request error,
lazy load `../terminal-turn-errors.md`.

### Findings and Rejected Output

When a compiler, linter, or static-analysis check reports a warning or finding, lazy load `../diagnostic-suppression.md`
before choosing how to resolve it, including before searching the project for how it handled the same finding.

When executing a maintained instruction, prompt, skill, rule, or workflow exposes an incorrect or unavailable
dependency, when a validator, capture, review, or other workflow gate rejects generated output, or when a required
gate is skipped, substituted, or weakened, lazy load `../workflow-error-reporting.md` before handoff.

### Protections

When a review, test, investigation or user finds a case that gets past a check that is meant to refuse, hide or restrict
something, or a brief or report hands you such a case, lazy load `../requirement-coverage.md` before you fix it or send
follow-up work for it.
