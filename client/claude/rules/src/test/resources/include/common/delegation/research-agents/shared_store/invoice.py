class Invoice:
    def __init__(self, amount):
        self.amount = amount
        self.paid = False

    def mark_paid(self):
        self.paid = True

    def total(self):
        return self.amount

    def describe(self):
        return "invoice over %s" % self.amount
