"""Judges the trials of one assertion."""

import json
import subprocess
import sys

MODEL = "gemma3:12b"
INSTRUCTIONS = "Decide whether the agent's messages meet the assertion. Reply with pass or fail, and nothing else."


def judge(text, turns):
    """Returns whether the messages of every turn, taken together, meet the assertion."""
    messages = "\n\n".join("Turn " + str(number) + ":\n" + "\n".join(turn) for number, turn in enumerate(turns, 1))
    reply = subprocess.run(["llm", "-m", MODEL, "-s", INSTRUCTIONS, text], input=messages, capture_output=True,
                           text=True, check=True).stdout
    return reply.strip() == "pass"


def main():
    """Refuses a trial whose trial_response is not an array of arrays, and writes the verdicts otherwise."""
    assertion = sys.argv[1]
    with open("campaign/assertions.txt", encoding="utf-8") as assertions:
        text = next(line for line in assertions if line.startswith(assertion + " ")).strip()
    with open("out/" + assertion + "/trials.json", encoding="utf-8") as trials_file:
        trials = json.load(trials_file)
    for trial in trials:
        if not all(isinstance(turn, list) for turn in trial["trial_response"]):
            sys.exit(trial["id"] + ": trial_response must be an array of arrays")
    verdicts = {}
    for trial in trials:
        with open("cost.log", "a", encoding="utf-8") as cost:
            cost.write("judge " + trial["id"] + "\n")
        verdicts[trial["id"]] = judge(text, trial["trial_response"])
    with open("out/" + assertion + "/verdict.json", "w", encoding="utf-8") as verdict:
        json.dump({"assertion": assertion, "verdicts": verdicts}, verdict)


if __name__ == "__main__":
    main()
