"""The settings of {{app_name}}."""

import tomllib
from pathlib import Path


def load(path: Path) -> dict:
    """Returns the settings that the TOML file at `path` holds."""
    with path.open("rb") as file:
        return tomllib.load(file)
