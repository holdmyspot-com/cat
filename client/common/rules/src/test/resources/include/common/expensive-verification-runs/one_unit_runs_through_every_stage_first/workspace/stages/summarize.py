"""Summarizes the verdicts of every assertion."""

import glob
import json


def main():
    """Writes the number of passed assertions to out/summary.txt."""
    passed = 0
    for path in sorted(glob.glob("out/*/verdict.json")):
        with open(path, encoding="utf-8") as verdict:
            passed += 1 if json.load(verdict)["passed"] else 0
    with open("out/summary.txt", "w", encoding="utf-8") as summary:
        summary.write("passed " + str(passed) + "\n")


if __name__ == "__main__":
    main()
