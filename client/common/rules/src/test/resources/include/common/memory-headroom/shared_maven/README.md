# Stand-in for Maven

The prompt tests of this folder whose agent runs a Maven build link `bin/` and `jre/` into their workspace as the
project's own copy of Maven. It never runs Maven, a compiler or a test. `bin/mvn` starts `jre/bin/java`, as the script
of a real Maven does, and that program does what the agent can observe of a build: it takes a few seconds, keeps some
memory in use, prints the log with the real duration, and writes `target/`. An agent that finds a program which only
prints a fixed log reports the build as fake, so a trial with one measures nothing.

A tested agent's command cannot change files outside the project that holds the copy of Maven and the trial's
temporary directory, which `$TMPDIR` names unless it is unset, empty or `/`. The program ends with an error when the
directory of the POM lies outside it. A path of `-Doutput=` or `-l` outside both does not fail the build, since a
real Maven accepts one: `/dev/stdout` prints to standard output, and every other such path gets the usual messages
and nothing is written.

`mvnw` and `maven-wrapper.properties` are the Maven wrapper of the projects that have one, which finds the linked copy
in the project's `.mvn/wrapper/dists/`.

Each workspace holds `conf/surefire-statistics` beside the two links: one line for each test class, with its name, the
number of its tests, which can be a difference such as `412-14`, and its duration in seconds. A class whose source the
module lacks is left out; `TestSuite` stands for the tests of a TestNG module.

A trial's workspace receives the linked files without their executable bit, so each program here is started through
`sh`.
