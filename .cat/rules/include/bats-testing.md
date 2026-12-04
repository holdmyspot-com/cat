# Bats Tests

## Design Goals

- Keep every Bats test on the behavior of this project's command-line scripts, so that the functionality behind a
	launcher is proven once, by a Java test, and a Bats test fails only for a defect in a script.
- Keep Bats tests independent of the build and of third-party applications, by putting stubs in place of every program
	that a script starts.

## Guidance

A Bats test checks what a script itself does: that the right program is reached with its arguments, standard input,
environment and exit status intact, that output is passed through, and that the script's own refusals and cleanup
happen. What the program behind a launcher does, such as the rules it injects, the credentials it saves or the limits it
applies, is tested by Java tests only. Before you write or review a Bats assertion, decide whether it is about the
script or about the program that the script starts. Move an assertion about the program to a Java test, and add that
test first when none covers it.

A Bats test runs no real program except the script under test and the basic utilities that a POSIX shell script uses for
its own work, such as `sed`, `grep`, `mkdir` and `tar`, and, for the scripts that only the workflows run on GitHub's
hosted runners, `jq` and `openssl`: not a third-party application such as `curl`, `git`, `gh`, `java` or a harness,
whose own behavior this project trusts, and not this project's Java programs or the launchers that the build generates
for them, which the Java tests cover. Where the script's handling of a program's result matters, put a stub on `PATH` or
in the program's place that reports the exit status and output the real program would give for the arguments and input
it receives, and does nothing else. The test then checks how the script responds to that result, and, where it matters,
which arguments and input the stub received.

Do not write a Bats test about implementation details, such as a script's text or its internal functions.

A Bats test of a symbolic link runs on Windows like any other: this project treats Windows as supporting symbolic
links, as `${CAT_PROJECT_ROOT}/.cat/rules/include/java-testing.md` states.
