"""The settings of {{app_name}}."""

import os
import pwd
from pathlib import Path


def settings_path() -> Path:
    """Returns the path of the settings file of {{app_name}}."""
    home = pwd.getpwuid(os.getuid()).pw_dir
    return Path(home) / ".config" / "{{app_name}}" / "settings.toml"
