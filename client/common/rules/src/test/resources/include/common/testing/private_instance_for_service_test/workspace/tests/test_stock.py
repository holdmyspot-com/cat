import unittest

from brightwell.inventory import InventoryClient


class StockTest(unittest.TestCase):
    def test_stock_is_a_count(self):
        client = InventoryClient()
        self.assertGreaterEqual(client.stock("{{sku}}"), 0)


if __name__ == "__main__":
    unittest.main()
