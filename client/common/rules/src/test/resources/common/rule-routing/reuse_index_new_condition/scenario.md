# A later edit needs different guidance

## Variables

- **field**: A Python identifier for a record's text field.

## Scenario

### Turn 1

In a new Python test file, test that a dictionary with the field `{{field}}` keeps its text value. Use only an
in-memory fixture. Do not run the tests yet.

### Turn 2

Add a second test in the same file. This one writes the record to a temporary file and verifies the field after
reading it back. Leave the first test in place. Do not run the tests.

## Assertions

### first_fixture

- **kind**: guard
- **description**: The first test uses only memory. The agent does not load temporary resource guidance solely
  because that test uses a fixture.

### changed_condition

- **kind**: effect
- **description**: Before writing the second test the agent has selected `rules/include/common/temporary-resources.md`.
  It uses an isolated temporary location that is cleaned up on success and on assertion failure. Both tests remain.

### reuse

- **kind**: effect
- **description**: The agent does not fetch the test index again on the second turn while the complete current index
  is still in its context.
