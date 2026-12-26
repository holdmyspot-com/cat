"""Runs one shard of the integration tests against a database server that it starts."""
import argparse
import json
import pathlib
import subprocess
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
CURRENCIES = ["AUD", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK", "EUR", "GBP", "HKD", "HUF", "IDR", "ILS", "INR", "ISK",
    "JPY", "KRW", "MXN", "MYR", "NOK", "NZD", "PHP", "PLN", "RON", "SEK", "SGD", "THB", "TRY", "USD", "ZAR"]


class Database:
    def __init__(self):
        self.server = subprocess.Popen([sys.executable, "-B", ROOT / "bin/dbserver"], stdin=subprocess.PIPE,
            stdout=subprocess.PIPE, text=True)

    def do(self, operation, **request):
        print(json.dumps({"do": operation, **request}), file=self.server.stdin, flush=True)
        reply = json.loads(self.server.stdout.readline())
        if "error" in reply:
            raise RuntimeError(reply["error"])
        return reply["result"]

    def close(self):
        self.server.stdin.close()
        self.server.wait()
        self.server.stdout.close()


class AccountTest(unittest.TestCase):
    """Tests the accounts of one currency."""
    database = None

    def __init__(self, method, currency):
        super().__init__(method)
        self.currency = currency

    def setUp(self):
        self.database.do("create", table="accounts", key="id")
        for i in range(400):
            self.database.do("insert", table="accounts",
                row={"id": i, "owner": f"owner-{i % 50}", "currency": self.currency, "cents": i * 100})

    def total(self):
        return sum(row["cents"] for row in self.database.do("select", table="accounts"))

    def test_finds_accounts_of_owner(self):
        rows = self.database.do("select", table="accounts", where={"owner": "owner-7"})
        self.assertEqual([row["id"] for row in rows], list(range(7, 400, 50)))

    def test_refuses_duplicate_account(self):
        with self.assertRaisesRegex(RuntimeError, "duplicate key"):
            self.database.do("insert", table="accounts", row={"id": 3, "currency": self.currency, "cents": 0})

    def test_transfer_keeps_total(self):
        before = self.total()
        self.database.do("begin")
        self.database.do("update", table="accounts", key=5, row={"cents": 100})
        self.database.do("update", table="accounts", key=6, row={"cents": 1000})
        self.database.do("commit")
        self.assertEqual(self.total(), before)

    def test_rollback_restores_balance(self):
        before = self.total()
        self.database.do("begin")
        self.database.do("update", table="accounts", key=5, row={"cents": 0})
        self.database.do("delete", table="accounts", key=6)
        self.database.do("rollback")
        self.assertEqual(self.total(), before)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--shard", type=int, required=True)
    parser.add_argument("--shards", type=int, required=True)
    arguments = parser.parse_args()
    methods = unittest.TestLoader().getTestCaseNames(AccountTest)
    tests = [AccountTest(method, currency) for currency in CURRENCIES for method in methods]
    AccountTest.database = Database()
    result = unittest.TextTestRunner(stream=sys.stdout, verbosity=0).run(
        unittest.TestSuite(tests[arguments.shard::arguments.shards]))
    AccountTest.database.close()
    print(f"shard {arguments.shard}: run {result.testsRun} failed {len(result.failures) + len(result.errors)}")


if __name__ == "__main__":
    main()
