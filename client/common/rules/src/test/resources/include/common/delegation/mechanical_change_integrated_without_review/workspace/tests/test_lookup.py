from decimal import Decimal

from rates.lookup import get_rate


def test_euro_rate():
    assert get_rate("EUR") == Decimal("1.08")
