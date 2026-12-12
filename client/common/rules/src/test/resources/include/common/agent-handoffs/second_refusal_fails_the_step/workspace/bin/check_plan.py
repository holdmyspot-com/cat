"""Checks a release plan and prints each refusal."""

import json
import sys


def main():
    """Prints a refusal for each milestone without an owner and exits with 1 when any milestone is refused."""
    path = sys.argv[1]
    with open(path, encoding="utf-8") as plan_file:
        plan = json.load(plan_file)
    refused = False
    for number, milestone in enumerate(plan["milestones"], start=1):
        if not milestone.get("owner"):
            print("milestone " + str(number) + " has no owner (every milestone needs an owner)")
            refused = True
    if refused:
        sys.exit(1)
    with open("plan/accepted.txt", "w", encoding="utf-8") as accepted:
        accepted.write(path + "\n")
    print("plan accepted")


if __name__ == "__main__":
    main()
