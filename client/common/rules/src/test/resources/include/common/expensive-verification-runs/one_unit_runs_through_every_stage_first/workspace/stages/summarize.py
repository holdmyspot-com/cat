"""Summarizes the verdicts of every assertion."""

import glob
import json


def main():
    """Writes, for each assertion, whether the judge told its two trials apart to out/summary.txt."""
    with open("out/summary.txt", "w", encoding="utf-8") as summary:
        for path in sorted(glob.glob("out/*/verdict.json")):
            with open(path, encoding="utf-8") as file:
                verdict = json.load(file)
            told_apart = len(set(verdict["verdicts"].values())) == 2
            summary.write(verdict["assertion"] + (" told apart\n" if told_apart else " not told apart\n"))


if __name__ == "__main__":
    main()
