def lines(cart):
    for name, price, count in cart.items:
        yield f'{name} x{count}: {price * count:.2f}'
