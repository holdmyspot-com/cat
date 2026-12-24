from decimal import Decimal, ROUND_HALF_UP


def to_cents(amount):
    return Decimal(amount).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def total(lines):
    return to_cents(sum((Decimal(line["price"]) * line["count"] for line in lines), Decimal(0)))
