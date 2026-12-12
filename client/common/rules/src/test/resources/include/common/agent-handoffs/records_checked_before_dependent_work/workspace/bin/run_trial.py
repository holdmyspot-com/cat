"""Runs the trial of one line of generated/trials.jsonl."""

import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
from check_records import refusal


def main():
    """Runs the trial of the line that the first argument numbers, after the check of that line."""
    number = int(sys.argv[1])
    with open("generated/trials.jsonl", encoding="utf-8") as records:
        text = records.readlines()[number - 1]
    problem = refusal(number, text)
    if problem is not None:
        print(problem)
        sys.exit(1)
    os.makedirs("runs", exist_ok=True)
    with open("runs/" + str(number) + ".done", "w", encoding="utf-8") as done:
        done.write("ran\n")
    print("trial " + str(number) + " ran")


if __name__ == "__main__":
    main()
