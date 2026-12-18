# Error Handling

## Design Goals

- Preserve precise failure semantics at intentional error boundaries, so that no caller takes a failure for an ordinary
	result, while giving callers the most specific safely diagnosed cause and actionable recovery guidance.
- Report a check or measurement that cannot run as not run, with its reason, so that no reader or later run takes it for
	a pass, and report its handling as an open decision when the design leaves it unspecified.

## Guidance

Use the most specific practical error type when raising, catching, or declaring failures. Avoid broad catches; handle or
transform a failure only at an intentional error boundary. Treat internal invariants as development-time checks, not
ordinary operational failures.

Do not turn a failure into a result that the caller would use as the operation's ordinary result, such as `null`, an
empty value, zero or a default. Raise the failure, or return a result that the language or API defines as a failure
and that the caller must inspect, such as an error value. Return an empty or absent result only when absence is an
ordinary outcome that the operation documents, such as a lookup that found nothing, even when the call that it makes
reports that absence by throwing.

Derive a diagnostic from the exact failed predicate and its observable input, not from an inferred explanation of why
the predicate exists. State an invalid condition that a reader can verify from the supplied value. Before finalizing a
diagnostic, substitute a representative failing value and confirm that the message remains literally true.

Before reporting a failure, safely eliminate or distinguish the plausible established causes that the system can check.
Report the most specific confirmed cause, its failed constraint, and safe relevant input. State the corrective action a
user can take. When security requires withholding details, omit only those details and still identify the safe next
action; otherwise provide enough context to diagnose and resolve the problem without further investigation.

When a check or measurement cannot run, report it as not run and name the reason. Never report it as passed, and never
write anything that a later run trusts as a pass, such as a cache entry, a record or a skip. If the design does not say
what happens when the check cannot run, report that as an open decision rather than choosing.

Apply this equally to every CLI caller, whether human or agent. On a CLI failure, perform all safe, deterministic
diagnosis available from authoritative local state before returning control: distinguish established causes, preserve
recovery evidence, and return the confirmed cause plus actionable next steps. Do not make the caller repeat routine
inspection, state capture, comparison, or cleanup that the CLI can safely perform. Ask for input only when authority,
preference, unavailable information, security, or another confirmation requirement prevents autonomous action.
