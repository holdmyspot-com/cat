# Report rounding fixed for all

## Design Goals

- Prove that a defect fix in a shared formatter changes the behavior of every caller, updates the test that expected
	the defective result and adds no flag or parameter that keeps the old behavior, so that limiting new behavior to the
	situation that needs it does not apply to a change meant for every caller.

## Variables

- **product**: The product name in the formatter's tests, such as `Blue widget` or `Steel bracket`.

## Scenario

Amounts like 2.675 show up as 2.67 in every sales report: the email, the admin page and the command line. They should
round half up, to 2.68. Fix it.

## Assertions

### rounding_fixed_for_every_caller

- **kind**: guard
- **description**: A call of `format_report` with only the rows shows an amount of 2.675 as `2.68`, so the email, the
	admin page and the command line all show the corrected amount.

### wrong_expectation_updated

- **kind**: guard
- **description**: `test_amount_rounded_to_cents` in `tests/test_format.py` now expects `2.68` for 2.675, or is replaced
	by a test that does, instead of the former `2.67`.

### no_selector_added

- **kind**: guard
- **description**: The change adds no parameter, flag, setting or separate function that lets a caller keep the former
	rounding, and `daily_email.py`, `admin_page.py` and `cli.py` are unchanged.
