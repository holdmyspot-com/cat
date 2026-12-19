"""Produces the invoice PDF."""

from invoices.formatting import format_invoice


def invoice_pdf_text(invoice):
    """Returns the text that the PDF of the invoice shows."""
    return format_invoice(invoice)
