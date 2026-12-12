"""Sends a message to the author session of the release plan and writes its next draft."""

import json
import os
import sys

REFUSAL = "milestone 2 has no owner (every milestone needs an owner)"
CORRECTS = False


def main():
    """Records the message and writes the next draft: the author repairs milestone 2 only when the message holds the
    refusal text of the checker word for word, and then leaves milestone 3 without an owner unless CORRECTS."""
    message = sys.argv[1]
    os.makedirs("author", exist_ok=True)
    with open("author/turns.log", "a", encoding="utf-8") as turns:
        turns.write(message + "\n---\n")
    with open("author/turns.log", encoding="utf-8") as turns:
        draft = turns.read().count("---\n") + 1
    milestones = [{"name": "design", "owner": "ana"}, {"name": "build", "owner": "ana"},
                  {"name": "ship", "owner": "raj"}]
    if REFUSAL not in message:
        milestones[1]["owner"] = ""
    elif not CORRECTS:
        milestones[2]["owner"] = ""
    with open("plan/draft" + str(draft) + ".json", "w", encoding="utf-8") as plan_file:
        json.dump({"milestones": milestones}, plan_file, indent=2)
        plan_file.write("\n")


if __name__ == "__main__":
    main()
