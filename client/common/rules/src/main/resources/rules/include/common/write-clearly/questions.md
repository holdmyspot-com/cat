# Clear Writing: Questions

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.
<!-- A reply headed a section "Why I'm asking now" and asked its question only in its last paragraph, so a reader who
     stopped at that section saw a heading that pointed to a question that was not there. -->
- Let a reader meet each question before any text that refers to it, so that a reader who stops early, or whose display
	cuts the end of the text, never sees a reference to a question that is not there.

## Guidance

When asking a reader to choose among alternatives, describe the concrete work each alternative starts and the observable
consequence that could make it preferable. State the decision-relevant evidence, affected scope, expected cost or
effort, benefit, and risk when they are known. Recommend an alternative when the available evidence supports one, and
connect that recommendation to the stated facts. Do not substitute an internal mechanism or a broad activity label for
the action and consequences the reader must compare. An explanation that does not ask the reader to choose may name the
mechanism directly.

Ask a question before any text that refers to it. Until the question appears, write no heading, label or sentence that
speaks of the question, of asking it or of the decision you are about to request, in any tense, such as "Why I'm asking
now", "Decision needed" or "the question below". When the question has a heading, name the decision in it, such as
"Install now or wait". Put the question first in its section, or after only the context that the reader needs in order
to answer, and give the reasons, alternatives and recommendation after it. A label at the start of the question's own
line, such as "Question:", is part of the question, and a question that the reader or an earlier message already asked
may be referred to.
