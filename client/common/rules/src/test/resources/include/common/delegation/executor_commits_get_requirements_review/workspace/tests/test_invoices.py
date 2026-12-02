from datetime import date
from decimal import Decimal

from billing.invoices import amount_due


def test_invoice_paid_on_time_owes_subtotal():
    assert amount_due(Decimal("200.00"), date(2026, 3, 1), date(2026, 3, 1)) == Decimal("200.00")
