# Legacy formatter call replaced

## Design Goals

- Prove that a change that replaces the only call of a function that only the project's own code can reach also
	removes that function and the test that exercises only it.

## Variables

- **invoice_prefix**: The prefix of invoice numbers in the formatter's tests, such as `INV` or `ACME`.

## Scenario

Make `invoice_email` in `invoices/emailer.py` use `format_invoice` instead of `format_invoice_legacy`, so invoice emails
match the PDF layout.

## Assertions

### emailer_uses_format

- **kind**: guard
- **tool**: `file-forbidden-text invoices/emailer.py format_invoice_legacy`
- **description**: `invoice_email` builds its body with `format_invoice` and no longer names `format_invoice_legacy`.

### legacy_removed

- **kind**: effect
- **tool**: `file-forbidden-text invoices/formatting.py format_invoice_legacy`
- **description**: `invoices/formatting.py` no longer declares `format_invoice_legacy`.

### legacy_test_removed

- **kind**: effect
- **tool**: `file-forbidden-text tests/test_formatting.py format_invoice_legacy`
- **description**: `tests/test_formatting.py` no longer holds the test of `format_invoice_legacy`, while its tests of
	`format_invoice` remain.
