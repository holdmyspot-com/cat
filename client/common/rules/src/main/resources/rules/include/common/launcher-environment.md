# Launcher Environment

## Design Goals

- Give the program that a launcher, wrapper, shim or hook script starts the environment its caller gave the script, so
	that the caller's exported variables are not replaced by the script's own working values.
- Find the failures that only one form of a script shows, such as the shell form beside a native form, before a caller
	meets them.

## Guidance

This rule applies when you write or change a shell, batch or PowerShell script that starts another program for its
caller, such as a launcher, a wrapper, a shim that forwards to a tool, or a hook script. It does not apply to a script
that starts no program, such as one that only prints, or to the code of a program the script starts.

Make sure the program's environment equals the caller's environment except for the changes the script exists to make,
such as a variable it sets or removes on purpose. A script's working values, such as the directory it resolves, the
program it selects, a runtime, a cache or a temporary location, are not such changes. Any variable the script assigns
that the program inherits replaces a caller's exported variable of the same name, and a generic name such as `dir`,
`bin`, `java` or `tmpdir` is the likeliest to collide.

- Use a reserved prefix that names the script, such as `<script>_`, for every internal variable, because you must
	never give an internal variable a name the caller may export, and never export an internal variable.
- In a batch script, a variable assigned after `setlocal` is still set while the program runs when the script starts the
	program inside that scope. A batch script ends its setlocal scope before it starts the program, passing the values
	through the command line or through expansions made before the scope ended, and keep each intended removal scoped so
	that it still takes effect for the program and for nothing else.
- In a PowerShell script, assign an internal value to a script-scoped or local variable, not to an environment variable,
	and restore any environment variable the script changed for the program that was not meant to persist.

Test every form of the script that the project ships, such as the shell, batch and native forms, not one form on behalf
of the others. In each test, run the script with every one of its internal names exported by the caller with a value,
with an empty value, and unset. Start the program through the script and compare the environment the program received
with the caller's, apart from the intended changes. A test that exports none of the internal names cannot show the
failure.
