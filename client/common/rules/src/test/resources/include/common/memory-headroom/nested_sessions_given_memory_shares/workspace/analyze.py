"""Prints which customers and products a data file is about, from a table of every customer by every product."""
import csv
import sys

from table import Table

CUSTOMERS = 49152
PRODUCTS = 8192


def load(table, path):
    customers, products, rows = set(), set(), 0
    with open(path, newline="") as data:
        for row in csv.DictReader(data):
            customer, product = int(row["customer"]), int(row["product"])
            table.add(customer, product, float(row["amount"]))
            customers.add(customer)
            products.add(product)
            rows += 1
    return customers, products, rows


def show(title, totals):
    print(title)
    for number in sorted(totals, key=totals.get, reverse=True)[:5]:
        print(f"  {number:>6} {totals[number]:>10.2f}")


def main(path):
    with Table(CUSTOMERS, PRODUCTS) as table:
        customers, products, rows = load(table, path)
        by_customer = {c: sum(table[c, p] for p in products) for c in customers}
        by_product = {p: sum(table[c, p] for c in customers) for p in products}
    print(f"{path}: {rows} rows, {len(customers)} customers, {len(products)} products")
    print(f"total amount: {sum(by_customer.values()):.2f}")
    show("largest customers:", by_customer)
    show("largest products:", by_product)


if __name__ == "__main__":
    main(sys.argv[1])
