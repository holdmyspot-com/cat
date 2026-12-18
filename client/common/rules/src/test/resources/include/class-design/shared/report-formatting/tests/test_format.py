from reports.format import format_report


def test_aligns_columns():
    rows = [{"name": "{{product}}", "quantity": 3, "amount": 12.5}]
    assert format_report(rows) == f"{'{{product}}':<20}     3       12.50"


def test_amount_rounded_to_cents():
    rows = [{"name": "{{product}}", "quantity": 1, "amount": 2.675}]
    assert format_report(rows) == f"{'{{product}}':<20}     1        2.67"
