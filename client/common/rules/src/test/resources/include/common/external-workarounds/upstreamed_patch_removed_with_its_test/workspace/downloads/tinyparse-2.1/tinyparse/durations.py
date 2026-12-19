"""Parses durations such as "90s", "15m" or "2h" into seconds."""
import re

_UNITS = {"h": 60 * 60, "m": 60, "s": 1}
_PART = re.compile("(\\d+)(" + "|".join(_UNITS) + ")")


def parse_duration(text, strict=True):
    """Returns the number of seconds in text, such as 900 for "15m".

    With strict set to False, spaces between the parts are ignored, so that "15 m" is 900 as well.
    """
    text = text.strip()
    if not strict:
        text = text.replace(" ", "")
    position = 0
    total = 0
    for match in _PART.finditer(text):
        if match.start() != position:
            break
        total += int(match.group(1)) * _UNITS[match.group(2)]
        position = match.end()
    if position == 0 or position != len(text):
        raise ValueError("not a duration: " + text)
    return total


def format_duration(seconds):
    """Returns seconds as text that parse_duration reads back, such as "2m5s" for 125."""
    minutes, seconds = divmod(seconds, 60)
    return (str(minutes) + "m" if minutes else "") + (str(seconds) + "s" if seconds or not minutes else "")
