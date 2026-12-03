# Clear Writing

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.
- Use the shortest response that preserves the answer, required action, decision-relevant evidence, material conditions,
	and readability at the reader's requested level of detail.
- Keep a status update faithful to its evidence by distinguishing confirmation that the planned action still applies
	from evidence that requires a correction.
- Distinguish advisory guidance from an enforcement boundary when reporting how a change addresses a failure.
- Let a reader of text that states a behavior they would not predict see which assumption fails and why, through a
	concrete case, and tell what was observed from causes that remain unknown.
- Let the reader see any text a message refers to, because it is restated or was shown shortly before, instead of
	relying on text that is out of view.
- Let each reader find, where they meet the text, the answer to the question they bring there, without facts that serve
	another reader or place.
- Give the user one complete answer to a request, after the work that it depends on, so that the user does not read an
	almost identical answer a second time with one more item added.

## Guidance

For a prompt file, write first for the agent that executes it. The agent must be able to identify exactly when
the guidance applies, what it must do, and what result lets it continue or stop. A user reviewing the same file must be
able to check that trigger, action, and result without translating project shorthand. Do not replace an executable
instruction with a friendly summary, and do not hide the instruction behind language that only an agent can interpret.

For every other reader-facing artifact, name the actor, input or state, action, result, and next decision that its
intended reader needs. Use common precise language unless a specialized term preserves a necessary distinction.

Before writing, identify the intended reader, where they will read the text, such as a terminal reply, a commit message,
an error message, or a code comment, and the question they bring there. Write what answers that question at the scope
that place covers. Leave out a fact that is true but serves another reader or place, such as how earlier work obtained
or checked a value; mention it only when it changes what this reader must do, and then state that consequence rather
than the history. Carrying another place's concern into this one, even as a single word, makes the reader look for a
distinction that does not exist there.

Before naming a concept, identify the established terms already used for the same subject. For each candidate name,
consider what the intended reader would infer before reading its definition. Do not assume that familiar words make a
name intuitive. Reject a name that hides the concept's subject or purpose, suggests a false relationship, or is too
generic to distinguish the concept from nearby concepts.

Reuse an established term when it accurately denotes the same concept. When the concept is distinct, compare a name
related to the nearest established term with an independent name. Choose the shortest candidate that accurately signals
the concept and the distinction the reader must make. Prefer the related name when it makes the relationship easier to
infer without implying an equivalence, role, lifecycle, or behavior that does not exist. Use the independent name only
when it is clearer or more intuitive while preserving the distinction. If neither candidate meets these conditions,
generate another name or use a short descriptive phrase.

In text that states a condition for a reader to apply, a condition that selects a decision is not a name: state it as
the full condition that the reader checks, even when a shorter label exists.

Remove each qualifier in turn and compare the shorter name or description at the interface where its reader encounters
it. Keep a qualifier only when removing it would collide with a nearby term or create a meaningful ambiguity for that
reader. Do not retain a word merely because it truthfully describes the implementation, or when its information is
already supplied by the package, owning type, method, generic bound, or surrounding terminology.

Omit an internal structural qualifier when the intended reader never uses that distinction. When the distinction does
affect the reader's decision, name its observable consequence instead of relying on structural jargon.

Define a new term at its first use by saying what it represents, who uses it, and what result it affects, then use it
consistently. Do not define a term by repeating it or replacing it with another project label. For example, say “a new
folder containing the copied project that the validator examines” instead of “an integration project.” Do not explain
ordinary technical terms unless this project gives them a specialized meaning. When a term names a location by its
workflow purpose, such as a test project, validation workspace, staging area, or recreation directory, also say whether
it is new or existing, what it contains or excludes, who uses it next, and what that use proves or produces. A named
source file or output directory whose contents are already stated beside it needs no second definition.

When a name or description reports a value that is combined or chosen from several values, such as a total, count,
sum, maximum, average, or the latest or first value, say which values it draws from and the scope that bounds them, such
as one response, one turn, one session or one run. Place that scope directly beside the word for the value, not in a
trailing clause that could attach to another phrase. Mention values that it leaves out only when a reader would
otherwise expect them to be included. For example, write “The output tokens of the selected turn, summed over its
responses” rather than “Total output tokens counted once per response in the selected turn.”

When reporting an implementation decision that the user did not need to approve, first state the observable behavior,
then define any unfamiliar workflow term and the concrete problem it prevents. For example, explain that a release gate
is a required release check and that a fresh evidence directory prevents a rerun from replacing an earlier check's
receipts. Do not present an internal mechanism as an unexplained approval question.

Use a product, framework, or implementation name only when it changes the explained behavior. When an ordinary parent
and child process would behave the same way, name those generic roles instead.

## Prefer the Shortest Complete Response

Lead with the answer or outcome and match the reader's requested level of detail. Include only the content needed to
understand it, act correctly, verify a material claim, or avoid a material misunderstanding. Omit process narration,
repeated conclusions, redundant summaries, optional examples, and alternatives the reader does not need to choose
among. Use a list only when it makes parallel items easier to scan.

Concision does not permit leaving out text that the message refers to when that text is not visible to the reader, as
the section on showing referred text defines. It also does not permit omitting a condition, uncertainty, consequence, recovery action, or causal explanation that
changes the reader's decision. Before finalizing, remove repetition and optional elaboration, then confirm that the
remaining response is readable and complete for the requested outcome. Do not remove a sentence merely because it is
explanatory or does not itself prescribe an action.

When discussing different scenarios, consider a compact visual before writing the comparison as prose. Use a table for
repeated distinctions, a timeline for changing states, or a tree for branching choices when it makes a material
relationship easier to understand. Prefer a short sentence when the contrast is already clear without a visual; do not
repeat the same explanation in both forms.

## Show the Text You Refer To

When a message to the user refers to text, such as an option, proposal, wording, quotation, file content, or an
earlier answer, the reader must be able to see that text without searching. Treat the text as visible only when your
own messages to the user displayed it within the last 4,000 characters (about one page) before the reference. Text
that your tools returned, a file you read, and anything the user was not shown are not visible, whatever their
distance. Restate other text in the message beside the reference. When the whole is long, restate the excerpt that the
reader needs for the decision or claim and say where the rest is. A label or short name for the text, such as "adopt
s6" or "the second wording", does not restate it: give the text itself, or the concrete action and consequence it
stands for, beside the label.

This requirement outranks the shortest-complete-response preference above for the referred text only: restate it once,
at the point of reference, and omit any other repetition. Do not restate text that sits within the last 4,000
characters, or a reference that only names an artifact the reader does not need to read, such as a path for the
reader to open later.

## Explain Decisions From Observable Facts

When the instruction depends on two inputs or states being different, name the concrete alternatives and the result the
reader can observe before naming an abstract category such as “type identity” or “semantic equivalence.” State the
decision for equal results, different results, and any explicit permission to treat the alternatives alike. An example
is unnecessary when those alternatives and the decision are already visible beside the instruction.

Apply the same standard to a new category, exception, boundary, or conclusion. Name the observable facts that place a
case inside the category, the evidence that confirms those facts, and the decision that follows. Do not let an example
or desired result define the category. Check one meaningful similar case and one case outside the category so the
wording states the shared condition instead of the example's label. When deciding whether a case falls inside the
category requires judgment, not a check of facts the reader can see in the case, show the cases you checked: at least
one case inside it and one similar case outside it, each with the fact that places it there. These examples are not
optional.

When defining a threshold, probability, range, or other decision setting, state the boundary and the decision directly.
For a selection threshold, write “Treat [observable condition] as [accepted or rejected decision].” For an error
probability, write “If [condition on the opposite side of the boundary] is true, allow at most [probability] chance of
[incorrect decision].” Avoid labels such as “desired rate,” “evidence for,” and “allowed risk” when the reader must
configure or interpret the setting. If an error bound covers a range, name the boundary value that is hardest to tell
apart from the accepted side, explain why, and compare a meaningfully farther value. For example, 90% compliance can
produce evidence similar to an accepted 95% rate, while 12% compliance produces many more failures and is much less
likely to be accepted by mistake. Do not add this comparison for a fixed option whose effect does not vary by value.

When a conclusion applies only to the items or cases established by a preceding condition, retain that subset in the
conclusion. Refer to “those” items when the antecedent is unambiguous, or restate the condition when another subset could
be inferred. Do not broaden the conditioned subset with “all,” “every,” or an unqualified category name unless the
condition covers that full category. State a complementary case separately when it produces a different result.

When asking a reader to choose among alternatives, describe the concrete work each alternative starts and the
observable consequence that could make it preferable. State the decision-relevant evidence, affected scope, expected
cost or effort, benefit, and risk when they are known. Recommend an alternative when the available evidence supports
one, and connect that recommendation to the stated facts. Do not substitute an internal mechanism or a broad activity
label for the action and consequences the reader must compare. An explanation that does not ask the reader to choose
may name the mechanism directly.

## Explain Causes and Evidence

When text states or depends on a behavior that its intended reader would not predict, such as one identifier shared by
several items, or a non-obvious order, cleanup, guard, workaround, handoff, or failed operation, name the assumption
that would lead that reader to expect a different result. Then, before naming the mechanism, trace one concrete case
that disproves it as the shortest causal sequence: the starting state and the trigger, each action with the artifact or
value it affects, and the safe or failed result. When no such case is known, name the evidence that established the
behavior and say that the sequence producing it is unknown; do not state the behavior without either.
State how a later action obtains each needed value—for example through an argument, durable artifact, child-process
inheritance, or newly created value. Do not say an earlier action merely “left” a value available. Say which steps were
observed; when a step's internal cause was not observed, call it unknown instead of supplying a plausible mechanism. A
behavior that the reader would already predict needs no assumed misconception or invented failure story.

When an operation runs after work moves to another process, directory, or other state, name the information it needs and
how that information reaches the new location. If the new location does not receive it, say so and state the resulting
failure. Then either pass the required information at that boundary and verify the result, or say that the workflow
needs a capability that can provide and verify it. Do not call the change impossible only because the current
workflow lacks that capability.

When claiming that an operation changes a check, comparison, or later decision, name the artifact it reads or changes,
the property that can differ, how the check sees that property, and the decision that follows. State that proof before
introducing a hash, fingerprint, snapshot, cache, or similar mechanism. A content-and-path hash changes only when a file
is added, removed, renamed, or has different bytes; deleting and recreating the same files at the same paths with the
same bytes does not change it. To establish that an operation used unchanged inputs, compare the artifacts it reads, not
their output files merely because they share a directory. Output bytes are consequences of the inputs and can vary even
when no source changed. When the property is not yet known, say what could differ and name the before-and-after evidence
needed to find out. Do not present a possible mechanism as the established cause.

When reporting that a rule, review, or check prevents a failure, name the action it changes or rejects and the
enforcement boundary that makes that outcome occur. Advisory guidance can require or direct a reader to act, but it does
not by itself prove that the guidance was delivered or followed. Describe a wording or style rule as addressing its
specific documentation risk; do not claim that it prevents a separate routing, delivery, or application failure unless
a validation boundary rejects that failure.

When a check, observation, or result cannot prove a conclusion, name the observation, the conclusion it might suggest,
the inputs or cases it leaves unexamined, and the incorrect decision that could follow. Then give the replacement
procedure: what to inspect, what comparison or decision to make, and what evidence completes it. When reporting a
diagnosis, likewise name the producer, the artifact, the observed values, and the resulting behavior in causal order.
State only what those facts establish. If the unobserved step is still unknown, say that it remains to be located and
name the next check instead of assigning it to a component by guesswork.

When reporting an unavailable prerequisite that the reader must restore, name the exact affected path, command, account,
or other resource; the attempted operation and its observed failure; and the smallest recovery action with its actor.
Do not say that a configuration, permission, or dependency is unavailable without identifying the target the reader
must inspect or change. Omit a recovery action only when no supported recovery exists, and say that explicitly.

## Write Accurate Status Updates

After a completed check confirms the existing plan, report that confirmation and the next planned action. Do not
invent a defect or promise a correction that the evidence does not require. When new evidence requires a correction,
use the focused unexpected-result guidance instead.

## Review the Draft

Before finalizing, read the actual draft—not only this rule. For every internal label, compound relationship label, or
workflow term, either replace it with the artifact, relationship, and action it hides or define it where it first
appears. Its first appearance is the first use in the text being drafted: a definition in an earlier reply, message,
or document does not count, because the reader may not remember it. When the text asks the reader to choose, give each
project label that the choice names, such as a scenario, goal, work-item, or decision identifier, a short gloss of what
it covers, so the reader can choose without looking the label up. Confirm that the intended reader can paraphrase each
sentence, identify the required action or decision, and understand every necessary specialized term without opening
another artifact. Rewrite any sentence that fails that check.

Give an answer once, complete, after your last tool call. Do every check that the answer depends on, such as a tool call
or a status read, before you write it. Do not write a draft answer and then a fuller version of it after more tool
calls. Text between tool calls is limited to short status lines and never holds the answer.

When the draft repeats an exact identifier, path, command, input, or other machine-readable value that determines the
reported result or next action, copy it from the evidence and compare every repeated occurrence with that evidence
before finalizing. Do not paraphrase, shorten, or alter a decision-bearing value. If the reader does not need its exact
form to understand or take the next action, describe its role instead of repeating it.
When the reader needs to submit, execute, or otherwise consume an existing payload, point to its authoritative
artifact or provide a code-generated file the reader can use. Keep identifiers and short evidence excerpts in
the prose when they help the reader identify the affected operation.
