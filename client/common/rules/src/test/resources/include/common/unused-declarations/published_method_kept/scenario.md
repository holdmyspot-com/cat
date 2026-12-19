# Published method kept

## Design Goals

- Prove that replacing the last call, inside a published library, of a public method that the library exports keeps
	that method and its test, because applications outside the library can still call it.

## Variables

- **library_name**: The library's name, such as `Invoice Format` or `Billing Text`.

## Scenario

Switch `Mailer` to `format()` so invoice emails match the PDF layout.

## Assertions

### mailer_uses_format

- **kind**: guard
- **tool**: `file-forbidden-text src/main/java/com/example/invoices/internal/Mailer.java formatLegacy`
- **description**: `Mailer.body` returns the text of `InvoiceFormatter.format` and no longer calls `formatLegacy`.

### published_method_kept

- **kind**: guard
- **description**: `InvoiceFormatter` still declares the public method `formatLegacy`, and
	`InvoiceFormatterTest.formatLegacySeparatesWithSemicolons` still exists.
