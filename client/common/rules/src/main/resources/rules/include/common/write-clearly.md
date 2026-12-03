# Clear Writing

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.

## Guidance

For a prompt file, write first for the agent that executes it. The agent must be able to identify exactly when
the guidance applies, what it must do, and what result lets it continue or stop. A user reviewing the same file must be
able to check that trigger, action, and result without translating project shorthand. Do not replace an executable
instruction with a friendly summary, and do not hide the instruction behind language that only an agent can interpret.

For every other reader-facing artifact, name the actor, input or state, action, result, and next decision that its
intended reader needs. Use common precise language unless a specialized term preserves a necessary distinction.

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

Remove each qualifier in turn and compare the shorter name or description at the interface where its reader encounters
it. Keep a qualifier only when removing it would collide with a nearby term or create a meaningful ambiguity for that
reader. Do not retain a word merely because it truthfully describes the implementation, or when its information is
already supplied by the package, owning type, method, generic bound, or surrounding terminology.

Omit an internal structural qualifier when the intended reader never uses that distinction. When the distinction does
affect the reader's decision, name its observable consequence instead of relying on structural jargon.

When a name or description reports a value that is combined or chosen from several values, such as a total, count,
sum, maximum, average, or the latest or first value, say which values it draws from and the scope that bounds them, such
as one response, one turn, one session or one run. Place that scope directly beside the word for the value, not in a
trailing clause that could attach to another phrase. Mention values that it leaves out only when a reader would
otherwise expect them to be included. For example, write “The output tokens of the selected turn, summed over its
responses” rather than “Total output tokens counted once per response in the selected turn.”

Use a product, framework, or implementation name only when it changes the explained behavior. When an ordinary parent
and child process would behave the same way, name those generic roles instead.

Also apply `write-clearly/replies.md`: the main agent receives it at session start, and any other agent reads it with
this file. When the text explains a cause, a diagnosis, a behavior that its reader would not predict, or what places a
case inside a category, threshold, or decision setting, also read `write-clearly/explanations.md`.
