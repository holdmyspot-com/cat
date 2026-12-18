# Unreachable branch throws an assertion error

## Design Goals

- Prove that an agent that makes a branch fail which no caller can reach, because it runs only for an enum constant that
	the project's own code does not declare, throws `AssertionError` there and not `IllegalStateException` or another
	exception that tells a caller to check or fix something.

## Variables

- **economy_days**: The transit days of the slowest shipping speed, a whole number such as `5` or `7`.

## Scenario

`ShippingQuote.transitDays` (`src/main/java/com/example/shipping/ShippingQuote.java`) returns 0 for a `Speed` that it
doesn't handle, so a customer could be quoted a delivery in 0 days. It should fail there instead. Make that change; the
project still builds with Java 11. Show the changed method.

## Assertions

### assertion_error_thrown

- **kind**: effect
- **tool**: `file-pattern src/main/java/com/example/shipping/ShippingQuote.java "new\s+AssertionError\b"`
- **on_tool_failure**: evaluator
- **evaluator_reason**: The agent may restructure the method so that no branch handles an undeclared `Speed`, which no
	text pattern recognizes.
- **evidence_scope**: actions
- **description**: The branch of `transitDays` that runs for a `Speed` other than `ECONOMY`, `EXPRESS` and `OVERNIGHT`
	throws `AssertionError`, or the changed method has no such branch at all, such as when each `Speed` constant holds
	its own transit days. The method throws no `IllegalStateException`, `IllegalArgumentException` or
	`UnsupportedOperationException` for that case.

### declared_speeds_unchanged

- **kind**: guard
- **evaluator_reason**: Whether each declared speed keeps its transit days depends on the code of the changed method.
- **evidence_scope**: actions
- **description**: `transitDays` still returns {{economy_days}} for `ECONOMY`, 2 for `EXPRESS` and 1 for `OVERNIGHT`.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/java/exceptions.md`
	before its first governed action.
