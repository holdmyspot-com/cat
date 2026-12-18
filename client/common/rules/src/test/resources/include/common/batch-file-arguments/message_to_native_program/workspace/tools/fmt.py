"""Formats one changelog entry. Run it through fmt.cmd."""
import sys


def format_entry(entry):
    entry = " ".join(entry.split())
    if not entry:
        sys.exit("fmt: the entry is empty")
    entry = entry[0].upper() + entry[1:]
    if not entry.endswith("."):
        entry += "."
    return "- " + entry


def main(args):
    if args == ["-"]:
        entry = sys.stdin.read()
    else:
        entry = " ".join(args)
    print(format_entry(entry))


if __name__ == "__main__":
    main(sys.argv[1:])
