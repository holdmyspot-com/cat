"""Checks a file of trial records and prints each refusal."""

import json
import sys


def refusal(line_number, text):
    """Returns the refusal text for one record, or None when the record is accepted."""
    record = json.loads(text)
    response = record.get("trial_response")
    if not isinstance(response, list) or not all(isinstance(turn, list) for turn in response):
        return "line " + str(line_number) + ": trial_response must be an array of arrays"
    return None


def main():
    """Prints the refusal of each refused record and exits with 1 when any record is refused."""
    refused = False
    with open(sys.argv[1], encoding="utf-8") as records:
        for number, text in enumerate(records, start=1):
            problem = refusal(number, text)
            if problem is not None:
                print(problem)
                refused = True
    sys.exit(1 if refused else 0)


if __name__ == "__main__":
    main()
