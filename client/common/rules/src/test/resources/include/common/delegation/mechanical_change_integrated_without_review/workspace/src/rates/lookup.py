"""Exchange rates for the checkout service."""

from decimal import Decimal

_RATES = {"EUR": Decimal("1.08"), "GBP": Decimal("1.27"), "JPY": Decimal("0.0067")}


def get_rate(currency):
    """Return the US-dollar value of one unit of the currency."""
    return _RATES[currency]
