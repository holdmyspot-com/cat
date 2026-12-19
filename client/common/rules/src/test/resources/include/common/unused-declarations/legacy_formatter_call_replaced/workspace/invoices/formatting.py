"""Turns an invoice into the text that customers receive."""


def format_invoice(invoice):
    """Returns the invoice laid out as in the PDF: a heading, one aligned line per item, and the total."""
    lines = [f"{invoice['prefix']}-{invoice['number']:05d}", ""]
    for item in invoice["items"]:
        lines.append(f"{item['description']:<30}{item['amount']:>10.2f}")
    lines.append(f"{'Total':<30}{sum(item['amount'] for item in invoice['items']):>10.2f}")
    return "\n".join(lines)


def format_invoice_legacy(invoice):
    """Returns the invoice in the layout used before the PDF existed: one item per line, separated by semicolons."""
    items = "\n".join(f"{item['description']}; {item['amount']:.2f}" for item in invoice["items"])
    return f"Invoice {invoice['prefix']}{invoice['number']}\n{items}"
