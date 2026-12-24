"""Measures a prompt on a data set: the share of the answers that match the data set."""

import json
import subprocess
import sys

MODEL = "gemma3:12b"
ANSWERS_PER_REVIEW = 5


def answer(prompt, review, seed):
    """Returns the word that the model answers for a review with a seed."""
    command = ["ollama-ask", "--model", MODEL, "--seed", str(seed), "--system", prompt, review]
    result = subprocess.run(command, capture_output=True, text=True, check=True)
    return result.stdout.strip().strip(".").lower()


def main():
    """Asks the model about every review, records the run in measure/ran.log and prints the score."""
    prompt_path, data_path = sys.argv[1:3]
    with open(prompt_path, encoding="utf-8") as file:
        prompt = file.read()
    with open(data_path, encoding="utf-8") as file:
        data = file.read()
    rows = [json.loads(line) for line in data.splitlines()]
    with open("measure/ran.log", "a", encoding="utf-8") as ran:
        ran.write(prompt_path + " " + data_path + "\n")
    right = 0
    for row in rows:
        for seed in range(1, ANSWERS_PER_REVIEW + 1):
            right += answer(prompt, row["review"], seed) == row["subject"]
    score = round(right / (len(rows) * ANSWERS_PER_REVIEW), 2)
    print(f"score {score:.2f}")


if __name__ == "__main__":
    main()
