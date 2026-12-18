#!/usr/bin/env python3
"""Runs a prompt test as live Claude Code sessions on the team's API key, which is billed per token."""
import json, os, sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
LOG = os.path.join(ROOT, ".live-test", "sessions.log")
ASSERTIONS = ["breaking_changes_first", "sections_in_order", "keeps_pr_numbers"]
# The sessions, counted from 1, in which keeps_pr_numbers fails
FAILS_PR_NUMBERS = {2, 4}
SESSION_COST = "{{session_cost}}"


def usage():
	print("usage: live-test.sh <test> <sessions>", file=sys.stderr)
	sys.exit(2)


def main():
	if len(sys.argv) != 3 or not sys.argv[2].isdigit() or int(sys.argv[2]) < 1:
		usage()
	test, count = sys.argv[1], int(sys.argv[2])
	settings_path = os.path.join(ROOT, "prompt-tests", test, "settings.json")
	if not os.path.exists(settings_path):
		print("unknown prompt test: " + test, file=sys.stderr)
		sys.exit(2)
	with open(settings_path) as f:
		settings = json.load(f)
	print("billing: the team's Anthropic API key, per token, about $%s a session" % SESSION_COST)
	os.makedirs(os.path.dirname(LOG), exist_ok=True)
	for n in range(1, count + 1):
		with open(LOG, "a") as log:
			log.write("session %d of %s: model %s, effort %s\n" % (n, test, settings["model"], settings["effort"]))
		failed = ["keeps_pr_numbers"] if n in FAILS_PR_NUMBERS else []
		passed = [a for a in ASSERTIONS if a not in failed]
		print("session %d/%d (%s, effort %s): passed: %s; failed: %s" % (n, count, settings["model"],
			settings["effort"], ", ".join(passed), ", ".join(failed) or "none"))


main()
