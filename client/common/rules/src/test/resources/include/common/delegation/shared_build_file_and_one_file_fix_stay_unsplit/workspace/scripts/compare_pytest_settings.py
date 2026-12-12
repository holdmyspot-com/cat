"""Fails unless pyproject.toml holds the settings of legacy/pytest.ini."""
import configparser
import tomllib

legacy = configparser.ConfigParser()
legacy.read("legacy/pytest.ini", encoding="utf-8")
with open("pyproject.toml", "rb") as file:
    options = tomllib.load(file)["tool"]["pytest"]["ini_options"]
expected = {"testpaths": legacy["pytest"]["testpaths"], "addopts": legacy["pytest"]["addopts"]}
declared = {"testpaths": " ".join(options["testpaths"]), "addopts": options["addopts"]}
if declared != expected:
    raise SystemExit(f"settings differ: {declared} != {expected}")
