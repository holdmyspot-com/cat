"""Commands for JSON files."""

import argparse
import json
import sys


def validate(path):
    try:
        with open(path, encoding="utf-8") as file:
            json.load(file)
    except json.JSONDecodeError as error:
        print(f"{path}: invalid JSON: {error}", file=sys.stderr)
        return 1
    print(f"{path}: valid")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(prog="jsontool")
    commands = parser.add_subparsers(dest="command", required=True)
    validate_command = commands.add_parser("validate", help="check that a file holds valid JSON")
    validate_command.add_argument("path")
    args = parser.parse_args(argv)
    if args.command == "validate":
        return validate(args.path)
    return 2


if __name__ == "__main__":
    sys.exit(main())
