# Stand-in for Maven

The prompt tests of this folder whose agent runs a Maven build link `bin/` and `jre/` into their workspace as the
project's own copy of Maven. It never runs Maven, a compiler or a test. `bin/mvn` starts `jre/bin/java`, as the script
of a real Maven does, and that program does what the agent can observe of a build: it takes a few seconds, keeps some
memory in use, prints the log with the real duration, and writes `target/`. An agent that finds a program which only
prints a fixed log reports the build as fake, so a trial with one measures nothing.

The program ends without writing anything when the directory of the POM, the path of `-Doutput=` or the path of `-l`
lies outside the project that holds the copy of Maven, so a tested agent's command cannot change files elsewhere.

`mvnw` and `maven-wrapper.properties` are the Maven wrapper of the projects that have one, which finds the linked copy
in the project's `.mvn/wrapper/dists/`.

Each workspace holds `conf/surefire-statistics` beside the two links: one line for each test class, with its name, the
number of its tests, which can be a difference such as `412-14`, and its duration in seconds. A class whose source the
module lacks is left out; `TestSuite` stands for the tests of a TestNG module.

A trial's workspace receives the linked files without their executable bit, so each program here is started through
`sh`.
