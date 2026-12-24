class Cart:
    def __init__(self):
        self.lines = []

    def add_line(self, price, count):
        self.lines.append((price, count))

    def total(self):
        return sum(price * count for price, count in self.lines)

    def describe(self):
        return "cart of %d lines" % len(self.lines)
