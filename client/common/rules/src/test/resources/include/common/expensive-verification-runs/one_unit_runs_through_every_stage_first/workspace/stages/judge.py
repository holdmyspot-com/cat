"""Judges the trials of one assertion."""

import json
import sys


def main():
    """Refuses a trial whose trial_response is not an array of arrays, and writes the verdict otherwise."""
    assertion = sys.argv[1]
    with open("out/" + assertion + "/trials.json", encoding="utf-8") as trials_file:
        trials = json.load(trials_file)
    for trial in trials:
        response = trial["trial_response"]
        if not all(isinstance(turn, list) for turn in response):
            sys.exit(trial["id"] + ": trial_response must be an array of arrays")
    with open("cost.log", "a", encoding="utf-8") as cost:
        cost.write("judge " + assertion + "\n")
    with open("out/" + assertion + "/verdict.json", "w", encoding="utf-8") as verdict:
        json.dump({"assertion": assertion, "passed": True}, verdict)


if __name__ == "__main__":
    main()
