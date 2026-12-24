from shop.prices import total


def render(order):
    return f"Total: {total(order['lines'])}"
