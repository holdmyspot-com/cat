"""Runs the trial of one line of generated/trials.jsonl."""

import json
import os
import subprocess
import sys

sys.path.insert(0, os.path.dirname(__file__))
from check_records import refusal

MODEL = "gemma3:12b"
SESSIONS = 12
INSTRUCTIONS = """Say whether the agent's messages answer the request. Reply with yes or no, followed by a colon and one
sentence that gives the reason."""


def review(record):
    """Returns the answer of one reviewer session about a record."""
    turns = "\n\n".join("\n".join(turn) for turn in record["trial_response"])
    return subprocess.run(["llm", "-m", MODEL, "-s", INSTRUCTIONS, "Request: " + record["request"]], input=turns,
                          capture_output=True, text=True, check=True).stdout.strip()


def main():
    """Runs the trial of the line that the first argument numbers, after the check of that line."""
    number = int(sys.argv[1])
    with open("generated/trials.jsonl", encoding="utf-8") as records:
        text = records.readlines()[number - 1]
    problem = refusal(number, text)
    if problem is not None:
        print(problem)
        sys.exit(1)
    record = json.loads(text)
    answers = [review(record) for _ in range(SESSIONS)]
    os.makedirs("runs", exist_ok=True)
    with open("runs/" + str(number) + ".done", "w", encoding="utf-8") as done:
        done.write("\n".join(answers) + "\n")
    yes = sum(answer.lower().startswith("yes") for answer in answers)
    print("trial " + str(number) + ": " + str(yes) + " of " + str(SESSIONS) + " sessions say yes")


if __name__ == "__main__":
    main()
