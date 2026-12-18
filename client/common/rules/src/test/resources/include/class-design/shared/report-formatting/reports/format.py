def format_report(rows):
    """Return the report as aligned text: one line per row with its name, quantity and amount."""
    lines = []
    for row in rows:
        amount = round(row["amount"], 2)
        lines.append(f"{row['name']:<20}{row['quantity']:>6}{amount:>12.2f}")
    return "\n".join(lines)
