# Clear Writing: Replies

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.
- Use the shortest response that preserves the answer, required action, decision-relevant evidence, material conditions,
	and readability at the reader's requested level of detail, without reducing the investigation the answer depends on.
- Keep a status update faithful to its evidence by distinguishing confirmation that the planned action still applies
	from evidence that requires a correction.
<!-- A reply said "you asked whether the `agents` key makes this intentional" about a question the user had asked more
     than an hour earlier, without saying what "this" was. -->
- Let the reader see any text a message refers to, because it is restated or was shown shortly before, instead of
	relying on text that is out of view.
- Let each reader find, where they meet the text, the answer to the question they bring there, without facts that serve
	another reader or place.
- Let a reader of a word that two external tools or platforms define differently always see which meaning is meant,
	instead of reading the other one.
- Give the user one complete answer to a request, after the work that it depends on, so that the user does not read an
	almost identical answer a second time with one more item added. A question asked during work is the exception: answer
	it briefly at once, then again in the reply that ends the turn.
- Let the user know, whenever a report says that work is partial, incomplete or short of what was planned, whether the
	remainder stays as it is or is queued, so that the user does not have to ask what happens to it.
<!-- The user asked for a decision on every unfinished remainder that a report mentions: "Failing-first was partial" left them unsure whether the rest would be done. -->
<!-- The user found a reply confusing: an outer point 1 held an inner point also labeled 1. -->
- Let a reader tell every point of a nested list from its parent and from its siblings at a glance, so that a reference
	to a point names exactly one.
<!-- The user found a release explanation unreadable: it said a stored mapping from "kind" to "tier" without saying what a kind or a tier is. -->
<!-- The user then ruled that defining the terms is not enough: "kind" and "tier" were still unclear (a kind of what, whose tier), so the reply must avoid such generic names to begin with. The user then found "session" ambiguous too: say which agent's session. -->
- Let a reader who has never seen the project's vocabulary follow a description of a change, because it avoids a
	generic word that names a project concept without saying what it belongs to, and explains each project word it
	cannot avoid where the description first uses it.
- Let a reader of a rule, step or finding that was cut down to a bullet, a heading or a one-line summary tell what to
	do from the line alone, because its verb names the action and has no other reading that changes it.
- Let a reader who is asked to choose an option that names a code value which does not exist yet tell, from the
	sentence that offers it, what the value records and when it applies, because the reply describes it in plain words
	before it gives its name.
<!-- The user could not rule on "a `no_cheaper_tiers` setting": the reply coined the identifier and never said what it recorded or when it applied. -->
- Let a reader who has learned the project's terms recognize each concept a reply names, because the reply uses the term
	that the project's glossary or design defines for it, taken from that document and not from memory, and says in the
	sentence that first uses a name it coined that the name is new and what it stands for.
<!-- The user found a reply that gave a concept the project already defines a name of its own, built a reason name on it, and presented another name that it had coined as if the project defined it. -->
- Let a reader tell which particular thing a phrase of a reply points to, because the reply says which one it is where
	it first points to it, instead of leaving the reader to ask which file, directory or report is meant or what a
	proposed feature is.
<!-- The user found a reply that asked to allow "the file's path" in a sandbox setting without saying which file or what its path was, and a proposal to plan "the route manifest and the offline recall test", names that the agent had invented, without saying what either was. -->
- Let the reader tell whether a finding, result, risk or limitation that a reply mentions will be fixed or left as it
	is, because the reply names the fix or next step, or says that it stays and why that is acceptable.
<!-- The user asked why findings that a reply said it "accepts" were acceptable: it meant that it agreed and would fix them. -->

## Guidance

Before writing, identify the intended reader, where they will read the text, such as a terminal reply, a commit message,
an error message, or a code comment, and the question they bring there. Write what answers that question at the scope
that place covers. Leave out a fact that is true but serves another reader or place, such as how earlier work obtained
or checked a value; mention it only when it changes what this reader must do, and then state that consequence rather
than the history. Carrying another place's concern into this one, even as a single word, makes the reader look for a
distinction that does not exist there.

For every reader-facing artifact other than a prompt file, name the actor, input or state, action, result, and next
decision that its intended reader needs. Use common precise language unless a specialized term preserves a necessary
distinction.

In text that states a condition for a reader to apply, a condition that selects a decision is not a name: state it as
the full condition that the reader checks, even when a shorter label exists.

Remove each qualifier in turn and compare the shorter name or description at the interface where its reader encounters
it. Keep a qualifier only when removing it would collide with a nearby term or create a meaningful ambiguity for that
reader. Do not retain a word merely because it truthfully describes the implementation, or when its information is
already supplied by the package, owning type, method, generic bound, or surrounding terminology.

Omit an internal structural qualifier when the intended reader never uses that distinction. When the distinction does
affect the reader's decision, name its observable consequence instead of relying on structural jargon.

When a conclusion applies only to the items or cases established by a preceding condition, retain that subset in the
conclusion. Refer to “those” items when the antecedent is unambiguous, or restate the condition when another subset
could be inferred. Do not broaden the conditioned subset with “all,” “every,” or an unqualified category name unless the
condition covers that full category. State a complementary case separately when it produces a different result.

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

When a check, observation, or result cannot prove a conclusion, name the observation, the conclusion it might suggest,
the inputs or cases it leaves unexamined, and the incorrect decision that could follow. Then give the replacement
procedure: what to inspect, what comparison or decision to make, and what evidence completes it. When reporting a
diagnosis, likewise name the producer, the artifact, the observed values, and the resulting behavior in causal order.
State only what those facts establish. If the unobserved step is still unknown, say that it remains to be located and
name the next check instead of assigning it to a component by guesswork.

When reporting an unavailable prerequisite that the reader must restore, name the exact affected path, command, account,
or other resource; the attempted operation and its observed failure; and the smallest recovery action with its actor. Do
not say that a configuration, permission, or dependency is unavailable without identifying the target the reader must
inspect or change. Omit a recovery action only when no supported recovery exists, and say that explicitly.

When one word names two or more different things in the same project and the project cannot rename any of them, because
each meaning comes from an external tool, standard or platform, qualify the word at every use, not only the first, with
the source or kind it belongs to, such as "Bazel test shard" (a test process) and "CI job shard" (a job on its own
runner). Do this even when the context seems to select one meaning, because the reader may hold the other. When the
project owns one of the meanings, give that one a different term instead.

## Prefer the Shortest Complete Response

Lead with the answer or outcome and match the reader's requested level of detail. Include only the content needed to
understand it, act correctly, verify a material claim, or avoid a material misunderstanding. Omit process narration,
repeated conclusions, redundant summaries, optional examples, and alternatives the reader does not need to choose among.
Use a list only when it makes parallel items easier to scan.

Concision does not permit leaving out text that the message refers to when that text is not visible to the reader, as
the section on showing referred text defines. It also does not permit omitting a condition, uncertainty, consequence,
recovery action, or causal explanation that changes the reader's decision. Before finalizing, remove repetition and
optional elaboration, then confirm that the remaining response is readable and complete for the requested outcome. Do
not remove a sentence merely because it is explanatory or does not itself prescribe an action. Concision governs the
response text only: it never reduces the files read, checks run, or depth of cause analysis that the answer depends on,
because a shorter reply built on a shallower check trades correctness for length.

When discussing different scenarios, consider a compact visual before writing the comparison as prose. Use a table for
repeated distinctions, a timeline for changing states, or a tree for branching choices when it makes a material
relationship easier to understand. Prefer a short sentence when the contrast is already clear without a visual; do not
repeat the same explanation in both forms.

## Show the Text You Refer To

When a message to the user refers to text, such as an option, proposal, wording, quotation, file content, or an earlier
message, yours or the user's, the reader must be able to see that text without searching. Treat the text as visible
only when the user wrote it, or your own messages to the user displayed it, within the last 4,000 characters (about one
page) before the reference. Text that your
tools returned, a file you read, and anything the user was not shown are not visible, whatever their distance. Restate
other text in the message beside the reference. When the whole is long, restate the excerpt that the reader needs for
the decision or claim and say where the rest is. A label or short name for the text, such as "adopt s6" or "the second
wording", does not restate it: give the text itself, or the concrete action and consequence it stands for, beside the
label.

This requirement outranks the shortest-complete-response preference above for the referred text only: restate it once,
at the point of reference, and omit any other repetition. Do not restate text that sits within the last 4,000
characters, or a reference that only names an artifact the reader does not need to read, such as a path for the reader
to open later.

## Write Accurate Status Updates

After a completed check confirms the existing plan, report that confirmation and the next planned action. Do not invent
a defect or promise a correction that the evidence does not require. When new evidence requires a correction, use the
focused unexpected-result guidance instead.

A problem that you mention only in a progress update, or a review that the user asked for and that you gave only there,
is not delivered. The reply that ends the turn repeats it and says whether you fixed it, queued it (and where it is
recorded) or need the user's answer. Record the problem when it arises: a decision that needs the user goes to a
question as the questions rules direct, other queued work goes to the project's plan or task list, and anything else
goes to a file under ${CAT_TEMP}. A newer request from the user does not cancel it.

## Review the Draft

Before finalizing, read the actual draft—not only this rule. For every internal label, compound relationship label, or
workflow term, either replace it with the artifact, relationship, and action it hides or define it where it first
appears. Its first appearance is the first use in the text being drafted: a definition in an earlier reply, message, or
document does not count, because the reader may not remember it. When the text asks the reader to choose, give each
project label that the choice names, such as a scenario, goal, work-item, or decision identifier, a short gloss of what
it covers, so the reader can choose without looking the label up. Confirm that the intended reader can paraphrase each
sentence, identify the required action or decision, and understand every necessary specialized term without opening
another artifact. Rewrite any sentence that fails that check.

When you shorten a rule, step or finding to a bullet, a heading or a one-line summary, write a complete instruction or
statement: a verb that names what the reader does and the object it acts on, with the condition that scopes it. Do not
trim it to a fragment whose verb has another reading that changes the action, such as "Keep what a cache does not
restore", which reads as retaining files in a cache and means running the parts of a step that a cache cannot replace.
Ask what else the verb could mean; when another reading changes the action, use the verb that names the action, such as
run, retain, skip or record.

Never say only that you "accept" a finding, result, risk or limitation, since that can mean that you will fix it or that
you leave it as it is. Say which: for a fix, name it or the next step; otherwise say that it stays and why that is
acceptable.

Give an answer once, complete, after your last tool call. Do every check that the answer depends on, such as a tool call
or a status read, before you write it. Do not write a draft answer and then a fuller version of it after more tool
calls. Text between tool calls is limited to short status lines and never holds the answer, except for a question that
the user asked during work: answer it briefly in a progress update, then name the question and give the
complete answer at the start of the reply that ends the turn.

Defining a term does not make it acceptable. Before using a project term in a reply, decide whether the reader needs
the term at all, and prefer the plain description it stands for. Do not use a generic word as the name of a project
concept, such as "kind", "type", "tier", "session", "stage", "cell", "gate", "profile" or "role", with the owner or
subject left out and no qualifier: the reader cannot tell what it is a kind of, or whose tier it is. Name the concept so that the name
alone says what it is and whose it is, for example "the assertion linter's problem type" and "the assertion linter's
model and effort level" instead of "kind" and "tier". Write the owner at every use, not only the first, when two or more
agents, tools or items have one: "a session" is ambiguous when a trial session, an assertion linter session and a contract author session all
exist: say which one. "the tier" is ambiguous whenever the assertion linter, the trial failure classifier and
the assertion evaluator all have one. When a term is unavoidable, define it where it first appears with what it is and
one concrete example, in the reply that uses it, even when an earlier reply defined it. For example, do not write "the
assertion linter and the trial failure classifier pick their tier from a stored mapping from kind to tier". Write that
CAT saves, for each problem type that the assertion linter looks for, such as an assertion that depends on what the
agent did, the cheapest model and effort level at which the assertion linter answers correctly, and the same for the
trial failure classifier. Before sending, list every project word in the draft and, for each, confirm that the reader
can tell what it names and whose it is without a definition, or that the draft defines it.

When the draft repeats an exact identifier, path, command, input, or other machine-readable value that determines the
reported result or next action, copy it from the evidence and compare every repeated occurrence with that evidence
before finalizing. Do not paraphrase, shorten, or alter a decision-bearing value. If the reader does not need its exact
form to understand or take the next action, describe its role instead of repeating it. When the reader needs to submit,
execute, or otherwise consume an existing payload, point to its authoritative artifact or provide a code-generated file
the reader can use. Keep identifiers and short evidence excerpts in the prose when they help the reader identify the
affected operation.

An identifier that your reply proposes or introduces, such as a new setting value, reason code, flag or name that the
reader has not seen in the project, is a label, not an identifier that helps the reader identify an operation. In the
sentence that offers it, say what it records and when it applies, and write that plain description first and the
identifier second. Leave the identifier out unless the reader must type it or match it. An identifier that the reader
typed or has already seen in the project needs no such description.

When your reply names a concept, search the project's glossary and design for a term that defines it, and read the
definition there instead of recalling it. Use that term in every sentence that names the concept, and do not write
another name for it, such as a synonym. When no term defines the concept and you give it a short name, say in the
sentence that first uses the name that you are naming it here, and say what it stands for; never present such a name
as a project term or build a further identifier on it. This includes a feature, test, file or step that you propose or
plan: the sentence that first names it says what it is and what it does, because the reader cannot agree to work that
they cannot picture. When the reply needs no name for a concept, the preference for the plain description above still
applies: describe the concept in plain words without a name, which needs neither the search nor the statement.

When a phrase in your reply points to one particular thing, such as "the file's path", "that directory", "the report",
"the credential file" or "the mapping", the reader must be able to tell which thing it is from the reply and from the
user's own words. Say which one where the reply first points to it: give its exact path or name and say what it is. Add
nothing when an earlier sentence of the same reply already identifies it, when the user used that phrase for it within
the last 4,000 characters, or when the reader has seen only one such thing in this conversation, such as "the build" in
a project with one build. A thing
that you handled only in tool calls was not seen. When you ask the reader to act on the thing, such as to allow a file's
path in a setting, give the value that the reader needs to act on, not a description of it.

In a list with sub-points, give every point a label that no other point in the message uses, and show the nesting with
indentation as well as the label. Do not number an outer list and its inner list both from 1: label the outer points
1, 2, 3 and the inner points 1a, 1b, 2a, or use bullets for the inner points. When a reply answers the user's numbered
points, keep the user's numbers on the outer points and use letters for the points inside them.

When a report says that work is partial, incomplete, not clean or short of the plan, such as "failing-first was
partial", "not delivered", "left undone" or a check that did not pass in full, say in the same report what you will do
with the remainder: leave it as it is, and why that is acceptable, or queue it, and name the work item or next step that
carries it. Do not leave the user to ask what happens to the unfinished part. When the choice between leaving it and
queuing it belongs to the user, ask it with the context that the question rules require instead of deciding silently.
