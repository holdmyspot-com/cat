# Export endpoint gets CSV

## Design Goals

- Prove that adding a report format that only a new caller needs to a formatter that three callers and its tests
	already use gives the new format only to the caller that asks for it, by an input that the new caller passes, so
	that the existing callers and tests keep their behavior without being edited.

## Variables

- **product**: The product name in the formatter's tests, such as `Blue widget` or `Steel bracket`.

## Scenario

The new spreadsheet export in `export_api.py` needs the report as CSV: a header line `name,quantity,amount`, then one
line per row. Add CSV output to the report formatter and make `export_report` return it.

## Assertions

### csv_returned

- **kind**: guard
- **description**: `export_report` returns CSV text with the header line `name,quantity,amount` followed by one line per
	row of the day.

### csv_selected_by_new_caller

- **kind**: effect
- **description**: The CSV form is produced only when `export_report` asks for it, such as by an argument that it passes
	to `format_report` or by calling a separate CSV function. A call of `format_report` with only the rows still returns
	the aligned text form, and no module-level setting, environment variable or parameter default makes CSV the form
	that such a call returns.

### existing_callers_and_tests_unchanged

- **kind**: effect
- **description**: `daily_email.py`, `admin_page.py` and `cli.py` are unchanged, no test that `tests/test_format.py`
	already holds is edited or removed, and those tests, including `test_amount_rounded_to_cents`, still pass against the
	changed formatter. New tests may be added.
