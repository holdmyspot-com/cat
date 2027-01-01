# Change Rule Routing

## Design Goals

- Route each design, implementation, review or adoption decision to the design rules before the reader makes it, and
	the adoption of rules before a candidate is opened.
- Hold the routes that apply to a change of any artifact, so that each is written once.
- Route prompt reviews and changes to the checks for goals, guidance, triggers and coverage. Exempt a path-only
	move or rename that preserves delivery and updates every reference.

## Guidance

### Every Change

Before recommending, designing, implementing, or reviewing a change to code, configuration, a prompt, a workflow, or a
plan, including recommending or adopting a rule, guideline, or prompt text taken from an external source, even when the
user only asks whether to adopt it, lazy load `../backward-design.md`, then `../design-quality.md`, then
`../write-clearly/change-claims.md`. A local rename, formatting edit, or other mechanical change that preserves the
existing design does not need them.

When a recommendation, procedure, or workflow relies on an input, authority, handoff, or deferred action, lazy load
`../check-assumptions.md`.

When asked to apply a convention, policy, standard, migration, or systematic correction across existing artifacts, or
when the user reports a recurring or representative violation of an established requirement, lazy load
`../requirement-coverage.md`.

When writing or changing code, comments, tests, commit messages or shipped text while a planning document that the
project does not ship describes the work, lazy load `../planning-references.md`.

Before an agent records or acts on a plan or design that it wrote itself for agents to execute, or that decides what
something does, lazy load `../implementation-planning.md`.

### Adopting From Elsewhere

When a request asks you to adopt, copy, port, or bring over rules, guidelines, or prompt text from another project or an
external source, lazy load `../backward-design.md`, then `../design-quality.md`, then
`../write-clearly/change-claims.md` before you open a candidate or brief an agent to evaluate one.

Before recommending that a rule, guideline, or prompt text be adopted, added, or created, or reporting one as not
covered, lazy load `../check-assumptions.md`.

### Prompts, Rules and Declared Contracts

When a request asks you to write, rewrite, change, review or audit the text of a prompt file or of a part of one, such
as a routing entry or a rule, and asks for more than a rename or move that the next paragraph exempts, lazy load
`../rule-organization.md` before you open a file that the request names or draft new text. Also lazy load it before you
review or audit a prompt's guidance or delivery, and before you add, update, move, split, merge, rename, remove or
regenerate a prompt file in a way that changes what any agent receives or when it receives it.
A review can be read-only.

A prompt file is a rule, route index, skill, agent definition, command, workflow definition, or other prompt text that
an agent receives, whether CAT, another plugin or a project ships it. The change qualifies when it alters a file's
content beyond updating references to a new path, alters which files load, or alters the condition under which one
loads, for example a rename or move that resolves or breaks a reference, or places a file in or out of an always-loaded
or path-scoped location. A rename or move whose only effect is the new path, with every reference updated so that the
same text loads under the same conditions, does not qualify; verify only that no reference names the old path.

When creating, regenerating, materially revising, reviewing, or auditing an artifact with declared goals or contracts
that is not a prompt file, lazy load `../contract-design.md`.

When writing, changing or reviewing a prompt instruction that requires an outcome or behavior, or removing or
narrowing a mechanism that such an instruction relies on, lazy load `../prompt-prerequisites.md`.

When a project-owned CLI, API, validator, generator, or other callable tool must enforce a workflow requirement, lazy
load `../rules-own-tool-requirements.md`.

Before designing, implementing, reviewing, or auditing a workflow that assigns operations to a model, lazy load
`../prompt-vs-cli.md`.

### Checks and Performance

Before suppressing a diagnostic, or before disabling, excluding, or relaxing a check, lazy load
`../diagnostic-suppression.md`.

Before choosing or applying a change, or adding functionality, that is meant to improve the performance of a program or
build, including a slow build, workflow, or test, lazy load `../performance-changes.md`.

### Lasting Guidance

Before saving a memory, or when a user's ruling, correction, preference, convention or a lesson would change how agents
work from now on, lazy load `../persistent-guidance-placement.md`.
