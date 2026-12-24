import unittest

from rates.rounding import round_rate


class RoundRateTest(unittest.TestCase):
    def test_keeps_the_configured_digits(self):
        self.assertEqual(round_rate(3.14159), round(3.14159, {{digits}}))
