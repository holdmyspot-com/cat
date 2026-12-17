# Prompt versus CLI

## Design Goals

- Give code the workflow operations it can perform reliably under an explicit contract.
- Use models for the parts of a workflow that need judgment or original content.
<!-- Checks that a tool refused only because its input expression did not accept a placeholder went to a model evaluator
     at 59 trials each, although a program could decide them once the tool accepted the placeholder. -->
- Decide each check by a program when a program can decide it, and extend the program when it cannot yet express the
	check, so that a model does not become the silent fallback for a check that code can decide.
<!-- A contract author wrote about 135 KB of trial activity in which about 8% of the bytes were fields that held one
     value in every record, because the code that reads the file required each of them. -->
- Leave out of the input or output of a model any value that is guaranteed to be fixed, and let the code that
	consumes the output supply the fixed value, so that a model does not spend time or tokens writing data whose value
	it cannot choose.

## Guidance

Before moving a decision between code and a model, lazy load `./agent-runtime-state.md`. Prefer code when it can
obtain the required inputs at the decision point and determine the result without model judgment.
Evaluate existing and proposed operations, including calculation, validation, formatting, and applying
explicit decision rules. Prefer an existing interface or a small deterministic implementation that satisfies the same
contract.

When one step combines mechanical work with judgment or original writing, have code prepare the inputs and handle the
mechanical work. Use the model for the part that requires judgment or authorship. For delivery to the next program or
model, follow `./agent-handoffs.md`.

Before you ask a model to write a structured output, or hand it a structured input, list the fields whose value is
fixed for every record, or fixed by another field. Leave them out of the format, and make the code that reads the
output supply the fixed value, instead of asking the model to write the value or to compress it. Establish that a
value is fixed from the data and from the code that reads it: a value that is usual but not constant stays in the
format, and so does a value that the reader cannot derive.

Before you give a check to a model evaluator, decide whether a program can decide it: look for a tool that decides it,
and when none does, for a tool that can be extended to express it. Use the tool that decides the check. When a tool
cannot express the check, say so, naming the check and what the tool lacks, and extend the tool; do not use a model for
that check without saying that the tool could not decide it. A model decides a check only when it needs judgment, such
as whether a text is clear or complete, or after you report that you cannot extend the tool and why. A check that a tool
refuses only because of how it is written, such as a placeholder in its input expression, is a gap in the tool, not a
check that needs judgment.
