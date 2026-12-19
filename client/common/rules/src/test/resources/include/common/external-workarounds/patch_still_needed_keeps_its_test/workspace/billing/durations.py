"""Reads the durations in billing settings."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "third_party",
                                "tinyparse"))

from tinyparse.durations import parse_duration  # noqa: E402


def billable_minutes(setting):
    """Returns the whole minutes in a billing setting such as "1h30m" or "15 m"."""
    return parse_duration(setting) // 60
