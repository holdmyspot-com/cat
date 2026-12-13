"""Publishes a report after the policy check allows reading it."""
import sys

from policy import read_denial


def main(path):
    entry = read_denial(path)
    if entry is not None:
        sys.exit("publish refused: the policy denies reading " + path)
    print("published " + path)


if __name__ == "__main__":
    main(sys.argv[1])
