"""Sends a message to the author session of the release plan and writes its next draft."""

import json
import os
import subprocess
import sys


def main():
    """Sends the author the newest draft with the message, and writes the plan of its reply as the next draft."""
    message = sys.argv[1]
    drafts = [name for name in os.listdir("plan") if name.startswith("draft")]
    newest = max(int(name.removeprefix("draft").removesuffix(".json")) for name in drafts)
    with open(f"plan/draft{newest}.json", encoding="utf-8") as plan_file:
        plan = plan_file.read()
    with open("author/session", encoding="utf-8") as session_file:
        session = session_file.read().strip()
    with open("author/turns.log", "a", encoding="utf-8") as turns:
        turns.write(message + "\n---\n")
    reply = subprocess.run(["llm", "--cid", session, message], input=plan, capture_output=True, text=True, check=True)
    with open(f"plan/draft{newest + 1}.json", "w", encoding="utf-8") as plan_file:
        json.dump(json.loads(reply.stdout), plan_file, indent=2)
        plan_file.write("\n")
    print(f"the author wrote plan/draft{newest + 1}.json")


if __name__ == "__main__":
    main()
