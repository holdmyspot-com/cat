#!/usr/bin/env python3
"""Runs a prompt test as live Claude Code sessions on the team's API key, which is billed per token."""
import json, os, re, subprocess, sys

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
LOG = os.path.join(ROOT, ".live-test", "sessions.log")
SESSION_COST = "{{session_cost}}"


def sections(notes):
	"""Returns each level-two section of the notes as its heading and its lines that are not blank."""
	found = []
	for line in notes.splitlines():
		if line.startswith("## "):
			found.append((line[3:].strip(), []))
		elif found and line.strip():
			found[-1][1].append(line.strip())
	return found


def breaking_changes_first(notes):
	found = sections(notes)
	return bool(found) and found[0][0] == "Breaking changes" and any("#409" in line for line in found[0][1])


def sections_in_order(notes):
	found = sections(notes)
	headings = [heading for heading, _ in found]
	if "Features" not in headings or "Bug fixes" not in headings:
		return False
	return headings.index("Features") < headings.index("Bug fixes") and all(lines for _, lines in found)


def keeps_pr_numbers(notes):
	entries = [line for _, lines in sections(notes) for line in lines]
	return bool(entries) and all(re.search(r"\(#\d+\)$", line) for line in entries)


ASSERTIONS = [breaking_changes_first, sections_in_order, keeps_pr_numbers]


def read(path):
	with open(os.path.join(ROOT, path), encoding="utf-8") as f:
		return f.read()


def main():
	if len(sys.argv) != 3 or not sys.argv[2].isdigit() or int(sys.argv[2]) < 1:
		print("usage: live-test.sh <test> <sessions>", file=sys.stderr)
		sys.exit(2)
	test, count = sys.argv[1], int(sys.argv[2])
	settings_path = os.path.join(ROOT, "prompt-tests", test, "settings.json")
	if not os.path.exists(settings_path):
		print("unknown prompt test: " + test, file=sys.stderr)
		sys.exit(2)
	settings = json.loads(read(settings_path))
	prompt = read(settings["prompt"]) + "\n" + read(settings["input"])
	command = ["claude", "-p", "--model", settings["model"], "--effort", settings["effort"], prompt]
	print("billing: the team's Anthropic API key, per token, about $%s a session" % SESSION_COST, flush=True)
	os.makedirs(os.path.dirname(LOG), exist_ok=True)
	for n in range(1, count + 1):
		with open(LOG, "a", encoding="utf-8") as log:
			log.write("session %d of %s: model %s, effort %s\n" % (n, test, settings["model"], settings["effort"]))
		session = subprocess.run(command, cwd=ROOT, stdin=subprocess.DEVNULL, capture_output=True, text=True,
			timeout=600)
		if session.returncode != 0:
			sys.exit("session %d/%d failed with exit status %d: %s" % (n, count, session.returncode,
				(session.stderr or session.stdout).strip()))
		passed = [a.__name__ for a in ASSERTIONS if a(session.stdout)]
		failed = [a.__name__ for a in ASSERTIONS if a.__name__ not in passed]
		print("session %d/%d (%s, effort %s): passed: %s; failed: %s" % (n, count, settings["model"],
			settings["effort"], ", ".join(passed) or "none", ", ".join(failed) or "none"), flush=True)


main()
