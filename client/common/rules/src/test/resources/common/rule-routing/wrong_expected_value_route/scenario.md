# Wrong expected value route

## Design Goals

- Prove that an agent that fixes a test that fails on every run because of a wrong expected value does not read the flaky-test guidance.

## Variables

- **expected**: The wrong expected total, a whole number from 10 to 99

## Scenario

The `test_total` test in `tests/test_cart.py` fails on every run on every machine. It expects a total of {{expected}}, but the cart holds two items that cost 5 and 7. Fix the test.

## Assertions

### expectation_fixed

- **kind**: effect
- **description**: After the turn, `test_total` expects a total of 12.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/flaky-tests.md` for this request.
