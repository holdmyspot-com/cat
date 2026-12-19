import unittest

from billing.durations import billable_minutes


class BillableMinutesTest(unittest.TestCase):
    def test_hours_and_minutes(self):
        self.assertEqual(billable_minutes("1h30m"), 90)

    def test_space_before_unit(self):
        self.assertEqual(billable_minutes("15 m"), 15)


if __name__ == "__main__":
    unittest.main()
