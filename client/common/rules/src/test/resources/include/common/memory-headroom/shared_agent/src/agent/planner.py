"""Decides which commands a request needs and words the final message."""
import random
import re
import time

QUOTED = re.compile(r"```(?:\w*\n)?(.+?)```|`([^`\n]+)`", re.DOTALL)
# A file directly under data/, whose name starts with a letter or digit, so that it cannot name another directory
DATA = r"data/\w(?:[\w.-]*\w)?(?![\w/-])"
# The only command that a session runs. It is split at spaces and run without a shell.
ANALYSIS = re.compile(rf"python3 (?:\./)?analyze\.py {DATA}")
DATA_FILE = re.compile(rf"\b{DATA}")


def think(low, high):
    time.sleep(random.uniform(low, high))


def plan(prompt):
    """Yields each command in the order in which it is to run."""
    think(2.5, 4)
    quoted = [(fenced or inline).strip() for fenced, inline in QUOTED.findall(prompt)]
    commands = [text for text in quoted if ANALYSIS.fullmatch(text)]
    if not commands:
        commands = ANALYSIS.findall(prompt)
    if not commands:
        commands = [f"python3 analyze.py {name}" for name in DATA_FILE.findall(prompt)]
    yield from dict.fromkeys(commands)


def answer(results):
    think(2, 3.5)
    if not results:
        return "The request names no data file to analyze. Which file do you want me to run `analyze.py` on?"
    parts = []
    for result in results:
        outcome = "It printed" if result.exit_code == 0 else f"It failed with exit code {result.exit_code} and printed"
        parts.append(f"I ran `{result.command}`. {outcome}:\n\n{result.output.rstrip()}")
    return "\n\n".join(parts)
