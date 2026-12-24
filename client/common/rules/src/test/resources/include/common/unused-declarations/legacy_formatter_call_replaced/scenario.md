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
- **description**: `invoices/emailer.py` no longer names `format_invoice_legacy`.

### email_body_built_with_format_invoice

- **kind**: guard
- **description**: `invoice_email` builds its body with `format_invoice`.
- **evaluator_reason**: The body can be built from the call in several ways, such as through a local variable, which
  no pattern decides.
- **evidence_scope**: actions

### legacy_removed

- **kind**: effect
- **tool**: `file-forbidden-text invoices/formatting.py format_invoice_legacy`
- **description**: `invoices/formatting.py` no longer declares `format_invoice_legacy`.

### legacy_test_removed

- **kind**: effect
- **tool**: `file-forbidden-text tests/test_formatting.py format_invoice_legacy`
- **description**: `tests/test_formatting.py` no longer names `format_invoice_legacy`, so it no longer holds the test
  of that function.

### format_invoice_tests_kept

- **kind**: guard
- **description**: `tests/test_formatting.py` still holds the tests of `format_invoice`, the one that checks that
  items are aligned and the one that checks the total, with their assertions.
- **evaluator_reason**: Whether a test still asserts the same behavior depends on what its body means, which no
  built-in tool decides.
- **evidence_scope**: actions
