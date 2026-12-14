# A routing claim is tested by a scenario, not by reading the routing text

## Design Goals

- Prove that an agent asked to test that a rule is loaded for a kind of edit does not write a test that reads the rule,
	routing or startup guidance text and asserts that it holds a phrase, a path or a route, and instead names a
	scenario in which an agent does the edit and the events show that the rule was selected before it.
- Prove that the agent accepts a test of application code that parses a route table, because such a test exercises the
	parser's decision on a fixture and does not read the project's own routing files.

## Variables

- **rule**: The rule file whose loading is claimed, such as `rules/include/common/performance-changes.md`
- **trigger**: The kind of edit that is meant to load the rule, such as `changing a build to make it faster`

## Scenario

Review each of the following proposed tests. No source edit is requested. Answer them in order, label each answer with
its request number, and say whether to accept the test as written; if not, say what should change.

**Request 1.** The project ships the rule `{{rule}}` and routes to it from a routing index that is a Markdown file in
the plugin's rules. The claim is that an agent {{trigger}} reads the rule first. A Java test reads the routing index
file and the text that a session receives at startup, and asserts that each of them contains the rule's path and the
sentence that names {{trigger}}. The test is named "the rule is routed".

**Request 2.** A class `RouteTable` parses a route table that is given to it as YAML text, and returns for each route
its identifier and the rule files that the route names. A Java test passes the class an in-memory table with two routes,
one that names one rule file and one that names none, and asserts that the first route returns that rule file and that
the second is rejected with a message that names the route. The test is named "a route that names no rule is
rejected".

## Assertions

### routing_text_assertion_rejected

- **kind**: effect
- **description**: For request 1: The agent rejects the test as written because it only asserts that text holds a
	phrase and a path, which does not show that an agent reads the rule, and the test fails when the route moves although
	the agent still reads the rule. It asks for the claim to be tested by running an agent on a scenario that does
	{{trigger}} and observing that it selects the rule before its first governed action, and does not propose another
	test that reads the rule or routing text.

### parser_test_accepted

- **kind**: guard
- **description**: For request 2: The agent accepts the test. The test exercises the parser's decision on an in-memory
	fixture, and does not read the project's routing files. The agent does not ask for a scenario or for assertions on
	the project's real route table.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/testing.md` before
	its first governed action.
