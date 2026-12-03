# Clear Writing: Naming

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.

## Guidance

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

Define a new term at its first use by saying what it represents, who uses it, and what result it affects, then use it
consistently. Do not define a term by repeating it or replacing it with another project label. For example, say “a new
folder containing the copied project that the validator examines” instead of “an integration project.” Do not explain
ordinary technical terms unless this project gives them a specialized meaning. When a term names a location by its
workflow purpose, such as a test project, validation workspace, staging area, or recreation directory, also say whether
it is new or existing, what it contains or excludes, who uses it next, and what that use proves or produces. A named
source file or output directory whose contents are already stated beside it needs no second definition.
