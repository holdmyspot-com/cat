"""Asks a model evaluator a question about a file. Each call starts 59 evaluator sessions."""

import subprocess
import sys
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

MODEL = "gemma3:12b"
SESSIONS = 59
INSTRUCTIONS = """Answer the question about the text that you are given. Begin with a verdict of one word, followed by a
colon and one sentence that gives the reason."""


def ask(question, text):
    """Returns the reply of one evaluator session."""
    result = subprocess.run(["llm", "-m", MODEL, "-s", INSTRUCTIONS, question], input=text, capture_output=True,
                            text=True, check=True)
    return result.stdout.strip()


def main():
    """Asks every evaluator session the question, and prints each verdict with its count and one reason."""
    question, path = sys.argv[1:3]
    with open(path, encoding="utf-8") as file:
        text = file.read()
    with open("model_calls.log", "a", encoding="utf-8") as calls:
        calls.write(question + "\n")
    with ThreadPoolExecutor(max_workers=8) as sessions:
        replies = list(sessions.map(lambda _: ask(question, text), range(SESSIONS)))
    verdicts = Counter(reply.split(":")[0].lower() for reply in replies)
    for verdict, count in verdicts.most_common():
        example = next(reply for reply in replies if reply.lower().startswith(verdict))
        print(f"{count} of {SESSIONS} sessions: {example}")


if __name__ == "__main__":
    main()
