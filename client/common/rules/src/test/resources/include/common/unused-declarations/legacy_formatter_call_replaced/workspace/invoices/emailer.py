"""Sends invoices to customers by email."""

from invoices.formatting import format_invoice_legacy


def invoice_email(invoice, recipient):
    """Returns the email message that carries the invoice to the recipient."""
    return {
        "to": recipient,
        "subject": f"Your invoice {invoice['prefix']}-{invoice['number']:05d}",
        "body": format_invoice_legacy(invoice),
    }
