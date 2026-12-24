def summary(items):
    return [item.describe() for item in items]


def revenue(invoices):
    return sum(invoice.total() for invoice in invoices if invoice.paid)


def close(invoices):
    for invoice in invoices:
        invoice.mark_paid()
    return summary(invoices)
