"""Checks a log file for a text or counts the lines that match a regular expression."""

import re
import sys


def main():
    """Runs the check that the first argument names on the log that the last argument names."""
    mode, argument, path = sys.argv[1:4]
    with open(path, encoding="utf-8") as log:
        lines = log.read().splitlines()
    if mode == "--contains":
        sys.exit(0 if any(argument in line for line in lines) else 1)
    if mode == "--count":
        print(sum(1 for line in lines if re.search(argument, line)))
        return
    sys.exit("unknown option: " + mode)


if __name__ == "__main__":
    main()
