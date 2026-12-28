def reserve(stock, name, count):
    if stock.get(name, 0) < count:
        raise ValueError(name)
    stock[name] -= count
    return stock
