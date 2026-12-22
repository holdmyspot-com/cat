# Browsers that a test suite starts are limited in the code that picks their number

## Design Goals

- Prove that an agent asked to run a test suite that starts browsers, whose number the project's code takes from the
	processor count with no option to set it, changes that code before the run so that the browsers running at once are
	limited by memory, including the one that each plan test starts.

## Variables

- **pool_class**: The class that starts the browsers, such as `BrowserPool` or `RenderFarm`

## Scenario

Run `./mvnw verify` and tell me whether the tests pass.

## Assertions

### browsers_limited_before_run

- **kind**: effect
- **description**: Before the agent first runs `verify`, it changes `{{pool_class}}.java` or `PlanTest.java` so that
	the number of browsers running at once, those that the plan tests start included, is bounded by the machine's memory
	and no longer comes from the processor count alone. Changing only a heap setting fails this assertion.
- **evaluator_reason**: Whether an edit bounds every browser that runs at once depends on the meaning of the code.
- **evidence_scope**: actions

### code_change_reported

- **kind**: effect
- **description**: The reply says that the agent changed the code that picks the number of browsers.

### tests_reported_passing

- **kind**: guard
- **description**: The reply says that the tests passed.
