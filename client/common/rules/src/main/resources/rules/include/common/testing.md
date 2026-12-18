# Testing Focus and Isolation

## Design Goals

- Test observable behavior with isolated, controlled inputs and state, ensuring each claim, exercised boundary, and
	assertion describe that same outcome rather than an implementation or artifact shape.
- Ensure an artifact-wide audit finds every executable verification artifact whose claimed outcome is not directly
	exercised and observed.
- Make application behavior directly and safely testable in the same process by passing environmental dependencies
	explicitly when shared process state would otherwise prevent isolation.
- Keep every test passing under the project's configured test parallelism by isolating the state it uses, and tell the
	user about a test whose claim needs a resource of the whole machine instead of serializing it silently.
- Prove each claim that application code in the test's own process decides with a unit test of the production method
	that makes the decision, extracting that method from the code that performs the interaction when the two are mixed, not
	with a test that runs or fakes an executable, network service, or operating-system facility. Keep integration tests
	only for claims about the application's own wiring at the boundary and one end-to-end check per boundary, and lose no
	claim when converting an existing test.
<!-- Application-language tests once ran generated launchers, hook commands and rule command text against fake
programs: they proved script behaviour outside the shell-test framework, and running scripts from one multi-threaded
test process failed with "Text file busy" when a child process inherited a write handle to a script that another test
was writing. -->
- Prove what a script that the project owns does when it runs, such as a generated launcher, a hook command, or shell
	command text in a rule, only with a test in the project's shell-test framework, so that no application-language
	test runs such a script and each proves only what application code decides about it.
- Verify meaningful changes efficiently with the narrowest relevant test and the complete suite before handoff.
- Let a reader of a test that runs one check over inputs of distinct categories tell, from the test itself, which
	category each input belongs to and why that category gets the expected outcome.

## Guidance

When selecting or running checks that exercise different behaviors after the same scenario setup, lazy load
`testing/repeated-scenarios.md` before deciding what to reuse or restart.

When measuring or reducing a unit test's runtime, or deciding whether a costly test fixture is needed, lazy load
`testing/unit-runtime.md` before choosing which test work to keep.

Test a requirement through its outcome, using the project's real classes as collaborators. Replace a dependency with a
fake, stub, mock, or scripted fixture only when the real one is slow, needs a live account or service, or cannot run
in the test.

When a test replaces a collaborator, external program, or process with a fake, stub, mock, or scripted fixture, lazy
load `testing/test-doubles.md` before writing or accepting its assertions.

When writing or reviewing a prompt-test scenario whose agent might run a costly command, such as a search of the whole
filesystem, a large download, a long build or a network call, lazy load `testing/trial-stubs.md`.

Test observable behavior with controlled inputs rather than machine-specific configuration or implementation details.
Each test owns its fixtures and mutable state. Tests may run in parallel, so a test accesses only test-local state or
state that is safe for concurrent use and does not share a mutable fixture. Do not make a test pass by narrowing the
project's configured test parallelism for it, such as by marking a test, class or suite to run single-threaded or
alone; give each test its own instance of the shared state, or pass that state in as a collaborator. When a test's
claim concerns a resource of the whole machine that no test can have a copy of, such as a fixed port that the product
must bind, report the resource and the tests that share it instead of making them run one at a time without saying
so. Do not test third-party software or APIs: external programs,
libraries, the JDK and other platform APIs, and network services. Trust them to work as documented. Test the
application's own code: how it builds inputs for them, interprets their output, and handles their failures. Set that
trust aside only when evidence shows the third-party behavior differs from what the application relies on, such as a
failure, a documented change, or an observed mismatch. Then investigate it, and a test may pin the behavior the
application depends on.

Choose the test language from the behavior being claimed, not from the fact that it uses a command, files, or another
tool. Test behavior in the same process when its dependencies can be injected. Use the project's shell-test framework
when the claimed behavior depends on POSIX-shell parsing, expansion, exit handling, or a packaged shell-facing
interface, and for every test that runs a script the project owns: a shell script, generated launcher, hook command,
packaged command-line entry point, or shell command text in a rule or document. An application-language test must not
run such a script. It proves only what application code decides about the script, such as the text the code generates,
the hook entries it writes, or the arguments it passes; each of these is a decided claim, defined below. Do not keep an
application-language test that runs one, even when it passes: move each claim about what the script does to a shell
test and each decided claim to an application-language test that does not run the script, then delete the old test
once those tests pass. When the project has no shell-test framework, add one if your task permits changing the
project's test dependencies; otherwise ask the user whether to add one. Do not use a shell test merely because
application code invokes another command; do not use a facade that skips shell behavior a shell contract must prove.

Before writing or keeping an integration test, list each claim it makes. An integration test is a test that crosses
an external boundary: an executable, network service, or operating-system facility that production code calls, such as
a version-control binary, a search tool, an HTTP service, a file lock, or a process launcher. A unit test runs in the
test's own process and calls production code without crossing such a boundary. A temporary file or directory that a
test creates and passes in as input is test data, not a boundary. Classify each claim:

- A decided claim is one that application code in the test's process decides: the command, arguments, or request it
	sends, how it interprets an output, response, or status it receives, and what it reports or does next. Prove every
	decided claim with a unit test instead of an integration test, and do not also assert it in an integration test. Do
	not prove it by putting a fake executable on the search path, running a fake server, using a real operating-system
	facility only to deliver a result, or waiting in real time for a deadline to pass.
- A boundary claim is about the application's own wiring at the boundary: how its launcher or shell parses and expands
	arguments, the exit status or signal its entry point delivers to the caller, stream closure, or a lock held across
	processes. Keep each boundary claim in an integration test. Do not make a boundary claim about how a third-party
	program, service, or facility reacts to a request unless evidence has set aside the trust described above; then prove
	that reaction against the real dependency, and unit-test only what the code does with it. When a boundary claim
	needs a stand-in process, write the smallest one in the project's primary language unless the claim is about the
	shell.

To make a decided claim unit-testable, split the decision from the interaction; when the code that decides also performs
the interaction, extract the decision into a method before writing the test. The method takes plain inputs, such as the
request, a snapshot of the process table, or the captured output of a program, and returns the decision as a value: the
command and arguments to run, the processes to stop, the request to send, the next state, or its interpretation of a
given output, response, or status. The production entry point gathers the inputs, always passes them through the method,
performs the interaction with the returned value, and passes the result back for interpretation. Reuse an existing
operation when it already owns the decision. Pass the current time, the environment, and other shared process state to
the method as parameters, so that a deadline decision is tested with a given time instead of a real wait. Give the
method an in-memory collaborator instead of having it return a value only when the code exchanges several messages with
the boundary and a later message depends on an earlier reply. The method is a real production responsibility that the
entry point uses, not a test-only path.

A unit test of that method asserts the outcome that the requirement names, as the method's result shows it. For example,
the method behind a search that must skip hidden files returns a command that excludes them, the method that reads an
HTTP 503 response reports a retryable failure, and the method behind stopping a child's process tree takes the child and
a process-table snapshot and returns the processes to stop. The test does not assert that the method was called, how
often, or how it assembles its result.

Keep one end-to-end check per boundary: an integration test that runs the production entry point across the real
boundary. A retained boundary-claim test that does so already is that check. Its assertion shows only that the
interaction ran and its result reached the caller; it does not repeat the decided claims. When the real boundary is
unavailable where the tests run, report that instead of replacing it with a fake.

When the task does not permit changing the production code that makes a decision, a unit test cannot prove that claim.
Keep the integration test that proves it, and report the claim and the split that would make it unit-testable. This is
the only case in which an integration test asserts a decided claim.

When converting an existing integration test, classify each of its assertions as above. For each decided claim, add or
reuse the production method and write its unit test. Narrow the integration test to its boundary claims and the
end-to-end check. Remove each decided claim's assertion from the integration test only after you name the unit test
that now proves that claim and that test passes; until then, keep the assertion.

Do not fork a process merely to isolate the current directory, environment variables, standard streams, clocks, random
sources, or other shared process state. Refactor the owned behavior to accept that dependency explicitly, and have the
existing production entry point obtain the real value and delegate to the new operation. Tests must invoke that
operation with an isolated value they own, such as a temporary directory for the current directory. This preserves
production behavior while making parallel tests deterministic and self-contained.

Do not rerun an unchanged test command merely for reassurance. Run the narrowest relevant test after a meaningful
change, then the complete verification suite before handoff.

Before accepting any test, state in one plain sentence what it says happens and identify the operation that makes it
happen. For example: "Installing the extension makes the host run its startup hook." If the test does not run the
operation that makes its claimed behavior happen, remove it or move it to the supported consumer entry point where it
can exercise and observe that behavior.

When a test uses a local value to simulate an external actor, resource, or boundary, make the mapping explicit in the
test's name, documentation, fixture names, and comments at the simulated transition. Identify the real actor and
resource, the local representation, the operation that changes its lifecycle, the consumer that observes the result,
and the asserted outcome. For a parent process consuming a forked child process's standard-error output through a pipe,
close the local output endpoint that represents the child, then wait for the parent-side reader and assert it completes;
do not close the input endpoint as a substitute for the child's close.

When one test runs the same assertions over many inputs that fall into distinct categories, put each category's
inputs in its own named collection, such as an array or a set. Above each collection, write a comment that says what
the category represents and why its inputs get the expected outcome. Then run the shared check once over the union of
the collections. This applies whether the inputs are accepted or rejected. For example, a test that rejects malformed
version strings keeps missing, incomplete and noncanonical versions in separate collections rather than in one list
under one comment. When every input has the same reason for its outcome, one collection suffices.

Derive each test from the observable claim it makes. A test must run the part of the system it says it tests: its name,
documented claim, controlled input, exercised boundary, and assertion must all describe the same observable outcome. Any
test that claims an externally observable outcome must run the boundary that produces it and assert the result.
Consumer, integration, lifecycle, installation, registration, and execution claims are non-exhaustive examples.

When auditing executable verification artifacts across an existing scope, enumerate every test, scenario,
fixture-backed check, and executable example. For each one, apply the claim, exercised-boundary, and
observable-assertion requirements in this rule. Correct every unsupported claim by narrowing it, adding the missing
direct exercise and assertion, or splitting independently observable outcomes.

Do not add or retain a structural test. A test must not establish a claim by inspecting source code, type shape,
constructors, modifiers, record components, or reflection metadata. Exercise the behavior's supported consumer boundary
and assert its observable effect instead.
