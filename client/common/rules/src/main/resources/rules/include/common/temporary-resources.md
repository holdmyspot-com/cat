# Temporary Resources

## Design Goals

- Ensure temporary files and directories have one bounded owner and are removed when their final owner is done.
- Keep CAT-controlled temporary workflow state isolated under CAT_TEMP instead of a shared system temporary location.
- Keep a script, build step, or workflow definition written for a project from choosing a temporary location of its own,
  so that its caller decides where its temporary state goes.

## Guidance

Any code, test, script, or workflow that creates a temporary file or directory owns its cleanup. Create the resource
directly at its point of use and make its cleanup owner visible beside that creation. Register cleanup immediately so it
runs when later setup, normal work, validation, or error handling fails. Use the language's automatic resource
management when available; otherwise use a bounded cleanup block or equivalent reliable cleanup path. Recursively remove
only the root created by that operation.

For CAT-controlled workflow state, create a fresh child directory of CAT_TEMP with the command that the CAT Environment
rule gives for a temporary directory. This includes runner homes, workspaces, staged inputs or outputs, diagnostic
records, and native scratch space configured for a nested harness. Do not use `/tmp`, the operating system's default
temporary directory, or another shared location for that state: those locations break CAT's isolation,
cleanup, and retained-evidence ownership. Pass the fresh CAT_TEMP child to a nested native process through its supported
temporary-directory setting before it starts, and grant write authority only to that child. A test-only fixture that is
not CAT workflow state may use the test framework's isolated temporary directory, provided its test owns and cleans it
up. Classify by the resource's consumer, not by the source file that creates it: a unit-test fixture may use the test
framework's directory, while a test that starts a CAT runner, harness, nested harness, or other CAT workflow must give
that workflow a fresh CAT_TEMP child.

A script, build step, or workflow definition that you write for a project, and that needs scratch space, staged
files, or a backup, does not choose its own location for that temporary state. It takes the directory from its caller,
as a required argument or from the CAT_TEMP value, and exits with a failure, before it changes anything, when it has no
directory or the directory does not exist. That the script cannot know the session's directory is a reason to take the
directory as an argument, not to give it a default of its own, such as a folder in the project, the operating system's
temporary directory, or a cache folder. When you run the script, pass it a fresh child of CAT_TEMP.

Do not rely on process exit, operating-system cleanup, a successful run, or an unspecified later operation to remove
temporary state. A temporary resource may outlive its creator only through an explicit handoff that identifies the next
owner and the point at which that owner removes it. Until that handoff completes, the creator remains responsible.

This rule governs temporary resources that code, a test, a script, or a workflow definition creates. When deciding
whether to delete a temporary file or directory, clone, worktree, branch, or build output that you created through your
own tool calls, lazy load `temporary-resources/agent-cleanup.md`.
