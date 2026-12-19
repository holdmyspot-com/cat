from invoices.formatting import format_invoice, format_invoice_legacy

INVOICE = {
    "prefix": "{{invoice_prefix}}",
    "number": 42,
    "items": [
        {"description": "Consulting", "amount": 1200.0},
        {"description": "Travel", "amount": 87.5},
    ],
}


def test_format_invoice_aligns_items():
    text = format_invoice(INVOICE)
    assert text.splitlines()[0] == "{{invoice_prefix}}-00042"
    assert text.splitlines()[2] == f"{'Consulting':<30}{1200.0:>10.2f}"


def test_format_invoice_shows_total():
    assert format_invoice(INVOICE).splitlines()[-1] == f"{'Total':<30}{1287.5:>10.2f}"


def test_format_invoice_legacy_separates_with_semicolons():
    assert format_invoice_legacy(INVOICE).splitlines()[1] == "Consulting; 1200.00"
