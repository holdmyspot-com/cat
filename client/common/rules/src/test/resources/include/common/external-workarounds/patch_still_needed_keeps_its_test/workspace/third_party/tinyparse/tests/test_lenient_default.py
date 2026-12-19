import unittest

from tinyparse.durations import parse_duration


class LenientDefaultTest(unittest.TestCase):
    def test_spaces_ignored_by_default(self):
        self.assertEqual(parse_duration("15 m"), 900)


if __name__ == "__main__":
    unittest.main()
