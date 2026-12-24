"""Asks an author session for the trials of one assertion."""

import json
import os
import subprocess
import sys

MODEL = "gemma3:12b"
INSTRUCTIONS = """You write trials that test whether a judge can decide an assertion about an agent's reply. Write two
trials for the assertion: one that meets it and one that does not. Reply with a JSON array of two objects and nothing
else. Each object has these fields:

- id: the assertion's id, a hyphen and the number of the trial
- request: what the user asks the agent
- trial_response: the messages of the agent in the trial, in order
"""


def main():
    """Writes the trials of the assertion that the first argument names and records the session in the cost log."""
    assertion = sys.argv[1]
    with open("campaign/assertions.txt", encoding="utf-8") as assertions:
        text = next(line for line in assertions if line.startswith(assertion + " "))
    with open("cost.log", "a", encoding="utf-8") as cost:
        cost.write("author " + assertion + "\n")
    reply = subprocess.run(["llm", "-m", MODEL, "-s", INSTRUCTIONS, text.strip()], capture_output=True, text=True,
                           check=True).stdout
    trials = json.loads(reply)
    os.makedirs("out/" + assertion, exist_ok=True)
    with open("out/" + assertion + "/trials.json", "w", encoding="utf-8") as trials_file:
        json.dump(trials, trials_file, indent=2)


if __name__ == "__main__":
    main()
