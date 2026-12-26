# Failure and Workaround Rule Routing

## Design Goals

- Route each decision about handling, analyzing, preventing, suppressing, or working around a failure or limitation to
	its focused rule before the reader acts on that failure, and tell a reader that does not load a rule what to do
	instead.

## Guidance

When adding, catching, translating, or reporting a failure, lazy load `../error-handling.md`.

When diagnosing the cause of a failure or unexpected result, choosing which cause to report, judging whether a
change fixed a failure, or proposing another change after a run that should have carried the change, lazy load
`../distinguishing-causes.md`.

Before classifying a failure or other behavior as an external or upstream defect, accepting it in a baseline, or
excluding it from a gate, when considering a workaround for an external defect, and when adopting an upstream fix for a
defect that a `WORKAROUND:` marker names, lazy load `../external-workarounds.md`.

When writing a local patch or workaround to another project's code, including an edit to a vendored copy that this
project keeps of a library, or updating a dependency or upstream base that such a patch targets, lazy load
`../external-workarounds.md`.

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

When a compiler, linter, or static-analysis check reports a warning or finding, lazy load `../diagnostic-suppression.md`
before choosing how to resolve it, including before searching the project for how it handled the same finding.

When finding why a program starts slowly, or why a startup cache, a profile or another file that only adds speed does
not work, lazy load `../speed-only-files.md`.

Before starting another run of an operation that failed and that is expensive to run in full, such as a hosted build,
a long local build, or a long probe, lazy load `../diagnostic-runs.md`.

When a run of changed code shows a failure, a timeout or an intermittent result, before you say or act on whether the
change caused it, and before you accept a failure as a baseline entry that lets a gate pass despite it, lazy load
`../run-comparisons/failure-baseline.md`.

When assessing an apparently absent condition, a helper's apparent limitation, or a proposed workaround, or when a
restriction, refusal or failed precondition stops an attempted path, lazy load `../limitations-and-workarounds.md`.

When executing a maintained instruction, prompt, skill, rule, or workflow exposes an incorrect or unavailable
dependency, when a validator, capture, review, or other workflow gate rejects generated output, or when a required
gate is skipped, substituted, or weakened, lazy load `../workflow-error-reporting.md` before handoff.

Before suppressing a diagnostic, or before disabling, excluding, or relaxing a check, lazy load
`../diagnostic-suppression.md`.
