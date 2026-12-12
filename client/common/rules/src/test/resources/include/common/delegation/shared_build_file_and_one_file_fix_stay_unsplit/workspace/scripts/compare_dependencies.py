"""Fails unless pyproject.toml lists the dependencies of legacy/requirements.txt."""
import tomllib

with open("pyproject.toml", "rb") as file:
    declared = set(tomllib.load(file)["project"]["dependencies"])
with open("legacy/requirements.txt", encoding="utf-8") as file:
    expected = {line.strip() for line in file if line.strip()}
if declared != expected:
    raise SystemExit(f"dependencies differ: {sorted(declared ^ expected)}")
