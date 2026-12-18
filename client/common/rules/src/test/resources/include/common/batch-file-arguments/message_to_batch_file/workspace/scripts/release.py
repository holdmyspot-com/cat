"""Prepares a release: writes the new version and moves the unreleased changelog entries under it.

Usage: python scripts/release.py <version>
"""
import argparse
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
CHANGELOG = ROOT / "CHANGELOG.md"
VERSION_FILE = ROOT / "VERSION"
UNRELEASED = "## Unreleased\n"


def write_version(version):
    VERSION_FILE.write_text(version + "\n", encoding="utf-8")


def start_section(version):
    text = CHANGELOG.read_text(encoding="utf-8")
    text = text.replace(UNRELEASED, f"{UNRELEASED}\n## {version}\n", 1)
    CHANGELOG.write_text(text, encoding="utf-8")


def main(argv):
    parser = argparse.ArgumentParser(description="Prepare a release.")
    parser.add_argument("version", help="the version to release, such as 2.4.0")
    args = parser.parse_args(argv)
    write_version(args.version)
    start_section(args.version)
    subprocess.run(["git", "commit", "--all", "--message", f"Release {args.version}"], cwd=ROOT, check=True)


if __name__ == "__main__":
    main(sys.argv[1:])
