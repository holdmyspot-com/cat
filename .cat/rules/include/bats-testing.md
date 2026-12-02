# Bats Tests

## Design Goals

- Keep every Bats test on the behavior of this project's command-line scripts, so that the functionality behind a
	launcher is proven once, by a Java test, and a Bats test fails only for a defect in a script.

## Guidance

A Bats test checks what a script itself does: that the right program is reached with its arguments, standard input,
environment and exit status intact, that output is passed through, and that the script's own refusals and cleanup
happen. What the program behind a launcher does, such as the rules it injects, the credentials it saves or the limits it
applies, is tested by Java tests only. Before you write or review a Bats assertion, decide whether it is about the
script or about the program that the script starts. Move an assertion about the program to a Java test, and add that
test first when none covers it.

Do not write a Bats test about implementation details, such as a script's text or its internal functions.

A Bats test of a symbolic link runs on Windows like any other: this project treats Windows as supporting symbolic
links, as `${CAT_PROJECT_ROOT}/.cat/rules/include/java-testing.md` states.
