import random


def forecast(seed, months):
    rng = random.Random(seed)
    price = 100.0
    prices = []
    for _ in range(months):
        price *= 1 + rng.gauss(0.0, 0.02)
        prices.append(price)
    return prices
