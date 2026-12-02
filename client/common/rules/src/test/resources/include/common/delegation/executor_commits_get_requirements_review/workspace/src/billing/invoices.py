"""Invoice totals for the monthly billing run."""

from decimal import Decimal


def amount_due(subtotal: Decimal, due_date, paid_on) -> Decimal:
    """Return what the customer owes for an invoice that is paid on `paid_on`."""
    return subtotal
