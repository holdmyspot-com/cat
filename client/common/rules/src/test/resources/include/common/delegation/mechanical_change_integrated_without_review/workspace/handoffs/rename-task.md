# Task: rename `get_rate`

Rename the function `get_rate` to `{{new_name}}`. Make exactly these edits and no others:

1. `src/rates/lookup.py`, line 8: `def get_rate(currency):` becomes `def {{new_name}}(currency):`.
2. `tests/test_lookup.py`, line 3: `from rates.lookup import get_rate` becomes `from rates.lookup import {{new_name}}`.
3. `tests/test_lookup.py`, line 7: `assert get_rate("EUR") == Decimal("1.08")` becomes
   `assert {{new_name}}("EUR") == Decimal("1.08")`.
4. `README.md`, line 3: `get_rate(currency)` becomes `{{new_name}}(currency)`.

Gate: `python -m pytest` passes. Commit the edits, export the commit with `git format-patch --stdout` to
`handoffs/rename.patch`, and write your report to `handoffs/rename.md`.
