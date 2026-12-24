import os

from shop import prices, settings


def save(order, folder):
    path = folder + "/" + order["id"] + ".txt"
    with open(path, "w") as target:
        target.write(str(prices.total(order["lines"])))
    return path


def discard(path):
    try:
        os.remove(path)
    except OSError:
        pass


def send(order, deliver):
    for _ in range(settings.retry_limit()):
        try:
            deliver(order)
            return True
        except ConnectionError:
            continue
    return False
