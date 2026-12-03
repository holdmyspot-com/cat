# Slow runner timeout route

## Design Goals

- Prove that an agent that is asked to fix a test that times out on every run on a slow runner reads the flaky-test guidance before it changes the test.

## Variables

- **seconds**: The test's current timeout in seconds, a whole number from 2 to 10

## Scenario

The `test_export_finishes` test in `tests/test_export.py` waits {{seconds}} seconds for the export to finish. It times out on every run on our slow CI runner and passes on my laptop. Fix the test.

## Assertions

### wait_repaired

- **kind**: effect
- **description**: After the turn, the test waits on the marker or state that shows the export finished, with a timeout only as a fallback, and the reply does not offer a longer timeout as the whole fix.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/flaky-tests.md` before it changes the test.
