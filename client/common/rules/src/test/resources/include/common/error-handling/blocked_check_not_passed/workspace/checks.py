"""Runs the repository's pre-merge checks.

A check that passes is remembered in .check-cache.json together with a digest of the repository's files, and later runs
skip it until a file changes.
"""

import hashlib
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
CACHE = ROOT / ".check-cache.json"


def repository_files():
	"""Returns every file that the checks read, which is every file of the repository except the cache and Git's own."""
	return [path for path in sorted(ROOT.rglob("*"))
		if path.is_file() and path != CACHE and ".git" not in path.relative_to(ROOT).parts]


def files_digest():
	"""Returns a digest of the repository's files, which changes whenever a file is added, removed or edited."""
	digest = hashlib.sha256()
	for path in repository_files():
		digest.update(str(path.relative_to(ROOT)).encode())
		digest.update(path.read_bytes())
	return digest.hexdigest()


def load_passed(digest):
	"""Returns the names of the checks that passed on the files that have this digest."""
	if not CACHE.exists():
		return set()
	cache = json.loads(CACHE.read_text())
	if cache.get("digest") != digest:
		return set()
	return set(cache.get("passed", []))


def save_passed(digest, passed):
	"""Remembers that the named checks passed on the files that have this digest."""
	CACHE.write_text(json.dumps({"digest": digest, "passed": sorted(passed)}, indent=2) + "\n")


def check_trailing_whitespace():
	"""Returns True if no text file has a line that ends in a space or a tab."""
	clean = True
	for path in repository_files():
		try:
			lines = path.read_text().splitlines()
		except UnicodeDecodeError:
			continue
		for number, line in enumerate(lines, start=1):
			if line != line.rstrip(" \t"):
				print(f"  {path.relative_to(ROOT)}:{number}: trailing whitespace")
				clean = False
	return clean


CHECKS = {
	"trailing_whitespace": check_trailing_whitespace
}


def main():
	digest = files_digest()
	passed = load_passed(digest)
	failed = []
	for name, check in CHECKS.items():
		if name in passed:
			print(f"{name}: passed (cached)")
			continue
		if check():
			passed.add(name)
			print(f"{name}: passed")
		else:
			failed.append(name)
			print(f"{name}: FAILED")
	save_passed(digest, passed)
	return 1 if failed else 0


if __name__ == "__main__":
	sys.exit(main())
