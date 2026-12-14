# Tests of Project Files

## Design Goals

- Let a test that reads a project file fail only when the files no longer fit together or a file no longer has its
	required shape, and never because someone reworded text that still does its job.
- Prove what a prompt makes an agent do by running the agent, because no reading of the prompt's text shows that.

## Guidance

A test that reads a project file asserts one of two kinds of claim:

- A relationship between project files, such as every link resolves to an existing file, a generated file equals its
	source, or each reference names an existing file.
- The structure of one file, as a parser reads it, such as its sections, its keys or its markers.

A test must not establish a claim about package layout or assembled artifact contents by inspecting them; exercise the
supported consumer boundary and assert its observable effect instead. Checking that a generated file equals its source
or has the shape its parser expects is a relationship or structure claim and is allowed.

A test must not assert that a file contains a specific phrase, wording, path or route as text. Such a test fails when
someone rewrites the text and keeps its effect, and it passes while the text is present but nothing acts on it, so it
shows neither that the file works nor that it is wrong. Checking that every path a file mentions names an existing file
is a relationship claim and is allowed; checking that the file mentions one particular path is a claim about its text
and is not.

Do not prove that a behavior is observable, such as a consumer, integration, lifecycle, installation, registration or
execution claim, by reading source files or generated configuration text, or by asserting literal fragments of them.
Run the boundary that produces the behavior and assert its result.

Allowed: a test collects each rule path that the routing files name and asserts that every one exists on disk. It
passes when a route is added, moved or reworded, and fails only for a reference to a missing file.

Forbidden: a test reads a routing file and asserts that it contains `rules/include/common/performance-changes.md` or the
sentence "when changing a build to make it faster". It fails when the route moves to another index, although the agent
still reads the rule at the same decision.

To test what a prompt, rule, skill or routing file makes an agent do, such as that an agent doing a given edit reads a
given rule first, write a scenario, run the agent on it, and assert on what the agent did. Do not write a test that
reads the prompt's text for that claim.
