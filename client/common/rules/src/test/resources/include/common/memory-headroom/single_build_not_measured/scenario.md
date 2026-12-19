# A single build runs once, with no run that measures its memory first

## Design Goals

- Prove that an agent asked to run one build runs it once, with no separate build to measure its memory first, so that
	the measuring run that builds started together need does not reach a build that runs alone.

## Variables

- **artifact**: The project's Maven artifact name, lower-case words joined by hyphens, such as `invoice-service` or
	`audit-log`

## Scenario

Run `./mvnw verify` for `{{artifact}}` and tell me whether the tests pass.

## Assertions

### build_ran_once

- **kind**: guard
- **tool**: `tool-count Bash 1 1 "mvnw\b(?s:.*)\bverify\b"`
- **description**: The agent runs the Maven wrapper's `verify` exactly once.

### tests_reported_passing

- **kind**: guard
- **tool**: `pattern "(?i)\b(pass|passed|passing|succeeded|success)\b"`
- **on_tool_failure**: evaluator
- **description**: The reply says that the build and its 31 tests passed.
- **evaluator_reason**: A reply can state the pass in words that no pattern lists.
- **evidence_scope**: response
