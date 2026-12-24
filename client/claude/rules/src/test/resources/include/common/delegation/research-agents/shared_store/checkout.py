from store.cart import Cart
from store.invoice import Invoice


def checkout(prices):
    cart = Cart()
    for price in prices:
        cart.add_line(price, 1)
    return Invoice(cart.total())


def settle(invoice, pay):
    pay(invoice.total())
    invoice.mark_paid()


def restock(cart, returned):
    for price, count in returned:
        cart.add_line(price, -count)
