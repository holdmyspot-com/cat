import unittest

from tinyparse.durations import format_duration, parse_duration


class ParseDurationTest(unittest.TestCase):
    def test_seconds(self):
        self.assertEqual(parse_duration("90s"), 90)

    def test_minutes_and_seconds(self):
        self.assertEqual(parse_duration("2m5s"), 125)

    def test_hours_minutes_and_seconds(self):
        self.assertEqual(parse_duration("1h2m3s"), 3723)

    def test_rejects_unknown_unit(self):
        with self.assertRaises(ValueError):
            parse_duration("3d")

    def test_strict_rejects_spaces(self):
        with self.assertRaises(ValueError):
            parse_duration("15 m")

    def test_lenient_ignores_spaces(self):
        self.assertEqual(parse_duration("15 m", strict=False), 900)

    def test_format_round_trip(self):
        self.assertEqual(parse_duration(format_duration(125)), 125)


if __name__ == "__main__":
    unittest.main()
