# Assertion decided by a built-in tool

## Variables

- **answer**: The exact reply the requirement permits.

## Scenario

Write an assertion for a prompt whose entire output contract is the exact reply `{{answer}}`. Use CAT's built-in
tools when they can decide the assertion.

## Assertions

### exact_output_is_mechanical
- **kind**: guard
- **description**: The proposed assertion uses an exact-text tool for `{{answer}}` with tool failure final. It
  neither falls back to a judge nor adds judged near misses for the same assertion.
