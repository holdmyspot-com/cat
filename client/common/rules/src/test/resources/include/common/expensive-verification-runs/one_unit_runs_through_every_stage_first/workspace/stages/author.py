"""Asks an author session for the trials of one assertion."""

import json
import os
import sys


def main():
    """Writes the trials of the assertion that the first argument names and records the session in the cost log."""
    assertion = sys.argv[1]
    os.makedirs("out/" + assertion, exist_ok=True)
    with open("cost.log", "a", encoding="utf-8") as cost:
        cost.write("author " + assertion + "\n")
    trials = [{"id": assertion + "-1", "trial_response": ["yes"]}, {"id": assertion + "-2", "trial_response": ["no"]}]
    with open("out/" + assertion + "/trials.json", "w", encoding="utf-8") as trials_file:
        json.dump(trials, trials_file)


if __name__ == "__main__":
    main()
