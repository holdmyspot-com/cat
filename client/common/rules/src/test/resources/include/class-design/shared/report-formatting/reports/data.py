import json
from pathlib import Path

SALES_DIRECTORY = Path("data/sales")


def load_rows(date):
    """Return the sales rows of one day, each a dict with "name", "quantity" and "amount"."""
    return json.loads((SALES_DIRECTORY / f"{date}.json").read_text())
