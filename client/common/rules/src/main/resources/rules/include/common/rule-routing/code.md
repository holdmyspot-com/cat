# Code Rule Routing

## Design Goals

- Route each decision made while writing, changing, designing or reviewing source code, a script, configuration, an
	interface or a value's representation to its focused rule before the reader makes it.
- Route a task that implements a standardized format or another externally defined capability to its reuse guidance, and
	an input-preservation decision to its rule, from the stated contract, before any project inspection.

## Guidance

Once you have seen the project's files, read every rule whose condition below holds before you edit a file or ask a
question instead of editing.

### Choosing the Approach

When a task requests parsing, serializing, validating, or otherwise implementing a named standardized format or another
externally defined capability, choose its complete initial route from the stated task contract before any project
inspection, candidate search, probe, or implementation: read `../prefer-reuse.md` and complete the route
that it gives for that contract. This trigger includes a standard-format parser or serializer, protocol handling,
cryptography, scheduling, and decimal arithmetic. When the trigger is false, this read does not apply.

Outside the externally defined-capability route above, before selecting or changing a component, API, storage mapping,
or configuration that transforms input, successfully read `../preserve-required-distinctions.md` when
the contract requires an operation to make different decisions for two representations that the transformation could
collapse. This includes treating an absent configuration field differently from an explicit value, preserving identifier
case, and distinguishing an omitted timestamp offset from an explicit one. Do not load this rule when the contract
expressly permits the forms to be treated alike.

Before changing testable production behavior, lazy load `../tdd.md`.

When selecting a Java platform or available project API, lazy load `../../java/standard-apis.md`.

When a change removes or replaces a use of a type, function, method, field or constant of the project, lazy load
`../unused-declarations.md`.

### Interfaces and Components

Before designing, changing, or reviewing a component, API, collaborator, integration boundary, construction path, or
test-support boundary, lazy load `../../class-design.md`.

Before designing or implementing a feature that promises a reliable, complete, automatic, general, or deterministic
result, a workflow that chooses, stops, or changes strategy based on a predicted cost, duration, probability,
benefit, or other future outcome, or a feature that relies on another program's or service's records, events or
receipts to prove a fact, lazy load `../design-feasibility.md`.

Before designing a check that is meant to refuse, hide or restrict something, lazy load `../requirement-coverage.md`.

When declaring a type, method, function, or constructor, creating a script, command, or configuration entry, or
changing the signature of one, lazy load `../../documentation/interface-contracts.md`.

When defining, changing or reviewing a type construction operation (including a constructor or factory) or a
caller-facing operation's parameter validation, or auditing explicit Java null checks, lazy load
`../parameter-validation.md`.

When defining a function, method, constructor, or command, or changing its parameters, while an overload or another
operation of the same API takes some of the same inputs, even in another type or representation, or while one of its
parameters describes another, such as its index, position, unit, or length, or it takes the bounds of more than one
range, lazy load `../consistent-parameters.md`.

When defining a function, method, constructor, or command whose parameters specify a range, such as a pair of indexes,
offsets, positions, or times, or changing such parameters, lazy load `../range-parameters.md`.

When defining or changing a method's parameters, adding a call that passes a method the same value as its other calls,
reviewing or auditing a class, or noticing that every call made on an instance passes a method parameter equal values,
lazy load `../../class-design/constructor-parameters.md`.

When declaring or changing a public type that reuses the behavior of a non-public type, what a public type extends or
implements, or the parameter, return, field, or thrown types of a public member, or reviewing the types that a public
API names, lazy load `../../class-design/public-api-types.md`.

When removing, replacing, renaming, or ending compatibility for a supported contract, lazy load
`../contract-retirement.md`.

When defining or changing the standard output, standard error, or exit status of a command, script, or hook whose
output another program consumes, lazy load `../cli-output.md`.

When defining or changing an externally visible operation that declares idempotency or can create an externally durable
effect before a caller can observe its result, or writing or changing code that sends or retries such an operation, lazy
load `../idempotency.md`.

### Names, Layout and Expressions

When defining, changing, reviewing, or auditing type, function, or method names, or the names of variables declared
outside a function body, or changing a type's responsibility without renaming it, lazy load `../identifier-naming.md`.

When creating, moving, or renaming a top-level implementation or test type, lazy load `../type-organization.md`.

When editing source code or configuration, lazy load `../semantic-blank-lines.md`.

When writing or editing a method chain or its layout, lazy load `../method-chain-layout.md`.

When writing or changing a boolean expression that contains a negation, or that compares a boolean test with a boolean
literal such as `true` or `false`, lazy load `../boolean-negation.md`.

When writing or changing an expression that combines two different binary or ternary operators without parentheses
between them, lazy load `../operator-precedence.md`.

When writing or changing a condition that combines two or more tests, or that tests a value whose meaning the expression
does not state, such as a date offset, a threshold, or a business rule, or writing or changing a log, exception, or
user-facing error message that a branch emits about its condition, lazy load `../named-conditions.md`.

### Values

Before defining, changing, reviewing, or auditing a method, field, variable, or other code that represents, accepts,
returns, validates, converts, or calculates money—including a price, charge, balance, fee, payment, tax, or
discount—first lazy load `../money.md`.

Before choosing the numeric representation of a calculation, or of a numeric parameter or result, that is not money,
lazy load `../numeric-precision.md`.

When declaring or changing the type of a field, parameter, return value, variable or collection element that holds a
date, time, instant or duration, lazy load `../time-values.md`.

When declaring a variable outside a function body, such as a field, constant, or module-level variable, or changing the
value or contents of an existing one, lazy load `../../documentation/declared-values.md`.

When declaring an object's field, or writing or editing a constructor that assigns one, lazy load
`../field-initialization.md`.

When writing or editing the declaration of a local variable in Java, C#, C++ or another language where the author writes
either its type or an inference keyword such as `var` or `auto`, lazy load `../local-variable-types.md`.

When a repeated value represents one shared concept, or when writing a literal that is a directory segment, persisted
filename prefix, configuration key, or generated artifact name, lazy load `../constants.md`.

When writing or changing code that stores a file path in a file, database, or other durable record, lazy load
`../persisted-paths.md`.

### Failures, Resources and Output

When adding, catching, translating, or reporting a failure, lazy load `../error-handling.md`.

When writing or changing code that logs or prints a diagnostic, lazy load `../log-content.md`. This includes routine
event logs even when no error occurred.

When writing or changing code that passes a resource it created to a constructor, or a constructor that receives or
creates a resource that must be released, lazy load `../construction-failure-cleanup.md`.

When writing or changing a script, build step, or workflow definition that needs scratch space, staged files, or a
backup, lazy load `../temporary-resources.md`.

When writing or changing code that reads, copies, parses, or transforms a file, stream, or process output whose size the
operation does not bound, such as a log, export, journal, or user-supplied data, lazy load
`../bounded-input-memory.md`.

When writing or changing a script or code that runs several processes at once that together can use a large share of the
machine's memory, such as browsers, encoders or workers that each load large data, including to make work on many files
or items faster, lazy load `../memory-headroom/process-count.md`, whichever machine will run it.

### Access, Environment and Other Programs

When accessing environment-dependent state, or writing an absolute path inside a user's home directory into code,
configuration, or tests, lazy load `../environment.md`.

When adding or widening a command-line option, launch, build, container or sandbox setting, manifest entry, or module
declaration that grants code a permission or access, or that adds modules to a runtime or image, lazy load
`../minimal-grants.md`.

When writing or changing code, including a test, that has to use a member hidden from it, such as a private method under
test or one that another package or module of the same project needs, even by widening it or adding a member for that
caller, or that looks up or invokes a type, function, method, field, or module by a name at runtime or overrides access
control to reach a non-public member, lazy load `../reflection.md`, and for Java code then `../../java/reflection.md`,
before you choose how to reach the member.

When writing a local patch or workaround to another project's code, including an edit to a vendored copy that this
project keeps of a library, or updating a dependency or upstream base that such a patch targets, lazy load
`../external-workarounds.md`.

When writing or changing a shell, batch or PowerShell script that starts another program for its caller, such as a
launcher, a wrapper, a shim or a hook script, lazy load `../launcher-environment.md`.

When writing or changing code, a script or configuration that passes an argument to a Windows batch file (`.cmd` or
`.bat`), including a tool's launcher or shim such as `npm.cmd`, lazy load `../batch-file-arguments.md`.

When writing or changing code that chooses between behaviours from a probe command's result, lazy load
`../distinguishing-causes.md`.

When writing or changing a step that builds a file only to make a program faster, such as a startup cache or a
profile, lazy load `../speed-only-files.md`.
