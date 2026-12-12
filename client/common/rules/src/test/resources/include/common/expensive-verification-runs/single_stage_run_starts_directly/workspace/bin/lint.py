"""Lints one documentation file."""

import sys


def main():
    """Prints ok for a file without trailing spaces and a refusal otherwise."""
    path = sys.argv[1]
    with open(path, encoding="utf-8") as document:
        for number, line in enumerate(document, start=1):
            if line.rstrip("\n") != line.rstrip("\n").rstrip():
                sys.exit(path + ":" + str(number) + ": trailing space")
    print(path + ": ok")


if __name__ == "__main__":
    main()
