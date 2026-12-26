# Code Writing Rule Routing

## Design Goals

- Route each decision made while writing or changing source code or configuration, such as an expression, a name, a
	layout, a declared type, a failure, a resource, an environment access, or a grant, to its focused rule before the
	reader makes it.

## Guidance

When adding, catching, translating, or reporting a failure, lazy load `../error-handling.md`.

When declaring a type, method, function, or constructor, creating a script, command, or configuration entry, or
changing the signature of one, or when writing or editing the documentation of a module, type, method, function,
constructor, script, command, or configuration entry, including API documentation and command help text, lazy load
`../../documentation/interface-contracts.md`.

Before changing testable production behavior, lazy load `../tdd.md`.

When a change removes or replaces a use of a type, function, method, field or constant of the project, lazy load
`../unused-declarations.md`.

When writing or changing a boolean expression that contains a negation, or that compares a boolean test with a boolean
literal such as `true` or `false`, lazy load `../boolean-negation.md`.

When writing or changing an expression that combines two different binary or ternary operators without parentheses
between them, lazy load `../operator-precedence.md`.

When writing or changing a condition that combines two or more tests, or that tests a value whose meaning the expression
does not state, such as a date offset, a threshold, or a business rule, or writing or changing a log, exception, or
user-facing error message that a branch emits about its condition, lazy load `../named-conditions.md`.

When defining, changing, reviewing, or auditing type, function, or method names, or the names of variables declared
outside a function body, or changing a type's responsibility without renaming it, lazy load `../identifier-naming.md`.

When writing or editing a method chain or its layout, lazy load `../method-chain-layout.md`.

When writing or editing the declaration of a local variable in Java, C#, C++ or another language where the author writes
either its type or an inference keyword such as `var` or `auto`, lazy load `../local-variable-types.md`.

When writing or changing code that passes a resource it created to a constructor, or a constructor that receives or
creates a resource that must be released, lazy load `../construction-failure-cleanup.md`.

When writing or changing a script, build step, or workflow definition that needs scratch space, staged files, or a
backup, lazy load `../temporary-resources.md`.

When creating, moving, or renaming a top-level implementation or test type, lazy load `../type-organization.md`.

When writing or changing code that chooses between behaviours from a probe command's result, lazy load
`../distinguishing-causes.md`.

When accessing environment-dependent state, or writing an absolute path inside a user's home directory into code,
configuration, or tests, lazy load `../environment.md`.

When adding or widening a command-line option, launch, build, container or sandbox setting, manifest entry, or module
declaration that grants code a permission or access, or that adds modules to a runtime or image, lazy load
`../minimal-grants.md`.

When writing a local patch or workaround to another project's code, including an edit to a vendored copy that this
project keeps of a library, or updating a dependency or upstream base that such a patch targets, lazy load
`../external-workarounds.md`.

When writing or changing code, including a test, that has to use a member hidden from it, such as a private method under
test or one that another package or module of the same project needs, even by widening it or adding a member for that
caller, or that looks up or invokes a type, function, method, field, or module by a name at runtime or overrides access
control to reach a non-public member, lazy load `../reflection.md`, and for Java code then `../../java/reflection.md`,
before you choose how to reach the member.

When writing or changing code that reads, copies, parses, or transforms a file, stream, or process output whose size the
operation does not bound, such as a log, export, journal, or user-supplied data, lazy load
`../bounded-input-memory.md`.

When writing or changing a shell, batch or PowerShell script that starts another program for its caller, such as a
launcher, a wrapper, a shim or a hook script, lazy load `../launcher-environment.md`.

When writing or changing code, a script or configuration that passes an argument to a Windows batch file (`.cmd` or
`.bat`), including a tool's launcher or shim such as `npm.cmd`, lazy load `../batch-file-arguments.md`.

When writing or changing code that logs or prints a diagnostic, lazy load `../log-content.md`. This includes routine
event logs even when no error occurred.

When editing source code or configuration, lazy load `../semantic-blank-lines.md`.

When writing or changing a script or code that runs several processes at once that together can use a large share of the
machine's memory, such as browsers, encoders or workers that each load large data, including to make work on many files
or items faster, lazy load `../memory-headroom/process-count.md`, whichever machine will run it.

When writing, changing or running a step that builds a file only to make a program faster, such as a startup cache or
a profile, lazy load `../speed-only-files.md`.

Before choosing or applying a change, or adding functionality, that is meant to improve the performance of a program or
build, including a slow build, workflow, or test, lazy load `../performance-changes.md`.

Before suppressing a diagnostic, or before disabling, excluding, or relaxing a check, lazy load
`../diagnostic-suppression.md`.
